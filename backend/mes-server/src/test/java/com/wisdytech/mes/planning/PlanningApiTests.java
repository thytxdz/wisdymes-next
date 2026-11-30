package com.wisdytech.mes.planning;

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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 计划管理的接口测试（2026-11-24 决策）：订单下达时按 BOM 层级拆工单、冻结快照；整单一批 / 手动分批；
 * 批次计划数量合计不能超过订单数量；裂变批次只在起始工序所在的工单和上面各层有计划；
 * 批次、订单完工的规则（短交原因）；撤回删干净；不属于订单的工单；生产计划汇总订单数量。
 */
@IntegrationTest
class PlanningApiTests {

    private static final String ORDERS = "/api/planning/orders";
    private static final String WORK_ORDERS = "/api/planning/work-orders";
    private static final String BATCHES = "/api/planning/batches";
    private static final String PLANS = "/api/planning/plans";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor PLANNER = user("planner").authorities(
            () -> "planning.plan.read", () -> "planning.plan.create", () -> "planning.plan.edit",
            () -> "planning.plan.delete",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.edit",
            () -> "planning.order.delete", () -> "planning.order.release", () -> "planning.order.withdraw",
            () -> "planning.order.complete",
            () -> "planning.workOrder.read", () -> "planning.workOrder.create", () -> "planning.workOrder.edit",
            () -> "planning.workOrder.delete", () -> "planning.workOrder.release",
            () -> "planning.workOrder.withdraw", () -> "planning.workOrder.complete",
            () -> "planning.batch.read", () -> "planning.batch.create", () -> "planning.batch.edit",
            () -> "planning.batch.delete", () -> "planning.batch.release", () -> "planning.batch.withdraw",
            () -> "planning.batch.pause", () -> "planning.batch.complete", () -> "planning.batch.split",
            () -> "masterdata.material.read", () -> "masterdata.material.create");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String cell;
    String roll;
    String separator;
    String foil;
    long coating;
    long winding;
    long filling;

    /**
     * 电芯（pcs）：每 1000 pcs 用正极卷 50 m（半成品）、隔膜 60 m + 固定损耗 5 m；流程 卷绕（99%）→ 注液（98%）。
     * 正极卷（m）：每 1 m 用铝箔 1.02 m；流程 涂布（98%）。
     */
    @BeforeEach
    void setUp() throws Exception {
        cell = material("电芯", "pcs", "FG");
        roll = material("正极卷", "m", "FG");
        separator = material("隔膜", "m", "RAW");
        foil = material("铝箔", "m", "RAW");
        coating = operation("涂布");
        winding = operation("卷绕");
        filling = operation("注液");
        long cellBom = bom(cell, "1000", "pcs");
        bomItem(cellBom, 1, winding, roll, "50", "m", null);
        bomItem(cellBom, 2, winding, separator, "60", "m", "5");
        long rollBom = bom(roll, "1", "m");
        bomItem(rollBom, 1, coating, foil, "1.02", "m", null);
        route(cell, new long[] {winding, filling}, new String[] {"99", "98"}, "pcs");
        route(roll, new long[] {coating}, new String[] {"98"}, "m");
    }

