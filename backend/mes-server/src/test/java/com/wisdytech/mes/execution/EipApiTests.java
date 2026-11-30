package com.wisdytech.mes.execution;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.execution.engine.EventService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * EIP 进出站的接口测试（2026-11-25 第一版）：在段的第一道工序诞生、没有激活就拒绝、按流程顺序进站、
 * OK 走完流程、NG 等处置后不能进站、同一个事件只处理一次、一托多颗各自返回结果、批次第一颗诞生时开工、
 * 有在制品时批次不能完工、暂停的批次拒绝、令牌不对拒绝。
 */
@IntegrationTest
class EipApiTests {

    private static final String EVENTS = "/eip/v1/events";
    private static final String ORDERS = "/api/planning/orders";
    private static final String BATCHES = "/api/planning/batches";
    private static final String ACTIVATIONS = "/api/production/activations";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor PLANNER = user("planner").authorities(
            () -> "production.activation.read", () -> "production.activation.activate",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.release",
            () -> "planning.batch.read", () -> "planning.batch.pause", () -> "planning.batch.resume",
            () -> "planning.batch.complete", () -> "masterdata.material.create");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventService events;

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

    /** 电芯流程 卷绕 → X 光 → 包装，只在 A 线；每道工序一台设备 */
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
    void 诞生_按顺序过站_走完流程_批次开工_合格产出() throws Exception {
        JsonNode batch = activatedBatch(winder);
        String c = code("C");

        JsonNode r = unit(event("IN", winder, null, c));
        assertThat(r.get("status").asString()).isEqualTo("OK");
        assertThat(r.get("state").asString()).isEqualTo("IN_PROCESS");
        assertThat(batchStatus(batch)).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.sql("""
                        select o.status from planning.production_order o join planning.batch b on b.order_id = o.id
                        where b.id = :b""").param("b", batch.get("id").asLong()).query(String.class).single())
                .isEqualTo("IN_PROGRESS");
        // 同一个工位重复进站（设备重发但换了 event_id）：成功，不重复记录
        assertThat(unit(event("IN", winder, null, c)).get("status").asString()).isEqualTo("OK");

        assertThat(unit(event("OUT", winder, "OK", c)).get("state").asString()).isEqualTo("WAITING");
        // 跳过 X 光直接去包装：拒绝，告诉应该去哪
        JsonNode wrong = unit(event("IN", packer, null, c));
        assertThat(wrong.get("error_code").asString()).isEqualTo("execution.wrongOperation");
        assertThat(unit(event("IN", xray, null, c)).get("status").asString()).isEqualTo("OK");
        assertThat(unit(event("OUT", xray, "OK", c)).get("state").asString()).isEqualTo("WAITING");
        assertThat(unit(event("IN", packer, null, c)).get("status").asString()).isEqualTo("OK");
        assertThat(unit(event("OUT", packer, "OK", c)).get("state").asString()).isEqualTo("DONE");
        assertThat(unit(event("IN", xray, null, c)).get("error_code").asString()).isEqualTo("execution.unitDone");

        List<String> passes = jdbc.sql("""
                        select result || ':' || (production_day is not null) || ':' || (out_time is not null)
                        from execution.pass_record where unit_code = :c order by in_time""")
                .param("c", c).query(String.class).list();
        assertThat(passes).containsExactly("OK:true:true", "OK:true:true", "OK:true:true");
        // 过站时自动记下工单工艺快照的版本号（2026-11-29）：工单还没有快照时第一次过站复制出 v1
        assertThat(jdbc.sql("select distinct spec_revision from execution.pass_record where unit_code = :c")
                .param("c", c).query(Integer.class).list()).containsExactly(1);

