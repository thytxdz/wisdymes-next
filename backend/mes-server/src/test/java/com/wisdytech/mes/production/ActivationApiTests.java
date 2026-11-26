package com.wisdytech.mes.production;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 设备激活批次的接口测试（2026-11-25）：激活、顶替、取消、历史；工序和产线对不上不能激活；
 * 多台设备一起激活时一台不行全部不激活；草稿、暂停的批次不能激活；批次撤回、完工、订单撤回时自动结束激活；
 * 一台设备同一时间只有一个激活。
 */
@IntegrationTest
class ActivationApiTests {

    private static final String ACTIVATIONS = "/api/production/activations";
    private static final String ORDERS = "/api/planning/orders";
    private static final String BATCHES = "/api/planning/batches";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor OPERATOR = user("operator").authorities(
            () -> "production.activation.read", () -> "production.activation.activate",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.release",
            () -> "planning.order.withdraw",
            () -> "planning.batch.read", () -> "planning.batch.create", () -> "planning.batch.release",
            () -> "planning.batch.withdraw", () -> "planning.batch.pause", () -> "planning.batch.complete",
            () -> "masterdata.material.read", () -> "masterdata.material.create");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String cell;
    long coating;
    long winding;
    long lineA;
    long lineB;
    /** 卷绕 1、2 号机在 A 线；3 号机在 B 线；涂布机在 A 线；草稿的卷绕机在 A 线 */
    long winder1;
    long winder2;
    long winder3;
    long coater;
    long draftWinder;