    @Test
    void 订单下达_按BOM层级拆工单_冻结快照_整单一批_撤回删干净() throws Exception {
        JsonNode order = body(createOrder(null, "2000", "SINGLE"), 201);
        assertThat(order.get("status").asString()).isEqualTo("DRAFT");
        assertThat(order.get("code").asString()).startsWith("PO");
        String id = order.get("id").asString();

        JsonNode preview = body(call(get(ORDERS + "/" + id + "/release-preview")), 200);
        assertThat(preview.get("nodes").size()).isEqualTo(2);
        JsonNode rollNode = preview.get("nodes").get(1);
        assertThat(rollNode.get("path").asString()).isEqualTo("0.0");
        assertThat(rollNode.get("quantity").decimalValue()).isEqualByComparingTo("100");
        assertThat(rollNode.get("problems").isEmpty()).isTrue();

        JsonNode detail = body(release(id, order.get("version").asInt(), "{}", "[]"), 200);
        assertThat(detail.get("order").get("status").asString()).isEqualTo("RELEASED");
        JsonNode wos = detail.get("workOrders");
        assertThat(wos.size()).isEqualTo(2);
        assertThat(wos.get(0).get("code").asString()).isEqualTo(order.get("code").asString() + "-1");
        assertThat(wos.get(1).get("parentId").asString()).isEqualTo(wos.get(0).get("id").asString());
        assertThat(wos.get(1).get("quantity").decimalValue()).isEqualByComparingTo("100");

        // BOM 快照：隔膜需求 = 2000 ÷ 1000 × 60 + 5；正极卷这一行指向下层工单
        JsonNode top = body(call(get(WORK_ORDERS + "/" + wos.get(0).get("id").asString())), 200);
        assertThat(top.get("bom").get(1).get("requiredQuantity").decimalValue()).isEqualByComparingTo("125");
        assertThat(top.get("bom").get(0).get("childWorkOrderId").asString()).isEqualTo(wos.get(1).get("id").asString());
        assertThat(top.get("steps").size()).isEqualTo(2);

        // 整单一批：自动建一个已下达的批次，覆盖两个工段
        JsonNode batch = detail.get("batches").get(0);
        assertThat(batch.get("status").asString()).isEqualTo("RELEASED");
        assertThat(batch.get("workOrders").size()).isEqualTo(2);
        JsonNode plan = body(call(get(BATCHES + "/" + batch.get("id").asString())), 200).get("stepPlans");
        // 注液是最后一步：目标 = 2000；卷绕后面还有注液（98%）：2000 ÷ 0.98
        assertThat(stepTarget(plan, filling)).isEqualByComparingTo("2000");
        assertThat(stepTarget(plan, winding)).isEqualByComparingTo(new BigDecimal("2040.816327"));
        assertThat(stepTarget(plan, coating)).isEqualByComparingTo("100");
        // 整单一批不能再手动加批次
        assertThat(error(createBatch(id, "10"))).isEqualTo("planning.batch.singleMode");
        // 下达后不能改数量
        assertThat(error(call(put(ORDERS + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":3000,"version":%d}"""
                .formatted(cell, detail.get("order").get("version").asInt()))))).isEqualTo("planning.order.releasedFieldsLocked");

        // 撤回：工单、快照、批次全部删掉
        JsonNode withdrawn = body(call(post(ORDERS + "/" + id + "/withdraw").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(detail.get("order").get("version").asInt()))), 200);
        assertThat(withdrawn.get("status").asString()).isEqualTo("DRAFT");
        assertThat(jdbc.sql("select count(*) from planning.work_order where order_id = :id").param("id", Long.parseLong(id))
                .query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from planning.batch where order_id = :id").param("id", Long.parseLong(id))
                .query(Integer.class).single()).isZero();

