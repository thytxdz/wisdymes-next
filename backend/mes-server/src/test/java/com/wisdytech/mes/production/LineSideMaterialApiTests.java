package com.wisdytech.mes.production;

import com.wisdytech.mes.IntegrationTest;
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
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 物料与线边第 1 批的接口测试（2026-11-26）：线边库（启用前必须绑产线和工序）、领料（不能超过还能领的）、
 * 补料（必须有原因）、收料确认（按批次入线边库存、收满自动关闭、不能多收）、关闭（没收过的算作废，不再占用需求）、
 * 退料（不能超过结存，提交时扣库存）、期初导入（有错整批不导入）、库存不能为负、流水只能新增。
 */
@IntegrationTest
class LineSideMaterialApiTests {

    private static final String WAREHOUSES = "/api/production/line-warehouses";
    private static final String REQUESTS = "/api/production/material-requests";
    private static final String STOCK = "/api/production/line-stock";
    private static final String ORDERS = "/api/planning/orders";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor OPERATOR = user("operator").authorities(
            () -> "production.lineWarehouse.read", () -> "production.lineWarehouse.create",
            () -> "production.lineWarehouse.edit", () -> "production.lineWarehouse.delete",
            () -> "production.materialRequest.read", () -> "production.materialRequest.create",
            () -> "production.materialRequest.edit", () -> "production.materialRequest.delete",
            () -> "production.materialRequest.submit", () -> "production.materialRequest.receive",
            () -> "production.materialRequest.close",
            () -> "production.lineStock.read", () -> "production.lineStock.import",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.release",
            () -> "masterdata.material.read", () -> "masterdata.material.create");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String cell;
    String glue;
    String nmp;
    String cap;
    String glueCode;
    long mixing;
    long assembly;
    long line;
    long workOrder;
    String workOrderCode;
    long warehouse;
    String warehouseCode;

