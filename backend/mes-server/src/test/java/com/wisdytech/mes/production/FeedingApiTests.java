package com.wisdytech.mes.production;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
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
import java.util.List;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 物料与线边第 2 批的接口测试（2026-11-26）：上料（线边库 → 上料点，一套账）、换料（必须填旧批次剩余量）、
 * 下料（剩余退回线边、差额记消耗）、投料校验（拦截时拒绝并留下记录、提醒时上料并返回提醒）、
 * 防重复提交（同一个请求号只入账一次）、上料点库存调整（平账 / 正常调整）、库存不能为负。
 */
@IntegrationTest
class FeedingApiTests {

    private static final String FEEDING = "/api/production/feeding";
    private static final String WAREHOUSES = "/api/production/line-warehouses";
    private static final String STOCK = "/api/production/line-stock";
    private static final String ORDERS = "/api/planning/orders";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final String ACTIVATIONS = "/api/production/activations";
    private static final RequestPostProcessor OPERATOR = user("operator").authorities(
            () -> "production.feeding.read", () -> "production.feeding.use", () -> "production.feeding.adjust",
            () -> "production.feedCheck.read",
            () -> "production.lineWarehouse.read", () -> "production.lineWarehouse.create",
            () -> "production.lineStock.read", () -> "production.lineStock.import",
            () -> "production.activation.read", () -> "production.activation.activate",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.release",
            () -> "planning.batch.read",
            () -> "masterdata.material.read", () -> "masterdata.material.create");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String glueCode;
    String nmpCode;
    String otherCode;
    long warehouse;
    long mixer;
    long idleMixer;
    String point;
    String idlePoint;
    String lotA;
    String lotB;
    String lotOther;
    String lotExpired;