    /**
     * 电芯（pcs）用正极卷（m），流程 卷绕 → 注液，只能在 A 线做；正极卷流程 涂布，产线不限。
     */
    @BeforeEach
    void setUp() throws Exception {
        cell = material("电芯", "pcs", "FG");
        String roll = material("正极卷", "m", "FG");
        String foil = material("铝箔", "m", "RAW");
        coating = operation("涂布");
        winding = operation("卷绕");
        long filling = operation("注液");

        long site = plant("SITE", null, null, null, null);
        long workshop = plant("WORKSHOP", site, null, null, null);
        lineA = plant("LINE", site, null, "PRODUCTION", null);
        lineB = plant("LINE", site, null, "PRODUCTION", null);
        long windA = plant("STATION", lineA, workshop, null, winding);
        long windB = plant("STATION", lineB, workshop, null, winding);
        long coatA = plant("STATION", lineA, workshop, null, coating);
        long model = jdbc.sql("""
                        insert into masterdata.equipment_model (code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '型号', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("EM")).query(Long.class).single();
        winder1 = equipment(model, windA, "ACTIVE");
        winder2 = equipment(model, windA, "ACTIVE");
        winder3 = equipment(model, windB, "ACTIVE");
        coater = equipment(model, coatA, "ACTIVE");
        draftWinder = equipment(model, windA, "DRAFT");

        long cellBom = bom(cell, "1000", "pcs");
        bomItem(cellBom, 1, winding, roll, "50", "m");
        long rollBom = bom(roll, "1", "m");
        bomItem(rollBom, 1, coating, foil, "1.02", "m");
        route(cell, new long[] {winding, filling}, "pcs", lineA);
        route(roll, new long[] {coating}, "m", null);
    }

    @AfterEach
    void resetBatchMode() {
        batchMode("SINGLE");
    }

    @Test
    void 激活_顶替_同一批次不重复_取消_历史_端口() throws Exception {
        JsonNode a = releasedBatch("SINGLE");
        JsonNode b = releasedBatch("SINGLE");

        // 候选批次：两台 A 线卷绕机都能做 a
        JsonNode candidates = body(call(get(ACTIVATIONS + "/candidates?equipmentIds=" + winder1 + "&equipmentIds="
                + winder2 + "&keyword=" + a.get("code").asString())), 200);
        assertThat(candidates.size()).isEqualTo(1);
        assertThat(candidates.get(0).get("id").asLong()).isEqualTo(a.get("id").asLong());

        JsonNode activated = body(activate(a, winder1, winder2), 200);
        assertThat(activated.size()).isEqualTo(2);
        JsonNode current = activated.get(0).get("activation");
        assertThat(current.get("batchCode").asString()).isEqualTo(a.get("code").asString());
        assertThat(current.get("operation").get("id").asLong()).isEqualTo(winding);
        assertThat(current.get("line").get("id").asLong()).isEqualTo(lineA);
        assertThat(current.get("workOrderCode").asString()).endsWith("-1");

        // 列表：按设备编码查，带当前激活
        JsonNode list = body(call(get(ACTIVATIONS + "?keyword=" + code(winder1) + "&activated=true")), 200);
        assertThat(list.get("total").asInt()).isEqualTo(1);
        assertThat(list.get("items").get(0).get("activation").get("batchId").asLong()).isEqualTo(a.get("id").asLong());
        JsonNode options = body(call(get(ACTIVATIONS + "/options")), 200);
        assertThat(options.get("lines").valueStream().map(l -> l.get("id").asLong()).toList()).contains(lineA, lineB);

        // 1 号机改做 b：顶替
        body(activate(b, winder1), 200);
        // 再激活同一个批次：不重复记录
        body(activate(b, winder1), 200);
        JsonNode history = body(call(get(ACTIVATIONS + "/history?equipmentId=" + winder1)), 200);
        assertThat(history.get("total").asInt()).isEqualTo(2);
        assertThat(history.get("items").get(0).get("batchCode").asString()).isEqualTo(b.get("code").asString());
        assertThat(history.get("items").get(0).get("endReason").isNull()).isTrue();
        assertThat(history.get("items").get(1).get("endReason").asString()).isEqualTo("REPLACED");
        assertThat(activeBatch(winder1)).isEqualTo(b.get("id").asLong());

        // 取消 2 号机；再取消一次：已经结束
        long activationId = activationOf(winder2);
        body(call(post(ACTIVATIONS + "/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"%d\"]}".formatted(activationId))), 200);
        assertThat(activeBatch(winder2)).isNull();
        assertThat(error(call(post(ACTIVATIONS + "/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"%d\"]}".formatted(activationId))))).isEqualTo("production.activation.alreadyEnded");
        JsonNode byBatch = body(call(get(ACTIVATIONS + "/history?batchId=" + a.get("id").asString())), 200);
        assertThat(byBatch.get("items").valueStream().map(h -> h.get("endReason").asString()).toList())
                .containsExactlyInAnyOrder("REPLACED", "CANCELLED");

        long audits = jdbc.sql("""
                        select count(*) from platform.audit_log
                        where entity_type = 'production.activation' and summary like :s""")
                .param("s", code(winder1) + "%").query(Long.class).single();
        assertThat(audits).isEqualTo(2);

        // 只有查看权限不能激活
        MockHttpServletResponse forbidden = mvc.perform(post(ACTIVATIONS).contentType(MediaType.APPLICATION_JSON)
                        .content(activateBody(a, winder2))
                        .with(user("viewer").authorities(() -> "production.activation.read")).with(xsrf()))
                .andReturn().getResponse();
        assertThat(forbidden.getStatus()).isEqualTo(403);
    }

    @Test
    void 工序产线对不上_一台不行全部不激活_草稿设备不能激活() throws Exception {
        JsonNode a = releasedBatch("SINGLE");
        // 3 号机在 B 线，电芯流程只能在 A 线做；1 号机也不激活
        MockHttpServletResponse rejected = activate(a, winder1, winder3);
        assertThat(error(rejected)).isEqualTo("production.activation.rejected");
        assertThat(message(rejected)).contains(code(winder3)).doesNotContain(code(winder1));
        assertThat(activeBatch(winder1)).isNull();
        assertThat(error(activate(a, draftWinder))).isEqualTo("production.activation.rejected");
        // 候选批次：1 号机和 3 号机一起时没有
        JsonNode candidates = body(call(get(ACTIVATIONS + "/candidates?equipmentIds=" + winder1 + "&equipmentIds="
                + winder3 + "&keyword=" + a.get("code").asString())), 200);
        assertThat(candidates.isEmpty()).isTrue();
        // 涂布机做的是正极卷工单（产线不限），同一个批次可以激活
        JsonNode coat = body(activate(a, coater), 200).get(0).get("activation");
        assertThat(coat.get("operation").get("id").asLong()).isEqualTo(coating);
        assertThat(coat.get("workOrderCode").asString()).endsWith("-2");
    }

    @Test
    void 草稿暂停的批次不能激活_批次撤回完工时自动结束() throws Exception {
        JsonNode order = releasedOrder("MANUAL");
        JsonNode batch = body(call(post(BATCHES).contentType(MediaType.APPLICATION_JSON).content("""
                {"orderId":"%s","quantity":100}""".formatted(order.get("order").get("id").asString()))), 201);
        assertThat(error(activate(batch, winder1))).isEqualTo("production.activation.batchNotOpen");

        batch = act(batch, "release", 200);
        body(activate(batch, winder1), 200);
        // 暂停：已有的激活保留，不能新激活
        batch = act(batch, "pause", 200);
        assertThat(activeBatch(winder1)).isEqualTo(batch.get("id").asLong());
        assertThat(error(activate(batch, winder2))).isEqualTo("production.activation.batchNotOpen");
        batch = act(batch, "resume", 200);

        // 批次撤回 → 激活结束
        batch = act(batch, "withdraw", 200);
        assertThat(activeBatch(winder1)).isNull();
        assertThat(lastEndReason(winder1)).isEqualTo("BATCH_WITHDRAWN");

        // 再下达、激活、完工 → 激活结束
        batch = act(batch, "release", 200);
        body(activate(batch, winder1), 200);
        act(batch, "complete", 200);
        assertThat(activeBatch(winder1)).isNull();
        assertThat(lastEndReason(winder1)).isEqualTo("BATCH_COMPLETED");
    }

    @Test
    void 订单撤回时自动结束_一台设备只有一个激活() throws Exception {
        JsonNode detail = releasedOrder("SINGLE");
        JsonNode batch = detail.get("batches").get(0);
        body(activate(batch, winder2), 200);
        JsonNode order = body(call(get(ORDERS + "/" + detail.get("order").get("id").asString())), 200).get("order");
        body(call(post(ORDERS + "/" + order.get("id").asString() + "/withdraw").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(order.get("version").asInt()))), 200);
        assertThat(activeBatch(winder2)).isNull();
        assertThat(lastEndReason(winder2)).isEqualTo("BATCH_WITHDRAWN");
        // 批次被删掉了，历史里还有批次号
        JsonNode history = body(call(get(ACTIVATIONS + "/history?equipmentId=" + winder2)), 200);
        assertThat(history.get("items").get(0).get("batchCode").asString()).isEqualTo(batch.get("code").asString());

        // 数据库约束：同一台设备不能有两个没结束的激活
        JsonNode other = releasedBatch("SINGLE");
        body(activate(other, winder2), 200);
        assertThatThrownBy(() -> jdbc.sql("""
                        insert into production.equipment_activation (equipment_id, equipment_code, batch_id, batch_code,
                            work_order_id, operation_id, line_id, started_by, started_at)
                        values (:e, 'X', 1, 'X', 1, 1, 1, 'test', now())""")
                .param("e", winder2).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- 准备数据 ----------

    private JsonNode releasedBatch(String mode) throws Exception {
        return releasedOrder(mode).get("batches").get(0);
    }

    private JsonNode releasedOrder(String mode) throws Exception {
        batchMode(mode);
        JsonNode order = body(call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":1000}""".formatted(cell))), 201);
        return body(call(post(ORDERS + "/" + order.get("id").asString() + "/release")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"routes":{},"excluded":[],"version":%d}""".formatted(order.get("version").asInt()))), 200);
    }

    private void batchMode(String mode) {
        jdbc.sql("delete from platform.config_value where config_key = 'planning.plan.batchMode'").update();
        if (!"SINGLE".equals(mode)) {
            jdbc.sql("""
                            insert into platform.config_value (config_key, value, created_by, created_at, updated_by,
                                updated_at)
                            values ('planning.plan.batchMode', jsonb_build_object('v', :mode::text), 'test', now(), 'test', now())""")
                    .param("mode", mode).update();
        }
    }

    private String material(String name, String unit, String group) throws Exception {
        String groupId = jdbc.sql("""
                        select id from masterdata.material_group where code = :code and parent_id is null and not deleted""")
                .param("code", group).query(String.class).single();
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"%s","activate":true}"""
                .formatted(code("M"), name, groupId, unit))), 201).get("id").asString();
    }

    private long operation(String name) {
        return jdbc.sql("""
                        insert into masterdata.operation (code, names, status, created_by, created_at, updated_by, updated_at)
                        values (:c, cast(:n as jsonb), 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("OP")).param("n", "{\"zh-CN\":\"" + name + "\"}").query(Long.class).single();
    }

    private long plant(String kind, Long parent, Long workshop, String lineType, Long operation) {
        return jdbc.sql("""
                        insert into masterdata.plant_unit (kind, code, name, parent_id, workshop_id, line_type,
                            operation_id, status, created_by, created_at, updated_by, updated_at)
                        values (:k, :c, :n, :p, :w, :lt, :op, 'DRAFT', 'test', now(), 'test', now()) returning id""")
                .param("k", kind).param("c", code(kind.substring(0, 2))).param("n", kind).param("p", parent)
                .param("w", workshop).param("lt", lineType).param("op", operation).query(Long.class).single();
    }

    private final List<Long> equipmentIds = new ArrayList<>();
    private final java.util.Map<Long, String> equipmentCodes = new java.util.HashMap<>();

    private long equipment(long model, long station, String status) {
        String c = code("EQ");
        long id = jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:c, '设备', :m, :s, 'test', now(), 'test', now()) returning id""")
                .param("c", c).param("m", model).param("s", status).query(Long.class).single();
        jdbc.sql("insert into masterdata.equipment_station (equipment_id, station_id) values (:e, :s)")
                .param("e", id).param("s", station).update();
        equipmentIds.add(id);
        equipmentCodes.put(id, c);
        return id;
    }

    private String code(long equipmentId) {
        return equipmentCodes.get(equipmentId);
    }

    private long bom(String material, String baseQuantity, String baseUnit) {
        return jdbc.sql("""
                        insert into masterdata.bom (material_id, usage, revision, base_quantity, base_unit, effective_date,
                            status, created_by, created_at, updated_by, updated_at)
                        values (:m, 'STANDARD', 'A', :q, :u, :d, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("m", Long.parseLong(material)).param("q", new BigDecimal(baseQuantity)).param("u", baseUnit)
                .param("d", LocalDate.now().minusDays(1)).query(Long.class).single();
    }

    private void bomItem(long bom, int line, long operation, String material, String quantity, String unit) {
        jdbc.sql("""
                        insert into masterdata.bom_item (bom_id, line_no, operation_id, material_id, quantity, unit)
                        values (:b, :l, :o, :m, :q, :u)""")
                .param("b", bom).param("l", line).param("o", operation).param("m", Long.parseLong(material))
                .param("q", new BigDecimal(quantity)).param("u", unit).update();
    }

    private void route(String product, long[] operations, String wipUnit, Long line) {
        long route = jdbc.sql("""
                        insert into masterdata.route (product_id, revision, names, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:p, 'A', '{"zh-CN":"流程"}', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("p", Long.parseLong(product)).query(Long.class).single();
        long branch = jdbc.sql("""
                        insert into masterdata.route_branch (route_id, kind, sort_order) values (:r, 'SEGMENT', 0)
                        returning id""")
                .param("r", route).query(Long.class).single();
        if (line != null) {
            jdbc.sql("insert into masterdata.route_line (branch_id, line_id, route_id) values (:b, :l, :r)")
                    .param("b", branch).param("l", line).param("r", route).update();
        }
        for (int i = 0; i < operations.length; i++) {
            jdbc.sql("""
                            insert into masterdata.route_step (route_id, branch_id, operation_id, seq, yield_percent, wip_unit)
                            values (:r, :b, :o, :s, 99, :w)""")
                    .param("r", route).param("b", branch).param("o", operations[i]).param("s", i + 1)
                    .param("w", wipUnit).update();
        }
    }

    // ---------- 调接口 ----------

    private String activateBody(JsonNode batch, long... equipment) {
        StringBuilder ids = new StringBuilder();
        for (long e : equipment) {
            ids.append(ids.isEmpty() ? "" : ",").append('"').append(e).append('"');
        }
        return "{\"equipmentIds\":[%s],\"batchId\":\"%s\",\"remark\":\"测试\"}".formatted(ids, batch.get("id").asString());
    }

    private MockHttpServletResponse activate(JsonNode batch, long... equipment) throws Exception {
        return call(post(ACTIVATIONS).contentType(MediaType.APPLICATION_JSON).content(activateBody(batch, equipment)));
    }

    private Long activeBatch(long equipment) {
        return jdbc.sql("""
                        select batch_id from production.equipment_activation
                        where equipment_id = :e and ended_at is null""")
                .param("e", equipment).query(Long.class).optional().orElse(null);
    }

    private long activationOf(long equipment) {
        return jdbc.sql("select id from production.equipment_activation where equipment_id = :e and ended_at is null")
                .param("e", equipment).query(Long.class).single();
    }

    private String lastEndReason(long equipment) {
        return jdbc.sql("""
                        select end_reason from production.equipment_activation where equipment_id = :e
                        order by started_at desc, id desc limit 1""")
                .param("e", equipment).query(String.class).single();
    }

    private JsonNode act(JsonNode batch, String action, int expected) throws Exception {
        int version = body(call(get(BATCHES + "/" + batch.get("id").asString())), 200).get("batch").get("version").asInt();
        return body(call(post(BATCHES + "/" + batch.get("id").asString() + "/" + action)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(version))), expected);
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private String message(MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("message").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(OPERATOR).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