        // 正极卷按库存备货：排除这个节点，只拆一个工单
        JsonNode again = body(release(id, withdrawn.get("version").asInt(), "{}", "[\"0.0\"]"), 200);
        assertThat(again.get("workOrders").size()).isEqualTo(1);
        assertThat(again.get("batches").get(0).get("workOrders").size()).isEqualTo(1);
    }

    @Test
    void 手动分批_合计不能超过订单_裂变_完工规则() throws Exception {
        JsonNode order = body(createOrder(null, "1000", "MANUAL"), 201);
        String id = order.get("id").asString();
        JsonNode detail = body(release(id, order.get("version").asInt(), "{}", "[]"), 200);
        assertThat(detail.get("batches").isEmpty()).isTrue();

        JsonNode b1 = body(createBatch(id, "600"), 201);
        assertThat(b1.get("status").asString()).isEqualTo("DRAFT");
        assertThat(error(createBatch(id, "500"))).isEqualTo("planning.batch.overOrder");
        // 草稿可以改数量；下达后不能
        b1 = body(call(put(BATCHES + "/" + b1.get("id").asString()).contentType(MediaType.APPLICATION_JSON).content("""
                {"quantity":400,"version":%d}""".formatted(b1.get("version").asInt()))), 200);
        assertThat(b1.get("workOrders").get(1).get("quantity").decimalValue()).isEqualByComparingTo("20");
        b1 = act(b1, "release", 200);
        assertThat(b1.get("status").asString()).isEqualTo("RELEASED");

        // 裂变：从卷绕开始换隔膜，100 pcs；只在电芯工单有计划，正极卷工单不动
        JsonNode options = body(call(get(BATCHES + "/" + b1.get("id").asString() + "/split-options")), 200);
        assertThat(options.valueStream().map(o -> o.get("operationId").asLong()).toList())
                .contains(coating, winding, filling);
        JsonNode child = body(call(post(BATCHES + "/split").contentType(MediaType.APPLICATION_JSON).content("""
                {"parentId":"%s","startOperationId":"%d","quantity":100,"reason":"MATERIAL_TRIAL",
                 "deviation":"隔膜换成 B 厂","materialChanges":[{"fromMaterialId":"%s","toMaterialId":"%s"}]}"""
                .formatted(b1.get("id").asString(), winding, separator, foil))), 201);
        assertThat(child.get("code").asString()).isEqualTo(b1.get("code").asString() + "-1");
        assertThat(child.get("parentCode").asString()).isEqualTo(b1.get("code").asString());
        assertThat(child.get("workOrders").size()).isEqualTo(1);
        assertThat(child.get("materialChanges").size()).isEqualTo(1);
        JsonNode parentPlan = body(call(get(BATCHES + "/" + b1.get("id").asString())), 200);
        assertThat(parentPlan.get("children").size()).isEqualTo(1);
        // 父批次注液目标 400 − 100
        assertThat(stepTarget(parentPlan.get("stepPlans"), filling)).isEqualByComparingTo("300");
        assertThat(stepTarget(parentPlan.get("stepPlans"), coating)).isEqualByComparingTo("20");
        assertThat(error(call(post(BATCHES + "/split").contentType(MediaType.APPLICATION_JSON).content("""
                {"parentId":"%s","startOperationId":"%d","quantity":350,"reason":"OTHER"}"""
                .formatted(b1.get("id").asString(), filling))))).isEqualTo("planning.batch.overParent");

        // 暂停、继续
        b1 = act(b1, "pause", 200);
        assertThat(b1.get("status").asString()).isEqualTo("PAUSED");
        b1 = act(b1, "resume", 200);
        assertThat(b1.get("status").asString()).isEqualTo("RELEASED");

        // 订单完工：批次都要完工
        b1 = act(b1, "complete", 200);
        assertThat(error(complete(id, null))).isEqualTo("planning.order.batchNotCompleted");
        assertThat(error(act(child, "complete", 409))).isEqualTo("planning.batch.cannotComplete");
        child = act(child, "release", 200);
        act(child, "complete", 200);
        // 完成数（还没有生产执行，为 0）不够：必须填短交原因
        assertThat(error(complete(id, null))).isEqualTo("planning.order.shortReasonRequired");
        JsonNode completed = body(complete(id, "客户砍单"), 200);
        assertThat(completed.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(completed.get("shortReason").asString()).isEqualTo("客户砍单");
        assertThat(error(createBatch(id, "10"))).isEqualTo("planning.batch.ownerNotOpen");
        JsonNode wo = body(call(get(WORK_ORDERS + "?orderId=" + id)), 200).get("items").get(0);
        assertThat(wo.get("status").asString()).isEqualTo("COMPLETED");
    }

    @Test
    void 不属于订单的工单_新建下达撤回完工() throws Exception {
        JsonNode wo = body(call(post(WORK_ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","materialId":"%s","quantity":500}"""
                .formatted(code("ERP"), cell))), 201);
        assertThat(wo.get("orderId").isNull()).isTrue();
        String id = wo.get("id").asString();
        JsonNode released = body(call(post(WORK_ORDERS + "/" + id + "/release").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(wo.get("version").asInt()))), 200);
        assertThat(released.get("workOrder").get("status").asString()).isEqualTo("RELEASED");
        // 半成品不再拆（ERP 会另外下发）：正极卷这一行没有下层工单
        assertThat(released.get("bom").get(0).get("childWorkOrderId").isNull()).isTrue();
        JsonNode batch = released.get("batches").get(0);
        assertThat(batch.get("orderId").isNull()).isTrue();
        assertThat(batch.get("quantity").decimalValue()).isEqualByComparingTo("500");

        JsonNode withdrawn = body(call(post(WORK_ORDERS + "/" + id + "/withdraw").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(released.get("workOrder").get("version").asInt()))), 200);
        assertThat(withdrawn.get("status").asString()).isEqualTo("DRAFT");
        assertThat(body(call(get(WORK_ORDERS + "/" + id)), 200).get("batches").isEmpty()).isTrue();

        released = body(call(post(WORK_ORDERS + "/" + id + "/release").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(withdrawn.get("version").asInt()))), 200);
        act(released.get("batches").get(0), "complete", 200);
        JsonNode done = body(call(post(WORK_ORDERS + "/" + id + "/complete").contentType(MediaType.APPLICATION_JSON)
                .content("{\"shortReason\":\"试产结束\",\"version\":%d}"
                        .formatted(released.get("workOrder").get("version").asInt()))), 200);
        assertThat(done.get("status").asString()).isEqualTo("COMPLETED");
    }

    @Test
    void 生产计划_汇总订单数量_有订单不能删() throws Exception {
        String planCode = code("PL");
        JsonNode plan = body(call(post(PLANS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"11 月计划","startDate":"2026-11-01","endDate":"2026-11-30",
                 "items":[{"productId":"%s","quantity":1000000}]}""".formatted(planCode, cell))), 201);
        String planId = plan.get("id").asString();
        assertThat(error(call(post(PLANS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"重复","startDate":"2026-11-01","endDate":"2026-11-30",
                 "items":[{"productId":"%s","quantity":1},{"productId":"%s","quantity":2}]}"""
                .formatted(code("PL"), cell, cell))))).isEqualTo("planning.plan.productDuplicated");

        JsonNode order = body(createOrder(planId, "100000", "SINGLE"), 201);
        // 草稿订单不算"已下订单"
        assertThat(body(call(get(PLANS + "/" + planId)), 200).get("items").get(0).get("orderedQuantity").decimalValue())
                .isEqualByComparingTo("0");
        body(release(order.get("id").asString(), order.get("version").asInt(), "{}", "[]"), 200);
        JsonNode item = body(call(get(PLANS + "/" + planId)), 200).get("items").get(0);
        assertThat(item.get("orderedQuantity").decimalValue()).isEqualByComparingTo("100000");
        assertThat(item.get("gap").decimalValue()).isEqualByComparingTo("900000");
        assertThat(error(call(delete(PLANS + "/" + planId)))).isEqualTo("planning.plan.hasOrders");
    }

    @Test
    void 订单号重复_只有查看权限不能新建_没有工艺流程不能下达() throws Exception {
        String orderCode = code("PO");
        body(createOrder(null, "10", "SINGLE", orderCode), 201);
        assertThat(error(createOrder(null, "10", "SINGLE", orderCode))).isEqualTo("planning.order.codeDuplicated");

        MockHttpServletResponse forbidden = mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"%s\",\"quantity\":1}".formatted(cell))
                        .with(user("viewer").authorities(() -> "planning.order.read")).with(xsrf()))
                .andReturn().getResponse();
        assertThat(forbidden.getStatus()).isEqualTo(403);

        String bare = material("没有流程的产品", "pcs", "FG");
        JsonNode order = body(call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":5}""".formatted(bare))), 201);
        JsonNode preview = body(call(get(ORDERS + "/" + order.get("id").asString() + "/release-preview")), 200);
        assertThat(preview.get("nodes").get(0).get("problems").isEmpty()).isFalse();
        assertThat(error(release(order.get("id").asString(), order.get("version").asInt(), "{}", "[]")))
                .isEqualTo("planning.release.blocked");
    }

    // ---------- 准备数据 ----------

    @Test
    void 工单工艺快照_下达复制v1_升版立即生效_和主数据互不影响() throws Exception {
        // 涂布的产品特性"面密度"，正极卷的工艺标准 A：15.7～16.4
        long param = jdbc.sql("""
                        insert into masterdata.operation_param (operation_id, param_type, code, names, data_type, unit,
                            collect_mode, source, created_by, created_at, updated_by, updated_at)
                        values (:op, 'PRODUCT', 'PC009', '{"zh-CN":"面密度"}', 'NUMBER', 'mg/cm2', 'PER_UNIT',
                            'EQUIPMENT', 'test', now(), 'test', now()) returning id""")
                .param("op", coating).query(Long.class).single();
        long standard = jdbc.sql("""
                        insert into masterdata.process_standard (material_id, revision, effective_date, status,
                            created_by, created_at, updated_by, updated_at)
                        values (:m, 'A', current_date - 1, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("m", Long.parseLong(roll)).query(Long.class).single();
        jdbc.sql("""
                        insert into masterdata.process_standard_item (standard_id, param_id, lower_limit, upper_limit)
                        values (:s, :p, 15.7, 16.4)""")
                .param("s", standard).param("p", param).update();

        JsonNode wo = body(call(post(WORK_ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","materialId":"%s","quantity":100}"""
                .formatted(code("ERP"), roll))), 201);
        String id = wo.get("id").asString();
        body(call(post(WORK_ORDERS + "/" + id + "/release").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(wo.get("version").asInt()))), 200);
        String specs = WORK_ORDERS + "/" + id + "/spec-revisions";

        // 下达时复制成 v1
        JsonNode revs = body(call(get(specs)), 200);
        assertThat(revs).hasSize(1);
        assertThat(revs.get(0).get("revision").asInt()).isEqualTo(1);
        assertThat(revs.get(0).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(revs.get(0).get("standardRevision").asString()).isEqualTo("A");
        JsonNode item = body(call(get(specs + "/1")), 200).get(0).get("limits").get(0);
        assertThat(item.get("paramCode").asString()).isEqualTo("PC009");
        assertThat(item.get("lower").decimalValue()).isEqualByComparingTo("15.7");

        // 升版：原因必填、要有改动、下限不能大于上限
        String change = "{\"itemId\":\"%s\",\"lower\":15.8,\"target\":null,\"upper\":16.3,\"targetText\":null}"
                .formatted(item.get("id").asString());
        assertThat(error(call(post(specs).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"\",\"changes\":[" + change + "]}"))))
                .isEqualTo("planning.workOrderSpec.reasonRequired");
        assertThat(error(call(post(specs).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"收紧\",\"changes\":[]}"))))
                .isEqualTo("planning.workOrderSpec.noChange");
        assertThat(error(call(post(specs).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"收紧\",\"changes\":[" + change.replace("15.8", "17") + "]}"))))
                .isEqualTo("planning.workOrderSpec.badRange");

        JsonNode v2 = body(call(post(specs).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"客户要求收紧面密度\",\"changes\":[" + change + "]}")), 200);
        assertThat(v2.get("revision").asInt()).isEqualTo(2);
        revs = body(call(get(specs)), 200);
        assertThat(revs.get(0).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(revs.get(1).get("status").asString()).isEqualTo("SUPERSEDED");
        assertThat(body(call(get(specs + "/2")), 200).get(0).get("limits").get(0).get("lower").decimalValue())
                .isEqualByComparingTo("15.8");
        // 旧版本原样保留
        assertThat(body(call(get(specs + "/1")), 200).get(0).get("limits").get(0).get("lower").decimalValue())
                .isEqualByComparingTo("15.7");

        // 主数据改了不影响工单的快照（分支和主线互不影响）
        jdbc.sql("update masterdata.process_standard_item set lower_limit = 10 where standard_id = :s")
                .param("s", standard).update();
        assertThat(body(call(get(specs + "/2")), 200).get(0).get("limits").get(0).get("lower").decimalValue())
                .isEqualByComparingTo("15.8");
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

    private long bom(String material, String baseQuantity, String baseUnit) {
        return jdbc.sql("""
                        insert into masterdata.bom (material_id, usage, revision, base_quantity, base_unit, effective_date,
                            status, created_by, created_at, updated_by, updated_at)
                        values (:m, 'STANDARD', 'A', :q, :u, :d, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("m", Long.parseLong(material)).param("q", new BigDecimal(baseQuantity)).param("u", baseUnit)
                .param("d", LocalDate.now().minusDays(1)).query(Long.class).single();
    }

    private void bomItem(long bom, int line, long operation, String material, String quantity, String unit,
                         String fixedLoss) {
        jdbc.sql("""
                        insert into masterdata.bom_item (bom_id, line_no, operation_id, material_id, quantity, unit, fixed_loss)
                        values (:b, :l, :o, :m, :q, :u, :f)""")
                .param("b", bom).param("l", line).param("o", operation).param("m", Long.parseLong(material))
                .param("q", new BigDecimal(quantity)).param("u", unit)
                .param("f", fixedLoss == null ? null : new BigDecimal(fixedLoss)).update();
    }

    private void route(String product, long[] operations, String[] yields, String wipUnit) {
        long route = jdbc.sql("""
                        insert into masterdata.route (product_id, revision, names, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:p, 'A', '{"zh-CN":"流程"}', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("p", Long.parseLong(product)).query(Long.class).single();
        long branch = jdbc.sql("""
                        insert into masterdata.route_branch (route_id, kind, sort_order) values (:r, 'SEGMENT', 0)
                        returning id""")
                .param("r", route).query(Long.class).single();
        for (int i = 0; i < operations.length; i++) {
            jdbc.sql("""
                            insert into masterdata.route_step (route_id, branch_id, operation_id, seq, yield_percent, wip_unit)
                            values (:r, :b, :o, :s, :y, :w)""")
                    .param("r", route).param("b", branch).param("o", operations[i]).param("s", i + 1)
                    .param("y", new BigDecimal(yields[i])).param("w", wipUnit).update();
        }
    }

    // ---------- 调接口 ----------

    private MockHttpServletResponse createOrder(String plan, String quantity, String mode) throws Exception {
        return createOrder(plan, quantity, mode, null);
    }

    private MockHttpServletResponse createOrder(String plan, String quantity, String mode, String orderCode)
            throws Exception {
        batchMode(mode);
        return call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":%s,"planId":%s,"productId":"%s","quantity":%s,"planEnd":"2026-12-31"}"""
                .formatted(orderCode == null ? "null" : "\"" + orderCode + "\"",
                        plan == null ? "null" : "\"" + plan + "\"", cell, quantity)));
    }

    /** 分批方式是全局配置（下达时读取）；默认整单一批，所以 SINGLE 就是删掉配置值 */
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

    @org.junit.jupiter.api.AfterEach
    void resetBatchMode() {
        batchMode("SINGLE");
    }

    private MockHttpServletResponse release(String id, int version, String routes, String excluded) throws Exception {
        return call(post(ORDERS + "/" + id + "/release").contentType(MediaType.APPLICATION_JSON).content("""
                {"routes":%s,"excluded":%s,"version":%d}""".formatted(routes, excluded, version)));
    }

    private MockHttpServletResponse complete(String id, String reason) throws Exception {
        int version = body(call(get(ORDERS + "/" + id)), 200).get("order").get("version").asInt();
        return call(post(ORDERS + "/" + id + "/complete").contentType(MediaType.APPLICATION_JSON).content("""
                {"shortReason":%s,"version":%d}""".formatted(reason == null ? "null" : "\"" + reason + "\"", version)));
    }

    private MockHttpServletResponse createBatch(String order, String quantity) throws Exception {
        return call(post(BATCHES).contentType(MediaType.APPLICATION_JSON).content("""
                {"orderId":"%s","quantity":%s}""".formatted(order, quantity)));
    }

    /** 批次的状态动作；返回最新的批次（期望出错时返回错误体） */
    private JsonNode act(JsonNode batch, String action, int expected) throws Exception {
        int version = body(call(get(BATCHES + "/" + batch.get("id").asString())), 200).get("batch").get("version").asInt();
        return body(call(post(BATCHES + "/" + batch.get("id").asString() + "/" + action)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(version))), expected);
    }

    private static BigDecimal stepTarget(JsonNode plans, long operation) {
        for (JsonNode p : plans) {
            if (p.get("operationId").asLong() == operation) {
                return p.get("targetQuantity").decimalValue();
            }
        }
        throw new AssertionError("没有找到工序 " + operation);
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private String error(JsonNode body) {
        return body.get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(PLANNER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