        // 合格产出 = 本工单流程做完的在制品
        long wo = jdbc.sql("select work_order_id from execution.unit where code = :c").param("c", c)
                .query(Long.class).single();
        BigDecimal good = activities.stream().map(a -> a.goodQuantity(wo, null)).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(good).isEqualByComparingTo("1");
    }

    @Test
    void 没有激活拒绝_非首道工序不能诞生_设备不认识_令牌不对() throws Exception {
        String c = code("C");
        assertThat(unit(event("IN", winder, null, c)).get("error_code").asString())
                .isEqualTo("execution.noActiveBatch");
        // X 光机激活了批次，但 X 光不是赋码工序也不是第一道
        activatedBatch(xray);
        assertThat(unit(event("IN", xray, null, c)).get("error_code").asString())
                .isEqualTo("execution.unknownUnit");
        // 改成赋码工序以后可以诞生
        jdbc.sql("update masterdata.operation set coding_point = true where id = :o").param("o", opXray).update();
        events.refreshSnapshot();
        assertThat(unit(event("IN", xray, null, c)).get("status").asString()).isEqualTo("OK");

        JsonNode unknown = eip(post(EVENTS).content(event("IN", "NO-SUCH-EQ", null, code("C"))), 200);
        assertThat(unknown.get("status").asString()).isEqualTo("REJECTED");
        assertThat(unknown.get("error_code").asString()).isEqualTo("execution.equipmentUnknown");

        MockHttpServletResponse noToken = mvc.perform(post(EVENTS).contentType(MediaType.APPLICATION_JSON)
                .content(event("IN", winder, null, code("C")))).andReturn().getResponse();
        assertThat(noToken.getStatus()).isEqualTo(401);
        MockHttpServletResponse badToken = mvc.perform(post(EVENTS).contentType(MediaType.APPLICATION_JSON)
                .header("X-EIP-Token", "wrong-token-0000000000").content(event("IN", winder, null, code("C"))))
                .andReturn().getResponse();
        assertThat(badToken.getStatus()).isEqualTo(401);
        // 格式不对：400
        MockHttpServletResponse invalid = mvc.perform(post(EVENTS).contentType(MediaType.APPLICATION_JSON)
                .header("X-EIP-Token", IntegrationTest.EIP_TOKEN).content("{\"event_type\":\"IN\"}"))
                .andReturn().getResponse();
        assertThat(invalid.getStatus()).isEqualTo(400);
    }

    @Test
    void NG等处置不能进站_NG代码要登记过_英文提示() throws Exception {
        activatedBatch(winder);
        String c = code("C");
        unit(event("IN", winder, null, c));
        unit(event("OUT", winder, "OK", c));
        unit(event("IN", xray, null, c));
        // NG 不带代码、代码没登记：拒绝，在制品还在进站中
        assertThat(unit(event("OUT", xray, "NG", c)).get("error_code").asString())
                .isEqualTo("execution.ngCodeRequired");
        assertThat(unit(eventWithNg(xray, c, "ZZZ")).get("error_code").asString())
                .isEqualTo("execution.ngCodeUnknown");
        JsonNode ng = unit(eventWithNg(xray, c, "X01"));
        assertThat(ng.get("state").asString()).isEqualTo("HOLD_NG");
        assertThat(jdbc.sql("select ng_code from execution.pass_record where unit_code = :c and result = 'NG'")
                .param("c", c).query(String.class).single()).isEqualTo("X01");

        JsonNode hold = eip(post(EVENTS).header("Accept-Language", "en-US").content(event("IN", packer, null, c)), 200)
                .get("results").get(0);
        assertThat(hold.get("error_code").asString()).isEqualTo("execution.unitOnHold");
        assertThat(hold.get("message").asString()).contains("waiting for disposition");
    }

    @Test
    void 同一个事件只处理一次_一托多颗各自返回() throws Exception {
        activatedBatch(winder);
        String c1 = code("C");
        String c2 = code("C");
        String id = UUID.randomUUID().toString();
        String body = """
                {"event_id":"%s","event_type":"IN","equipment_code":"%s","station_code":"%s",
                 "payload":{"units":["%s","%s",{"code":""}]}}""".formatted(id, winder, winderStation, c1, c2);
        JsonNode first = eip(post(EVENTS).content(body), 200);
        assertThat(first.get("duplicate").asBoolean()).isFalse();
        assertThat(first.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(first.get("results").valueStream().map(r -> r.get("status").asString()).toList())
                .containsExactly("OK", "OK", "REJECTED");
        assertThat(first.get("results").get(2).get("error_code").asString()).isEqualTo("execution.codeRequired");

        JsonNode again = eip(post(EVENTS).content(body), 200);
        assertThat(again.get("duplicate").asBoolean()).isTrue();
        assertThat(again.get("results").valueStream().map(r -> r.get("status").asString()).toList())
                .containsExactly("OK", "OK", "REJECTED");
        assertThat(jdbc.sql("select count(*) from execution.pass_record where unit_code in (:c)")
                .param("c", List.of(c1, c2)).query(Long.class).single()).isEqualTo(2);

        // 一次发多个事件（数组）
        JsonNode array = eip(post(EVENTS).content("[" + event("OUT", winder, "OK", c1) + ","
                + event("OUT", winder, "OK", c2) + "]"), 200);
        assertThat(array.size()).isEqualTo(2);
        assertThat(array.get(1).get("results").get(0).get("state").asString()).isEqualTo("WAITING");
    }

    @Test
    void 有在制品时批次不能完工_不能撤回_暂停的批次拒绝() throws Exception {
        JsonNode batch = activatedBatch(winder);
        String c = code("C");
        unit(event("IN", winder, null, c));
        long batchId = batch.get("id").asLong();

        List<String> released = new ArrayList<>();
        activities.forEach(a -> released.addAll(a.releasedActivities(List.of(), List.of(batchId))));
        assertThat(released).isNotEmpty();
        MockHttpServletResponse complete = act(batch, "complete");
        assertThat(complete.getStatus()).isEqualTo(409);
        assertThat(json.readTree(complete.getContentAsString(StandardCharsets.UTF_8)).get("code").asString())
                .isEqualTo("planning.batch.openItems");

        assertThat(act(batch, "pause").getStatus()).isEqualTo(200);
        events.refreshSnapshot();
        unit(event("OUT", winder, "OK", c));
        JsonNode paused = unit(event("IN", xray, null, c));
        assertThat(paused.get("error_code").asString()).isEqualTo("execution.batchNotOpen");
        assertThat(act(batch, "resume").getStatus()).isEqualTo(200);
        assertThat(batchStatus(batch)).isEqualTo("IN_PROGRESS");
    }

    // ---------- 设备事件 ----------

    private String event(String type, String equipment, String result, String unitCode) {
        String unit = result == null ? "\"" + unitCode + "\""
                : "{\"code\":\"%s\",\"result\":\"%s\",\"params\":{\"t\":1.5}}".formatted(unitCode, result);
        return """
                {"event_id":"%s","source":"TEST","event_type":"%s","equipment_code":"%s",
                 "device_time":"2026-11-25T08:30:00+01:00","payload":{"units":[%s]}}"""
                .formatted(UUID.randomUUID(), type, equipment, unit);
    }

    private String eventWithNg(String equipment, String unitCode, String ngCode) {
        return """
                {"event_id":"%s","event_type":"OUT","equipment_code":"%s",
                 "payload":{"units":[{"code":"%s","result":"NG","ng_code":"%s"}]}}"""
                .formatted(UUID.randomUUID(), equipment, unitCode, ngCode);
    }

    private JsonNode unit(String eventBody) throws Exception {
        return eip(post(EVENTS).content(eventBody), 200).get("results").get(0);
    }

    private JsonNode eip(AbstractMockHttpServletRequestBuilder<?> request, int expected) throws Exception {
        MockHttpServletResponse response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .header("X-EIP-Token", IntegrationTest.EIP_TOKEN)).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expected);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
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

    private String batchStatus(JsonNode batch) {
        return jdbc.sql("select status from planning.batch where id = :id").param("id", batch.get("id").asLong())
                .query(String.class).single();
    }

    private MockHttpServletResponse act(JsonNode batch, String action) throws Exception {
        int version = body(call(get(BATCHES + "/" + batch.get("id").asString())), 200).get("batch").get("version").asInt();
        return call(post(BATCHES + "/" + batch.get("id").asString() + "/" + action)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(version)));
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
                            insert into masterdata.route_step (route_id, branch_id, operation_id, seq, yield_percent, wip_unit)
                            values (:r, :b, :o, :s, 99, 'pcs')""")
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