    /**
     * 电芯 1000 pcs：制胶工序用胶 2 kg、NMP 3 kg，装配工序用盖板 1000 pcs。线边库服务这条线的制胶工序。
     */
    @BeforeEach
    void setUp() throws Exception {
        cell = material("电芯", "pcs", "FG");
        glue = material("胶", "kg", "RAW");
        nmp = material("NMP", "kg", "RAW");
        cap = material("盖板", "pcs", "RAW");
        glueCode = body(call(get(MATERIALS + "/" + glue)), 200).get("code").asString();
        mixing = operation("制胶");
        assembly = operation("装配");
        long site = plant("SITE", null, null);
        line = plant("LINE", site, null);
        long bom = bom(cell, "1000", "pcs");
        bomItem(bom, 1, mixing, glue, "2", "kg");
        bomItem(bom, 2, mixing, nmp, "3", "kg");
        bomItem(bom, 3, assembly, cap, "1000", "pcs");
        route(cell, new long[] {mixing, assembly}, "pcs", line);

        JsonNode order = body(call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":1000}""".formatted(cell))), 201);
        JsonNode released = body(call(post(ORDERS + "/" + order.get("id").asString() + "/release")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"routes":{},"excluded":[],"version":%d}""".formatted(order.get("version").asInt()))), 200);
        workOrder = released.get("workOrders").get(0).get("id").asLong();
        workOrderCode = released.get("workOrders").get(0).get("code").asString();

        warehouseCode = code("LS");
        JsonNode w = body(call(post(WAREHOUSES).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"正极线边库","lineIds":["%d"],"operationIds":["%d"],"activate":true}"""
                .formatted(warehouseCode, line, mixing))), 201);
        warehouse = w.get("id").asLong();
        assertThat(w.get("status").asString()).isEqualTo("ACTIVE");
    }

    @Test
    void 线边库_启用前必须绑产线和工序_只有草稿能删除() throws Exception {
        JsonNode draft = body(call(post(WAREHOUSES).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s"}""".formatted(code("LS")))), 201);
        assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
        assertThat(draft.get("missingFields").valueStream().map(JsonNode::asString).toList())
                .containsExactlyInAnyOrder("name", "lineIds", "operationIds");
        MockHttpServletResponse incomplete = call(post(WAREHOUSES + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"%s\"]}".formatted(draft.get("id").asString())));
        assertThat(incomplete.getStatus()).isEqualTo(400);
        // 编码重复
        assertThat(error(call(post(WAREHOUSES).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s"}""".formatted(warehouseCode)))))
                .isEqualTo("inventory.warehouse.codeDuplicated");
        // 启用的不能删除，草稿可以
        assertThat(call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete(WAREHOUSES + "/" + warehouse)).getStatus()).isEqualTo(409);
        assertThat(call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete(WAREHOUSES + "/" + draft.get("id").asString())).getStatus()).isEqualTo(204);
        JsonNode options = body(call(get(WAREHOUSES + "/options")), 200);
        assertThat(options.get("operations").valueStream().map(o -> o.get("id").asLong()).toList()).contains(mixing);
    }

    @Test
    void 领料_收料_自动关闭_不能多领多收_关闭作废() throws Exception {
        // 可选工单按线边库的产线过滤
        JsonNode wos = body(call(get(REQUESTS + "/work-orders?warehouseId=" + warehouse)), 200);
        java.util.List<String> woIds = new java.util.ArrayList<>();
        wos.forEach(w -> woIds.add(w.get("id").asString()));
        assertThat(woIds).contains(String.valueOf(workOrder));
        // 计划：只有制胶工序的胶和 NMP，没有装配的盖板
        JsonNode plan = body(call(get(REQUESTS + "/plan?workOrderId=" + workOrder + "&warehouseId=" + warehouse)), 200);
        assertThat(plan.size()).isEqualTo(2);
        assertThat(qty(planOf(plan, glue).get("required"))).isEqualByComparingTo("2");
        assertThat(qty(planOf(plan, glue).get("remaining"))).isEqualByComparingTo("2");

        JsonNode first = create("PICK", null, line(glue, null, "1.5"));
        assertThat(first.get("request").get("code").asString()).startsWith("MR");
        assertThat(first.get("request").get("workOrderCode").asString()).isEqualTo(workOrderCode);
        // 草稿也占用需求：还能领 0.5
        assertThat(error(createResponse("PICK", null, line(glue, null, "1")))).isEqualTo("production.request.overRemaining");
        assertThat(error(createResponse("PICK", null, line(cap, null, "1"))))
                .isEqualTo("production.request.materialNotInPlan");

        JsonNode submitted = act(first, "submit");
        assertThat(submitted.get("request").get("status").asString()).isEqualTo("SUBMITTED");
        long lineId = submitted.get("lines").get(0).get("id").asLong();
        // 不能多收
        assertThat(error(receive(submitted, lineId, "L-" + code("G"), "2"))).isEqualTo("production.request.overReceive");
        // 分两个批次收满 → 自动关闭
        String lot1 = "L1-" + code("G");
        String lot2 = "L2-" + code("G");
        JsonNode partly = body(receive(submitted, lineId, lot1, "1"), 200);
        assertThat(partly.get("request").get("status").asString()).isEqualTo("SUBMITTED");
        JsonNode closed = body(receive(partly, lineId, lot2, "0.5"), 200);
        assertThat(closed.get("request").get("status").asString()).isEqualTo("CLOSED");
        assertThat(qty(closed.get("lines").get(0).get("receivedQty"))).isEqualByComparingTo("1.5");
        assertThat(closed.get("receipts").size()).isEqualTo(2);

        // 线边库存和流水
        JsonNode stock = body(call(get(STOCK + "?warehouseId=" + warehouse)), 200);
        assertThat(stock.get("total").asInt()).isEqualTo(2);
        JsonNode row1 = stock.get("items").valueStream().filter(r -> r.get("lotNo").asString().equals(lot1))
                .findFirst().orElseThrow();
        assertThat(qty(row1.get("qty"))).isEqualByComparingTo("1");
        assertThat(row1.get("materialCode").asString()).isEqualTo(glueCode);
        assertThat(row1.get("quality").asString()).isEqualTo("RELEASED");
        JsonNode movements = body(call(get(STOCK + "/movements?lotId=" + row1.get("lotId").asString())), 200);
        assertThat(movements.size()).isEqualTo(1);
        assertThat(movements.get(0).get("type").asString()).isEqualTo("RECEIPT_TO_LINE");
        assertThat(movements.get(0).get("refDocCode").asString()).isEqualTo(closed.get("request").get("code").asString());

        // 已领满：领料被拒，提交的领料单没收就关闭 = 作废，不再占用需求
        JsonNode nmpPick = act(create("PICK", null, line(nmp, null, "3")), "submit");
        assertThat(qty(planOf(body(call(get(REQUESTS + "/plan?workOrderId=" + workOrder + "&warehouseId=" + warehouse)),
                200), nmp).get("remaining"))).isEqualByComparingTo("0");
        JsonNode cancelled = act(nmpPick, "close");
        assertThat(cancelled.get("request").get("status").asString()).isEqualTo("CANCELLED");
        assertThat(qty(planOf(body(call(get(REQUESTS + "/plan?workOrderId=" + workOrder + "&warehouseId=" + warehouse)),
                200), nmp).get("remaining"))).isEqualByComparingTo("3");

        // 已提交的不能改、不能删
        assertThat(error(call(put(REQUESTS + "/" + closed.get("request").get("id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(saveBody("PICK", null, closed.get("request")
                        .get("version").asInt(), line(glue, null, "0.1")))))).isEqualTo("production.request.notDraft");
    }

    @Test
    void 补料必须有原因_不限数量() throws Exception {
        JsonNode draft = create("SUPPLEMENT", null, line(glue, null, "5"));
        assertThat(error(call(post(REQUESTS + "/" + draft.get("request").get("id").asString() + "/submit")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(draft.get("request").get("version").asInt())))))
                .isEqualTo("production.request.reasonRequired");
        assertThat(error(createResponse("SUPPLEMENT", "NO_SUCH", line(glue, null, "5"))))
                .isEqualTo("production.request.reasonInvalid");
        JsonNode withReason = create("SUPPLEMENT", "SCRAP", line(glue, null, "5"));
        assertThat(withReason.get("request").get("reasonLabel").asString()).isEqualTo("生产报废");
        JsonNode submitted = act(withReason, "submit");
        assertThat(submitted.get("request").get("status").asString()).isEqualTo("SUBMITTED");
        // 列表查询（带筛选条件）
        JsonNode list = body(call(get(REQUESTS + "?type=SUPPLEMENT&status=SUBMITTED&keyword=MR")), 200);
        assertThat(list.get("total").asInt()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void 退料_不能超过结存_提交时扣库存_库存不能为负_流水只能新增() throws Exception {
        String lot = "R-" + code("G");
        JsonNode pick = act(create("PICK", null, line(glue, null, "1")), "submit");
        body(receive(pick, pick.get("lines").get(0).get("id").asLong(), lot, "1"), 200);
        long lotId = jdbc.sql("select id from inventory.material_lot where lot_no = :n").param("n", lot)
                .query(Long.class).single();

        assertThat(error(createResponse("RETURN", "SURPLUS", line(null, lotId, "2")))).isEqualTo("production.request.overStock");
        JsonNode a = create("RETURN", "SURPLUS", line(null, lotId, "0.6"));
        JsonNode b = create("RETURN", "SURPLUS", line(null, lotId, "0.6"));
        assertThat(a.get("lines").get(0).get("lotNo").asString()).isEqualTo(lot);
        JsonNode done = act(a, "submit");
        assertThat(done.get("request").get("status").asString()).isEqualTo("CLOSED");
        assertThat(stockQty(lotId)).isEqualByComparingTo("0.4");
        // 第二张提交时结存只剩 0.4：拒绝，库存不变
        assertThat(error(call(post(REQUESTS + "/" + b.get("request").get("id").asString() + "/submit")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(b.get("request").get("version").asInt())))))
                .isEqualTo("production.request.overStock");
        assertThat(stockQty(lotId)).isEqualByComparingTo("0.4");
        JsonNode movements = body(call(get(STOCK + "/movements?lotId=" + lotId)), 200);
        assertThat(movements.get(0).get("type").asString()).isEqualTo("RETURN_FROM_LINE");
        assertThat(qty(movements.get(0).get("qtyDelta"))).isEqualByComparingTo("-0.6");
        assertThat(qty(movements.get(0).get("qtyAfter"))).isEqualByComparingTo("0.4");
        // 结存为 0 的默认不显示（这里还有 0.4）；可以选来退料
        JsonNode candidates = body(call(get(REQUESTS + "/return-candidates?warehouseId=" + warehouse)), 200);
        assertThat(candidates.get("total").asInt()).isEqualTo(1);

        // 数据库约束：库存不能为负；流水不能改、不能删
        assertThatThrownBy(() -> jdbc.sql("update inventory.stock set qty = -1 where lot_id = :l").param("l", lotId)
                .update()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update inventory.stock_movement set qty_delta = 9 where lot_id = :l")
                .param("l", lotId).update()).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> jdbc.sql("delete from inventory.stock_movement where lot_id = :l")
                .param("l", lotId).update()).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void 期初导入_有错整批不导入() throws Exception {
        String lot = "I-" + code("G");
        JsonNode bad = body(call(post(STOCK + "/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[
                  {"warehouseCode":"%s","materialCode":"%s","lotNo":"%s","quantity":"10","expiryDate":"2027-01-31"},
                  {"warehouseCode":"NO-SUCH","materialCode":"%s","lotNo":"%s","quantity":"-1"}
                ]}""".formatted(warehouseCode, glueCode, lot, glueCode, lot))), 200);
        assertThat(bad.get("errors").size()).isEqualTo(1);
        assertThat(bad.get("errors").get(0).asString()).startsWith("第 2 行");
        assertThat(jdbc.sql("select count(*) from inventory.material_lot where lot_no = :n").param("n", lot)
                .query(Long.class).single()).isZero();

        JsonNode ok = body(call(post(STOCK + "/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[{"warehouseCode":"%s","materialCode":"%s","lotNo":"%s","quantity":"10","supplierLot":"SUP-1",
                  "expiryDate":"2027-01-31"}]}""".formatted(warehouseCode.toLowerCase(), glueCode, lot))), 200);
        assertThat(ok.get("created").asInt()).isEqualTo(1);
        JsonNode stock = body(call(get(STOCK + "?keyword=" + lot)), 200);
        assertThat(stock.get("total").asInt()).isEqualTo(1);
        assertThat(stock.get("items").get(0).get("supplierLot").asString()).isEqualTo("SUP-1");
        assertThat(stock.get("items").get(0).get("expiryDate").asString()).isEqualTo("2027-01-31");
        assertThat(qty(stock.get("items").get(0).get("qty"))).isEqualByComparingTo("10");
    }

    // ---------- 准备数据 ----------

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

    private long plant(String kind, Long parent, String lineType) {
        return jdbc.sql("""
                        insert into masterdata.plant_unit (kind, code, name, parent_id, line_type, status, created_by,
                            created_at, updated_by, updated_at)
                        values (:k, :c, :n, :p, :lt, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("k", kind).param("c", code(kind.substring(0, 2))).param("n", kind).param("p", parent)
                .param("lt", "LINE".equals(kind) ? "PRODUCTION" : lineType).query(Long.class).single();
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
        jdbc.sql("insert into masterdata.route_line (branch_id, line_id, route_id) values (:b, :l, :r)")
                .param("b", branch).param("l", line).param("r", route).update();
        for (int i = 0; i < operations.length; i++) {
            jdbc.sql("""
                            insert into masterdata.route_step (route_id, branch_id, operation_id, seq, yield_percent, wip_unit)
                            values (:r, :b, :o, :s, 99, :w)""")
                    .param("r", route).param("b", branch).param("o", operations[i]).param("s", i + 1)
                    .param("w", wipUnit).update();
        }
    }

    // ---------- 调接口 ----------

    private static String line(String materialId, Long lotId, String quantity) {
        return "{\"materialId\":%s,\"lotId\":%s,\"quantity\":%s}".formatted(
                materialId == null ? "null" : "\"" + materialId + "\"", lotId == null ? "null" : "\"" + lotId + "\"",
                quantity);
    }

    private String saveBody(String type, String reason, Integer version, String... lines) {
        return "{\"type\":\"%s\",\"warehouseId\":\"%d\",\"workOrderId\":%s,\"reasonCode\":%s,\"lines\":[%s],\"version\":%s}"
                .formatted(type, warehouse, "RETURN".equals(type) ? "null" : "\"" + workOrder + "\"",
                        reason == null ? "null" : "\"" + reason + "\"", String.join(",", lines),
                        version == null ? "null" : version);
    }

    private MockHttpServletResponse createResponse(String type, String reason, String... lines) throws Exception {
        return call(post(REQUESTS).contentType(MediaType.APPLICATION_JSON).content(saveBody(type, reason, null, lines)));
    }

    private JsonNode create(String type, String reason, String... lines) throws Exception {
        return body(createResponse(type, reason, lines), 201);
    }

    private JsonNode act(JsonNode detail, String action) throws Exception {
        JsonNode r = detail.get("request");
        return body(call(post(REQUESTS + "/" + r.get("id").asString() + "/" + action)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(r.get("version").asInt()))),
                200);
    }

    private MockHttpServletResponse receive(JsonNode detail, long lineId, String lotNo, String quantity) throws Exception {
        JsonNode r = detail.get("request");
        return call(post(REQUESTS + "/" + r.get("id").asString() + "/receive").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"entries":[{"lineId":"%d","lotNo":"%s","quantity":%s,"supplierLot":"S-1"}]}"""
                        .formatted(r.get("version").asInt(), lineId, lotNo, quantity)));
    }

    private static JsonNode planOf(JsonNode plan, String materialId) {
        return plan.valueStream().filter(p -> p.get("materialId").asString().equals(materialId)).findFirst()
                .orElseThrow();
    }

    private BigDecimal stockQty(long lotId) {
        return jdbc.sql("select qty from inventory.stock where lot_id = :l and warehouse_id = :w")
                .param("l", lotId).param("w", warehouse).query(BigDecimal.class).single();
    }

    private static BigDecimal qty(JsonNode node) {
        return new BigDecimal(node.asString());
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(OPERATOR).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
