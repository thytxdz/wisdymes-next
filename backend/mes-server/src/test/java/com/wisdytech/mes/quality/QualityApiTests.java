package com.wisdytech.mes.quality;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.execution.engine.EventService;
import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockPosting;
import com.wisdytech.mes.inventory.StockPosting.LotSpec;
import com.wisdytech.mes.inventory.StockPosting.Movement;
import com.wisdytech.mes.planning.ProductionActivity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 质量第 1 批的接口测试（2026-11-26）：冻结在制品后进站被拒、放行要原因、放行后能进站；到指定工序前才拦截；
 * 批次冻结拦住新诞生的在制品；不良品返工受复投次数限制、让步放行要原因、报废后不能进站也不挡批次完工；
 * 物料批次冻结和放行恢复原状态、报废过账；没有权限不能冻结。
 */
@IntegrationTest
class QualityApiTests {

    private static final String EVENTS = "/eip/v1/events";
    private static final String HOLDS = "/api/quality/holds";
    private static final String DISPOSITIONS = "/api/quality/dispositions";
    private static final String ORDERS = "/api/planning/orders";
    private static final String ACTIVATIONS = "/api/production/activations";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor PLANNER = user("qe").authorities(
            () -> "production.activation.read", () -> "production.activation.activate",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.release",
            () -> "masterdata.material.create", () -> "quality.hold.read", () -> "quality.hold.create",
            () -> "quality.hold.release", () -> "quality.disposition.read", () -> "quality.disposition.dispose");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventService events;

    @Autowired
    StockPosting posting;

    @Autowired
    List<ProductionActivity> activities;

    String cell;
    long opWind;
    long opXray;
    long opPack;
    String winder;
    String xray;
    String packer;
    String winderStation;