    /**
     * 电芯：制胶工序用胶和 NMP。制胶工位上两台搅拌机，一台激活了批次（公共上料点 point），一台没激活（idlePoint）。
     * 上料点允许胶和 NMP；线边库里有胶 A（100）、胶 B（50）、过期的胶、别的物料。
     */
    @BeforeEach
    void setUp() throws Exception {
        String cell = material("电芯", "pcs", "FG");
        String glue = material("胶", "kg", "RAW");
        String nmp = material("NMP", "kg", "RAW");
        String other = material("别的料", "kg", "RAW");
        glueCode = materialCode(glue);
        nmpCode = materialCode(nmp);
        otherCode = materialCode(other);
        long mixing = operation("制胶");
        long assembly = operation("装配");
        long site = plant("SITE", null, null, null);
        long workshop = plant("WORKSHOP", site, null, null);
        long line = plant("LINE", site, null, null);
        long station = plant("STATION", line, workshop, mixing);
        long model = jdbc.sql("""
                        insert into masterdata.equipment_model (code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '型号', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("EM")).query(Long.class).single();
        mixer = equipment(model, station);
        idleMixer = equipment(model, station);
        long bom = bom(cell);
        bomItem(bom, 1, mixing, glue, "2", "kg");
        bomItem(bom, 2, mixing, nmp, "3", "kg");
        route(cell, new long[] {mixing, assembly}, line);

        JsonNode order = body(call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":1000}""".formatted(cell))), 201);
        JsonNode released = body(call(post(ORDERS + "/" + order.get("id").asString() + "/release")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"routes":{},"excluded":[],"version":%d}""".formatted(order.get("version").asInt()))), 200);
        String batchId = released.get("batches").get(0).get("id").asString();
        body(call(post(ACTIVATIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"equipmentIds":["%d"],"batchId":"%s","remark":"测试"}""".formatted(mixer, batchId))), 200);

        point = feedingPoint(mixing, line, mixer, glue, nmp);
        idlePoint = feedingPoint(mixing, line, idleMixer, glue, nmp);

        String warehouseCode = code("LS");
        warehouse = body(call(post(WAREHOUSES).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"制胶线边库","lineIds":["%d"],"operationIds":["%d"],"activate":true}"""
                .formatted(warehouseCode, line, mixing))), 201).get("id").asLong();
        lotA = code("GA");
        lotB = code("GB");
        lotOther = code("OT");
        lotExpired = code("GX");
        JsonNode imported = body(call(post(STOCK + "/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[
                  {"warehouseCode":"%1$s","materialCode":"%2$s","lotNo":"%3$s","quantity":"100"},
                  {"warehouseCode":"%1$s","materialCode":"%2$s","lotNo":"%4$s","quantity":"50"},
                  {"warehouseCode":"%1$s","materialCode":"%5$s","lotNo":"%6$s","quantity":"10"},
                  {"warehouseCode":"%1$s","materialCode":"%2$s","lotNo":"%7$s","quantity":"10","expiryDate":"2020-01-31"}
                ]}""".formatted(warehouseCode, glueCode, lotA, lotB, otherCode, lotOther, lotExpired))), 200);
        assertThat(imported.get("created").asInt()).isEqualTo(4);
    }

    @AfterEach
    void resetConfig() {
        jdbc.sql("delete from platform.config_value where config_key like 'production.feeding.%'").update();
    }

    @Test
    void 上料_换料_下料_消耗_库存不能为负() throws Exception {
        JsonNode ctx = body(call(get(FEEDING + "/points/" + point.toLowerCase())), 200);
        assertThat(ctx.get("batch").isNull()).isFalse();
        assertThat(ctx.get("current").isNull()).isTrue();
        assertThat(ctx.get("warehouses").size()).isEqualTo(1);
        assertThat(ctx.get("allowed").size()).isEqualTo(2);

        // 超过结存：永远拦截，不会扣成负数
        assertThat(error(load(null, point, lotA, "1000", null))).isEqualTo("production.feeding.blocked");
        assertThat(lineQty(lotA)).isEqualByComparingTo("100");

        JsonNode loaded = body(load(null, point, lotA, "40", null), 200);
        assertThat(loaded.get("warnings").size()).isZero();
        JsonNode load = loaded.get("load");
        assertThat(qty(load.get("currentQty"))).isEqualByComparingTo("40");
        assertThat(load.get("batchCode").isNull()).isFalse();
        assertThat(lineQty(lotA)).isEqualByComparingTo("60");
        assertThat(pointQty(lotA)).isEqualByComparingTo("40");

        // 换料：必须填旧批次的剩余量
        assertThat(error(load(null, point, lotB, "30", null))).isEqualTo("production.feeding.remainingRequired");
        JsonNode changed = body(load(null, point, lotB, "30", "10"), 200);
        JsonNode replaced = changed.get("replaced");
        assertThat(replaced.get("status").asString()).isEqualTo("UNLOADED");
        assertThat(qty(replaced.get("remainingQty"))).isEqualByComparingTo("10");
        assertThat(qty(replaced.get("consumedQty"))).isEqualByComparingTo("30");
        assertThat(lineQty(lotA)).isEqualByComparingTo("70");
        assertThat(pointQty(lotA)).isEqualByComparingTo("0");

        // 下料：剩余 5 退回线边，25 记为消耗
        String loadB = changed.get("load").get("id").asString();
        assertThat(error(call(post(FEEDING + "/unload").contentType(MediaType.APPLICATION_JSON).content("""
                {"loadId":"%s","remaining":31}""".formatted(loadB))))).isEqualTo("production.feeding.remainingOverCurrent");
        JsonNode unloaded = body(call(post(FEEDING + "/unload").contentType(MediaType.APPLICATION_JSON).content("""
                {"loadId":"%s","remaining":5}""".formatted(loadB))), 200);
        assertThat(qty(unloaded.get("consumedQty"))).isEqualByComparingTo("25");
        assertThat(lineQty(lotB)).isEqualByComparingTo("25");
        assertThat(movementTypes(lotB)).contains("LOAD_TO_POINT", "UNLOAD_FROM_POINT", "CONSUME_UNLOAD");

        // 投料记录：两次上料都在，上料点库存（LOADED）里没有了
        JsonNode history = body(call(get(FEEDING + "/loads?keyword=" + point)), 200);
        assertThat(history.get("total").asInt()).isEqualTo(2);
        JsonNode current = body(call(get(FEEDING + "/loads?status=LOADED&keyword=" + point)), 200);
        assertThat(current.get("total").asInt()).isZero();
    }

    @Test
    void 校验不通过_拦截并留下记录_关闭批次的设备也拦截() throws Exception {
        assertThat(error(load(null, point, lotOther, "1", null))).isEqualTo("production.feeding.blocked");
        assertThat(error(load(null, point, lotExpired, "1", null))).isEqualTo("production.feeding.blocked");
        assertThat(error(load(null, idlePoint, lotA, "1", null))).isEqualTo("production.feeding.blocked");
        assertThat(error(load(null, point, "NO-SUCH-LOT", "1", null))).isEqualTo("production.feeding.lotNotFound");
        assertThat(lineQty(lotOther)).isEqualByComparingTo("10");

        // 被拦下的事务回滚了，记录还在
        assertThat(recordCodes(point, "BLOCK")).contains("POINT_MATERIAL", "BOM_MATERIAL", "NOT_EXPIRED",
                "LOT_IN_LINE_STOCK");
        assertThat(recordCodes(idlePoint, "BLOCK")).containsExactly("ACTIVE_BATCH");
        JsonNode records = body(call(get(FEEDING + "/check-records?checkCode=POINT_MATERIAL&keyword=" + point)), 200);
        assertThat(records.get("total").asInt()).isEqualTo(1);
        assertThat(records.get("items").get(0).get("materialCode").asString()).isEqualTo(otherCode);

        JsonNode settings = body(call(get(FEEDING + "/check-settings")), 200);
        // 2026-11-26 加了"没被质量冻结"：固定拦截，不能在配置里改
        assertThat(settings.size()).isEqualTo(8);
        assertThat(settings.toString()).contains("\"code\":\"NOT_BLOCKED\",\"mode\":\"BLOCK\",\"fixed\":true");
    }

    @Test
    void 设成提醒时可以上料_返回提醒并记录() throws Exception {
        config("production.feeding.pointMaterial", "WARN");
        config("production.feeding.bomMaterial", "WARN");
        JsonNode loaded = body(load(null, point, lotOther, "4", null), 200);
        assertThat(loaded.get("warnings").valueStream().map(w -> w.get("code").asString()).toList())
                .containsExactlyInAnyOrder("POINT_MATERIAL", "BOM_MATERIAL");
        assertThat(recordCodes(point, "WARN")).containsExactlyInAnyOrder("POINT_MATERIAL", "BOM_MATERIAL");
        assertThat(lineQty(lotOther)).isEqualByComparingTo("6");

        // 关闭以后不再记录
        config("production.feeding.activeBatch", "OFF");
        body(load(null, idlePoint, lotA, "1", null), 200);
        assertThat(recordCodes(idlePoint, "BLOCK")).isEmpty();
        assertThat(recordCodes(idlePoint, "WARN")).isEmpty();
    }

    @Test
    void 同一个请求号只入账一次() throws Exception {
        String key = UUID.randomUUID().toString();
        JsonNode first = body(load(key, point, lotA, "10", null), 200);
        JsonNode again = body(load(key, point, lotA, "10", null), 200);
        assertThat(again.get("load").get("id").asString()).isEqualTo(first.get("load").get("id").asString());
        assertThat(lineQty(lotA)).isEqualByComparingTo("90");

        String unloadKey = UUID.randomUUID().toString();
        String body = "{\"loadId\":\"%s\",\"remaining\":4}".formatted(first.get("load").get("id").asString());
        body(call(post(FEEDING + "/unload").header("Idempotency-Key", unloadKey)
                .contentType(MediaType.APPLICATION_JSON).content(body)), 200);
        body(call(post(FEEDING + "/unload").header("Idempotency-Key", unloadKey)
                .contentType(MediaType.APPLICATION_JSON).content(body)), 200);
        assertThat(lineQty(lotA)).isEqualByComparingTo("94");
        // 同一个请求号不能用在别的操作上
        assertThat(error(load(unloadKey, point, lotA, "1", null))).isEqualTo("production.idempotency.reused");
    }

    @Test
    void 上料点库存调整_平账只改上料点_正常调整同时改线边() throws Exception {
        JsonNode load = body(load(null, point, lotA, "40", null), 200).get("load");
        String id = load.get("id").asString();
        assertThat(error(adjust(id, load.get("version").asInt(), "35", "WRITE_OFF", "NO_SUCH")))
                .isEqualTo("production.request.reasonInvalid");
        JsonNode a = body(adjust(id, load.get("version").asInt(), "35", "WRITE_OFF", "SPILL"), 200);
        assertThat(qty(a.get("currentQty"))).isEqualByComparingTo("35");
        assertThat(lineQty(lotA)).isEqualByComparingTo("60");
        assertThat(pointQty(lotA)).isEqualByComparingTo("35");

        JsonNode b = body(adjust(id, a.get("version").asInt(), "30", "TRANSFER", "COUNT_DIFF"), 200);
        assertThat(qty(b.get("currentQty"))).isEqualByComparingTo("30");
        assertThat(lineQty(lotA)).isEqualByComparingTo("65");
        assertThat(pointQty(lotA)).isEqualByComparingTo("30");
        // 正常调整加回去时线边库存不够就拒绝
        assertThat(error(adjust(id, b.get("version").asInt(), "200", "TRANSFER", "COUNT_DIFF")))
                .isEqualTo("inventory.insufficient");

        JsonNode adjustments = body(call(get(FEEDING + "/loads/" + id + "/adjustments")), 200);
        assertThat(adjustments.size()).isEqualTo(2);
        assertThat(adjustments.get(0).get("reasonLabel").asString()).isEqualTo("盘点差异");
    }

    // ---------- 调接口 ----------

    private MockHttpServletResponse load(String key, String pointCode, String lotNo, String quantity,
                                         String previousRemaining) throws Exception {
        var request = post(FEEDING + "/load").contentType(MediaType.APPLICATION_JSON).content("""
                {"pointCode":"%s","lotNo":"%s","quantity":%s,"previousRemaining":%s}"""
                .formatted(pointCode, lotNo, quantity, previousRemaining));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return call(request);
    }

    private MockHttpServletResponse adjust(String loadId, int version, String quantity, String mode, String reason)
            throws Exception {
        return call(post(FEEDING + "/loads/" + loadId + "/adjust").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"quantity":%s,"mode":"%s","reasonCode":"%s"}""".formatted(version, quantity, mode, reason)));
    }

    private void config(String key, String value) {
        jdbc.sql("delete from platform.config_value where config_key = :k").param("k", key).update();
        jdbc.sql("""
                        insert into platform.config_value (config_key, value, created_by, created_at, updated_by,
                            updated_at)
                        values (:k, jsonb_build_object('v', :v::text), 'test', now(), 'test', now())""")
                .param("k", key).param("v", value).update();
    }

    // ---------- 查数据 ----------

    private BigDecimal lineQty(String lotNo) {
        return jdbc.sql("""
                        select coalesce(sum(s.qty), 0) from inventory.stock s
                        join inventory.material_lot l on l.id = s.lot_id
                        where l.lot_no = :n and s.warehouse_id = :w""")
                .param("n", lotNo).param("w", warehouse).query(BigDecimal.class).single();
    }

    private BigDecimal pointQty(String lotNo) {
        return jdbc.sql("""
                        select coalesce(sum(s.qty), 0) from inventory.stock s
                        join inventory.material_lot l on l.id = s.lot_id
                        join inventory.warehouse w on w.id = s.warehouse_id
                        where l.lot_no = :n and w.kind = 'FEEDING_POINT'""")
                .param("n", lotNo).query(BigDecimal.class).single();
    }

    private List<String> movementTypes(String lotNo) {
        return jdbc.sql("""
                        select m.movement_type from inventory.stock_movement m
                        join inventory.material_lot l on l.id = m.lot_id where l.lot_no = :n""")
                .param("n", lotNo).query(String.class).list();
    }

    private List<String> recordCodes(String pointCode, String level) {
        return jdbc.sql("""
                        select distinct check_code from production.feed_check_record
                        where point_code = :p and level = :l""")
                .param("p", pointCode).param("l", level).query(String.class).list();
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

    private String materialCode(String id) throws Exception {
        return body(call(get(MATERIALS + "/" + id)), 200).get("code").asString();
    }

    private long operation(String name) {
        return jdbc.sql("""
                        insert into masterdata.operation (code, names, status, created_by, created_at, updated_by, updated_at)
                        values (:c, cast(:n as jsonb), 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("OP")).param("n", "{\"zh-CN\":\"" + name + "\"}").query(Long.class).single();
    }

    private long plant(String kind, Long parent, Long workshop, Long operation) {
        return jdbc.sql("""
                        insert into masterdata.plant_unit (kind, code, name, parent_id, workshop_id, line_type,
                            operation_id, status, created_by, created_at, updated_by, updated_at)
                        values (:k, :c, :n, :p, :w, :lt, :op, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("k", kind).param("c", code(kind.substring(0, 2))).param("n", kind).param("p", parent)
                .param("w", workshop).param("lt", "LINE".equals(kind) ? "PRODUCTION" : null).param("op", operation)
                .query(Long.class).single();
    }

    private long equipment(long model, long station) {
        long id = jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:c, '搅拌机', :m, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("EQ")).param("m", model).query(Long.class).single();
        jdbc.sql("insert into masterdata.equipment_station (equipment_id, station_id) values (:e, :s)")
                .param("e", id).param("s", station).update();
        return id;
    }

    private String feedingPoint(long operation, long line, long equipment, String... allowedMaterials) {
        String c = code("FP");
        long id = jdbc.sql("""
                        insert into masterdata.feeding_point (code, name, kind, operation_id, line_id, status,
                            created_by, created_at, updated_by, updated_at)
                        values (:c, '投料口', 'PUBLIC', :op, :line, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", c).param("op", operation).param("line", line).query(Long.class).single();
        jdbc.sql("insert into masterdata.feeding_point_equipment (point_id, equipment_id) values (:p, :e)")
                .param("p", id).param("e", equipment).update();
        int sort = 0;
        for (String m : allowedMaterials) {
            jdbc.sql("""
                            insert into masterdata.feeding_point_material (point_id, material_id, sort_order)
                            values (:p, :m, :s)""")
                    .param("p", id).param("m", Long.parseLong(m)).param("s", sort++).update();
        }
        return c;
    }

    private long bom(String material) {
        return jdbc.sql("""
                        insert into masterdata.bom (material_id, usage, revision, base_quantity, base_unit, effective_date,
                            status, created_by, created_at, updated_by, updated_at)
                        values (:m, 'STANDARD', 'A', 1000, 'pcs', :d, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("m", Long.parseLong(material)).param("d", LocalDate.now().minusDays(1)).query(Long.class).single();
    }

    private void bomItem(long bom, int line, long operation, String material, String quantity, String unit) {
        jdbc.sql("""
                        insert into masterdata.bom_item (bom_id, line_no, operation_id, material_id, quantity, unit)
                        values (:b, :l, :o, :m, :q, :u)""")
                .param("b", bom).param("l", line).param("o", operation).param("m", Long.parseLong(material))
                .param("q", new BigDecimal(quantity)).param("u", unit).update();
    }

    private void route(String product, long[] operations, Long line) {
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