    /** 电芯流程 卷绕 → X 光 → 包装，只在 A 线；每道工序一台设备；每步复投次数 1 */
    @BeforeEach
    void setUp() throws Exception {
        cell = material("电芯", "pcs", "FG");
        opWind = operation("卷绕");
        opXray = operation("X光");
        opPack = operation("包装");
        jdbc.sql("insert into masterdata.operation_ng (operation_id, code, names) values (:o, 'X01', '{}')")
                .param("o", opXray).update();

        long site = plant("SITE", null, null, null, null);
        long workshop = plant("WORKSHOP", site, null, null, null);
        long lineA = plant("LINE", site, null, "PRODUCTION", null);
        long windSt = plant("STATION", lineA, workshop, null, opWind);
        long xraySt = plant("STATION", lineA, workshop, null, opXray);
        long packSt = plant("STATION", lineA, workshop, null, opPack);
        winderStation = jdbc.sql("select code from masterdata.plant_unit where id = :id").param("id", windSt)
                .query(String.class).single();
        long model = jdbc.sql("""
                        insert into masterdata.equipment_model (code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '型号', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("EM")).query(Long.class).single();
        winder = equipment(model, windSt);
        xray = equipment(model, xraySt);
        packer = equipment(model, packSt);

        long bom = jdbc.sql("""
                        insert into masterdata.bom (material_id, usage, revision, base_quantity, base_unit, effective_date,
                            status, created_by, created_at, updated_by, updated_at)
                        values (:m, 'STANDARD', 'A', 1000, 'pcs', :d, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("m", Long.parseLong(cell)).param("d", LocalDate.now().minusDays(1)).query(Long.class).single();
        String foil = material("箔", "m", "RAW");
        jdbc.sql("""
                        insert into masterdata.bom_item (bom_id, line_no, operation_id, material_id, quantity, unit)
                        values (:b, 1, :o, :m, 1, 'm')""")
                .param("b", bom).param("o", opWind).param("m", Long.parseLong(foil)).update();
        route(cell, new long[] {opWind, opXray, opPack}, lineA);
        events.refreshSnapshot();
    }

    @Test
    void 冻结在制品_进站被拒_放行要原因_放行后能进站() throws Exception {
        activatedBatch(winder);
        String c = code("C");
        unit(event("IN", winder, null, c));
        unit(event("OUT", winder, "OK", c));

        JsonNode hold = body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"PROCESS_ABNORMAL","description":"卷绕张力异常","unitCodes":["%s"]}""".formatted(c))), 201);
        String holdCode = hold.get("hold").get("code").asString();
        assertThat(hold.get("hold").get("status").asString()).isEqualTo("OPEN");
        assertThat(hold.get("items").get(0).get("currentState").asString()).isEqualTo("WAITING");

        JsonNode rejected = unit(event("IN", xray, null, c));
        assertThat(rejected.get("error_code").asString()).isEqualTo("execution.unitHeld");
        assertThat(rejected.get("message").asString()).contains(holdCode);

        String id = hold.get("hold").get("id").asString();
        String item = hold.get("items").get(0).get("id").asString();
        assertThat(call(post(HOLDS + "/" + id + "/release").contentType(MediaType.APPLICATION_JSON).content("""
                {"itemIds":["%s"],"remark":""}""".formatted(item))).getStatus()).isEqualTo(400);
        JsonNode released = body(call(post(HOLDS + "/" + id + "/release").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"itemIds":["%s"],"remark":"复测张力正常"}""".formatted(item))), 200);
        assertThat(released.get("hold").get("status").asString()).isEqualTo("CLOSED");
        assertThat(released.get("items").get(0).get("status").asString()).isEqualTo("RELEASED");
        assertThat(unit(event("IN", xray, null, c)).get("status").asString()).isEqualTo("OK");
        // 放行不改任何过站数据
        assertThat(jdbc.sql("select count(*) from execution.pass_record where unit_code = :c").param("c", c)
                .query(Long.class).single()).isEqualTo(2L);
    }

    @Test
    void 到指定工序前才拦截_批次冻结拦住新诞生的在制品_设备时间段圈定() throws Exception {
        JsonNode batch = activatedBatch(winder);
        String c = code("C");
        unit(event("IN", winder, null, c));
        unit(event("OUT", winder, "OK", c));

        body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"MATERIAL_ABNORMAL","blockOperationId":"%d","batchIds":["%s"]}"""
                .formatted(opPack, batch.get("id").asString()))), 201);
        // 包装前才拦：X 光照常过站，进包装被拒
        assertThat(unit(event("IN", xray, null, c)).get("status").asString()).isEqualTo("OK");
        assertThat(unit(event("OUT", xray, "OK", c)).get("state").asString()).isEqualTo("WAITING");
        assertThat(unit(event("IN", packer, null, c)).get("error_code").asString()).isEqualTo("execution.unitHeld");
        // 新诞生的同批次在制品在卷绕照常诞生
        assertThat(unit(event("IN", winder, null, code("C"))).get("status").asString()).isEqualTo("OK");

        // 立即拦截的批次冻结：新在制品不能诞生
        body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"MATERIAL_ABNORMAL","batchIds":["%s"]}""".formatted(batch.get("id").asString()))), 201);
        assertThat(unit(event("IN", winder, null, code("C"))).get("error_code").asString())
                .isEqualTo("execution.unitHeld");

        // 按设备 + 时间段圈定：卷绕机上进过站的 3 个都圈进来
        long eq = jdbc.sql("select id from masterdata.equipment where code = :c").param("c", winder)
                .query(Long.class).single();
        JsonNode window = body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"PROCESS_ABNORMAL","window":{"equipmentId":"%d","from":"%s","to":"%s"}}"""
                .formatted(eq, OffsetDateTime.now().minusHours(1), OffsetDateTime.now().plusMinutes(1)))), 201);
        assertThat(window.get("items").size()).isEqualTo(2);
        assertThat(window.get("hold").get("scopeNote").asString()).contains(winder);
    }

    @Test
    void 不良品返工受复投次数限制_让步放行要原因_报废后不能进站() throws Exception {
        JsonNode batch = activatedBatch(winder);
        String c = code("C");
        toXrayNg(c);

        JsonNode pending = body(call(get(DISPOSITIONS + "/pending-units").param("keyword", c)), 200);
        assertThat(pending.get("total").asInt()).isEqualTo(1);
        assertThat(pending.get("items").get(0).get("ngCode").asString()).isEqualTo("X01");
        JsonNode targets = body(call(get(DISPOSITIONS + "/rework-targets").param("code", c)), 200);
        assertThat(targets.size()).isEqualTo(2);

        // 返工回卷绕：X 光不能直接进，要先回卷绕
        JsonNode rework = dispose("UNIT", "REWORK", c, opWind, null);
        assertThat(rework.get("items").get(0).get("stateAfter").asString()).isEqualTo("WAITING");
        assertThat(rework.get("items").get(0).get("targetOperationCode").asString()).isNotBlank();
        assertThat(unit(event("IN", xray, null, c)).get("error_code").asString()).isEqualTo("execution.wrongOperation");
        assertThat(unit(event("IN", winder, null, c)).get("status").asString()).isEqualTo("OK");
        unit(event("OUT", winder, "OK", c));
        unit(event("IN", xray, null, c));
        unit(eventWithNg(xray, c));
        // 卷绕已经复投 1 次，复投次数 1：不能再返工到卷绕
        MockHttpServletResponse limit = disposeRaw("UNIT", "REWORK", c, opWind, null);
        assertThat(limit.getStatus()).isEqualTo(400);
        assertThat(limit.getContentAsString(StandardCharsets.UTF_8)).contains("execution.disposition.refeedLimit");

        // 让步放行：不选原因不行；选了以后去包装
        assertThat(disposeRaw("UNIT", "CONCESSION", c, null, null).getStatus()).isEqualTo(400);
        assertThat(dispose("UNIT", "CONCESSION", c, null, "WITHIN_TOLERANCE").get("items").get(0).get("stateAfter")
                .asString()).isEqualTo("WAITING");
        assertThat(unit(event("IN", packer, null, c)).get("status").asString()).isEqualTo("OK");

        // 报废：不能再进站；批次完工检查不算已报废的
        String s = code("C");
        toXrayNg(s);
        assertThat(dispose("UNIT", "SCRAP", s, null, "NOT_REPAIRABLE").get("items").get(0).get("stateAfter")
                .asString()).isEqualTo("SCRAPPED");
        assertThat(unit(event("IN", xray, null, s)).get("error_code").asString()).isEqualTo("execution.unitScrapped");
        List<String> open = activities.stream().flatMap(a -> a.openItems(batch.get("id").asLong()).stream()).toList();
        assertThat(String.join(",", open)).doesNotContain("SCRAPPED").doesNotContain("报废");
    }

    @Test
    void 冻结中的在制品处置后冻结单自动关闭() throws Exception {
        activatedBatch(winder);
        String c = code("C");
        toXrayNg(c);
        JsonNode hold = body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"INSPECTION_FAIL","unitCodes":["%s"]}""".formatted(c))), 201);
        JsonNode units = body(call(get(DISPOSITIONS + "/units").param("codes", c)), 200);
        assertThat(units.get(0).get("held").asBoolean()).isTrue();
        assertThat(units.get(0).get("actions").size()).isEqualTo(4);
        dispose("UNIT", "SCRAP", c, null, "NOT_REPAIRABLE");
        JsonNode after = body(call(get(HOLDS + "/" + hold.get("hold").get("id").asString())), 200);
        assertThat(after.get("hold").get("status").asString()).isEqualTo("CLOSED");
        assertThat(after.get("items").get(0).get("status").asString()).isEqualTo("DISPOSED");
        assertThat(after.get("items").get(0).get("dispositionCode").asString()).startsWith("QD");
    }

    @Test
    void 物料批次冻结_放行恢复原状态_报废过账() throws Exception {
        long warehouse = jdbc.sql("""
                        insert into inventory.warehouse (code, name, kind, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '原材料库', 'RAW', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("WH")).query(Long.class).single();
        String foil = material("铝箔", "m", "RAW");
        String lotNo = code("LOT");
        long lot = posting.post(List.of(new Movement(MovementType.INIT, warehouse, null,
                new LotSpec(Long.parseLong(foil), lotNo, null, null, null), new BigDecimal("120"), null, null, null)))
                .getFirst().lotId();

        JsonNode options = body(call(get(HOLDS + "/lots").param("lotNo", lotNo)), 200);
        assertThat(options.get(0).get("qty").decimalValue()).isEqualByComparingTo("120");
        JsonNode hold = body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"MATERIAL_ABNORMAL","lotIds":["%d"]}""".formatted(lot))), 201);
        assertThat(lotQuality(lot)).isEqualTo("BLOCKED");
        body(call(post(HOLDS + "/" + hold.get("hold").get("id").asString() + "/release")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"itemIds":["%s"],"remark":"供应商报告合格"}""".formatted(
                        hold.get("items").get(0).get("id").asString()))), 200);
        assertThat(lotQuality(lot)).isEqualTo("RELEASED");

        body(call(post(HOLDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"reasonCode":"MATERIAL_ABNORMAL","lotIds":["%d"]}""".formatted(lot))), 201);
        JsonNode pending = body(call(get(DISPOSITIONS + "/pending-lots")), 200);
        assertThat(pending.toString()).contains(lotNo);
        JsonNode scrap = body(call(post(DISPOSITIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"targetType":"MATERIAL_LOT","action":"SCRAP","lotIds":["%d"],"reasonCode":"NOT_REPAIRABLE"}"""
                .formatted(lot))), 201);
        assertThat(scrap.get("items").get(0).get("scrapQty").decimalValue()).isEqualByComparingTo("120");
        assertThat(jdbc.sql("select qty from inventory.stock where lot_id = :l").param("l", lot)
                .query(BigDecimal.class).single()).isEqualByComparingTo("0");
        assertThat(jdbc.sql("select count(*) from inventory.stock_movement where lot_id = :l and movement_type = 'QUALITY_SCRAP'")
                .param("l", lot).query(Long.class).single()).isEqualTo(1L);
        assertThat(lotQuality(lot)).isEqualTo("BLOCKED");
        // 返工不能用在物料批次上
        assertThat(call(post(DISPOSITIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"targetType":"MATERIAL_LOT","action":"REWORK","lotIds":["%d"]}""".formatted(lot))).getStatus())
                .isEqualTo(400);
    }

    @Test
    void 没有权限不能冻结和处置() throws Exception {
        RequestPostProcessor viewer = user("viewer").authorities(() -> "quality.hold.read",
                () -> "quality.disposition.read");
        assertThat(mvc.perform(post(HOLDS).with(viewer).with(xsrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reasonCode\":\"OTHER\",\"unitCodes\":[\"X\"]}")).andReturn().getResponse()
                .getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post(DISPOSITIONS).with(viewer).with(xsrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetType\":\"UNIT\",\"action\":\"SCRAP\",\"unitCodes\":[\"X\"]}"))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    // ---------- 工具 ----------

    private void toXrayNg(String c) throws Exception {
        unit(event("IN", winder, null, c));
        unit(event("OUT", winder, "OK", c));
        unit(event("IN", xray, null, c));
        assertThat(unit(eventWithNg(xray, c)).get("state").asString()).isEqualTo("HOLD_NG");
    }

    private JsonNode dispose(String type, String action, String c, Long targetOp, String reason) throws Exception {
        return body(disposeRaw(type, action, c, targetOp, reason), 201);
    }

    private MockHttpServletResponse disposeRaw(String type, String action, String c, Long targetOp, String reason)
            throws Exception {
        String body = """
                {"targetType":"%s","action":"%s","unitCodes":["%s"]%s%s}""".formatted(type, action, c,
                targetOp == null ? "" : ",\"targetOperationId\":\"" + targetOp + "\"",
                reason == null ? "" : ",\"reasonCode\":\"" + reason + "\"");
        return call(post(DISPOSITIONS).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String lotQuality(long lot) {
        return jdbc.sql("select quality_status from inventory.material_lot where id = :id").param("id", lot)
                .query(String.class).single();
    }

    private String event(String type, String equipment, String result, String unitCode) {
        String unit = result == null ? "{\"code\":\"%s\"}".formatted(unitCode)
                : "{\"code\":\"%s\",\"result\":\"%s\"}".formatted(unitCode, result);
        return """
                {"event_id":"%s","event_type":"%s","equipment_code":"%s","payload":{"units":[%s]}}"""
                .formatted(UUID.randomUUID(), type, equipment, unit);
    }

    private String eventWithNg(String equipment, String unitCode) {
        return """
                {"event_id":"%s","event_type":"OUT","equipment_code":"%s",
                 "payload":{"units":[{"code":"%s","result":"NG","ng_code":"X01"}]}}"""
                .formatted(UUID.randomUUID(), equipment, unitCode);
    }

    private JsonNode unit(String eventBody) throws Exception {
        MockHttpServletResponse response = mvc.perform(post(EVENTS).content(eventBody)
                .contentType(MediaType.APPLICATION_JSON).header("X-EIP-Token", IntegrationTest.EIP_TOKEN))
                .andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("results").get(0);
    }

    // ---------- 准备数据 ----------

    private JsonNode activatedBatch(String equipmentCode) throws Exception {
        JsonNode order = body(call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":1000}""".formatted(cell))), 201);
        JsonNode detail = body(call(post(ORDERS + "/" + order.get("id").asString() + "/release")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"routes":{},"excluded":[],"version":%d}""".formatted(order.get("version").asInt()))), 200);
        JsonNode batch = detail.get("batches").get(0);
        long eq = jdbc.sql("select id from masterdata.equipment where code = :c").param("c", equipmentCode)
                .query(Long.class).single();
        body(call(post(ACTIVATIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"equipmentIds":["%d"],"batchId":"%s"}""".formatted(eq, batch.get("id").asString()))), 200);
        return batch;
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

    private String equipment(long model, long station) {
        String c = code("EQ");
        long id = jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:c, '设备', :m, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", c).param("m", model).query(Long.class).single();
        jdbc.sql("insert into masterdata.equipment_station (equipment_id, station_id) values (:e, :s)")
                .param("e", id).param("s", station).update();
        return c;
    }

    private void route(String product, long[] operations, long line) {
        long route = jdbc.sql("""
                        insert into masterdata.route (product_id, revision, names, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:p, 'A', '{"zh-CN":"流程"}', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("p", Long.parseLong(product)).query(Long.class).single();
        long branch = jdbc.sql("""
                        insert into masterdata.route_branch (route_id, kind, sort_order) values (:r, 'SEGMENT', 0)
                        returning id""")
                .param("r", route).query(Long.class).single();
        jdbc.sql("insert into masterdata.route_line (branch_id, line_id, route_id) values (:b, :l, :r)")
                .param("b", branch).param("l", line).param("r", route).update();
        for (int i = 0; i < operations.length; i++) {
            jdbc.sql("""
                            insert into masterdata.route_step (route_id, branch_id, operation_id, seq, yield_percent, wip_unit,
                                max_refeeds)
                            values (:r, :b, :o, :s, 99, 'pcs', 1)""")
                    .param("r", route).param("b", branch).param("o", operations[i]).param("s", i + 1).update();
        }
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(PLANNER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
