package com.wisdytech.mes.masterdata;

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
 * BOM 的接口测试（2026-11-21 决策）：多层（电芯 → 正极卷 → 正极材料）、标准用量和固定损耗、替代料、
 * 当前使用的版本、成环和单位等规则、启用前必填、启用后可以直接改并记变更记录、工序下拉按工艺流程分组。
 */
@IntegrationTest
class BomApiTests {

    private static final String URL = "/api/masterdata/boms";
    private static final String OPS = "/api/masterdata/operations";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final String ROUTES = "/api/masterdata/routes";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.bom.read", () -> "masterdata.bom.create", () -> "masterdata.bom.edit",
            () -> "masterdata.bom.delete",
            () -> "masterdata.route.read", () -> "masterdata.route.create",
            () -> "masterdata.operation.read", () -> "masterdata.operation.create",
            () -> "masterdata.material.read", () -> "masterdata.material.create", () -> "masterdata.material.edit",
            () -> "masterdata.material.delete");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String coating;
    String winding;
    String filling;
    String cell;
    String cathodeRoll;
    String ncm;
    String ncmB;
    String foil;
    String electrolyte;

    @BeforeEach
    void setUp() throws Exception {
        coating = operation("正极涂布");
        winding = operation("卷绕");
        filling = operation("注液");
        cell = product("电芯", "pcs");
        cathodeRoll = product("正极卷", "m");
        ncm = material("正极材料 A", "kg", "");
        ncmB = material("正极材料 B", "kg", "");
        foil = material("铝箔", "m", ",\"conversions\":[{\"unit\":\"roll\",\"factor\":1200}]");
        electrolyte = material("电解液", "kg", "");
    }

    @Test
    void 多层BOM_标准用量_当前版本_多层展开() throws Exception {
        // 正极卷：每 100 m 用 20 kg 正极材料（替代料 B，用量不同）、1 卷铝箔
        JsonNode roll = body(create(cathodeRoll, "STANDARD", "A01", """
                ,"baseQuantity":100,"baseUnit":"m\"""", """
                {"operationId":"%s","materialId":"%s","quantity":20,"unit":"kg","processLoss":2,
                 "alternates":[{"materialId":"%s","quantity":21,"unit":"kg"}]},
                {"operationId":"%s","materialId":"%s","quantity":0.1,"unit":"roll","fixedLoss":15}"""
                .formatted(coating, ncm, ncmB, coating, foil), true), 201);
        assertThat(roll.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(roll.get("current").asBoolean()).isTrue();
        JsonNode ncmLine = roll.get("items").get(0);
        assertThat(ncmLine.get("lineNo").asInt()).isEqualTo(10);
        // 20 ÷ (1 − 2%) = 20.408163
        assertThat(ncmLine.get("standardQuantity").decimalValue()).isEqualByComparingTo("20.408163");
        JsonNode alt = ncmLine.get("alternates").get(0);
        assertThat(alt.get("priority").asInt()).isEqualTo(1);
        assertThat(alt.get("standardQuantity").decimalValue()).isEqualByComparingTo("21");
        assertThat(roll.get("items").get(1).get("fixedLoss").decimalValue()).isEqualByComparingTo("15");

        // 电芯：每个用 0.5 m 正极卷（工艺损耗 12%、生产损耗 3%）、电解液
        JsonNode cellBom = body(create(cell, "STANDARD", "A01", "", """
                {"operationId":"%s","materialId":"%s","quantity":0.5,"unit":"m","processLoss":12,"operationalLoss":3},
                {"operationId":"%s","materialId":"%s","quantity":0.045,"unit":"g"}"""
                .formatted(winding, cathodeRoll, filling, electrolyte), true), 201);
        // 0.5 ÷ 0.88 ÷ 0.97 = 0.585754
        assertThat(cellBom.get("items").get(0).get("standardQuantity").decimalValue())
                .isEqualByComparingTo("0.585754");

        // 多层展开：正极卷 0.585754 m → 正极材料 20.408163 × 0.585754 ÷ 100 = 0.119542 kg，铝箔 0.000586 卷
        JsonNode tree = body(call(get(URL + "/" + cellBom.get("id").asString() + "/tree")), 200);
        JsonNode rollNode = tree.get(0);
        assertThat(rollNode.get("bomRevision").asString()).isEqualTo("A01");
        assertThat(rollNode.get("children").get(0).get("quantity").decimalValue()).isEqualByComparingTo("0.119542");
        assertThat(rollNode.get("children").get(1).get("unit").asString()).isEqualTo("roll");
        assertThat(rollNode.get("children").get(1).get("quantity").decimalValue()).isEqualByComparingTo("0.000586");
        assertThat(tree.get(1).get("noBom").asBoolean()).isFalse();
        assertThat(tree.get(1).get("children").isEmpty()).isTrue();

        // 新版本生效日期在明天：还不是当前版本；生效日期在今天的新版本才是
        String id = cellBom.get("id").asString();
        JsonNode future = body(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"A02\"}")), 201);
        assertThat(future.get("status").asString()).isEqualTo("DRAFT");
        assertThat(future.get("items").size()).isEqualTo(2);
        JsonNode updated = body(update(future, ",\"effectiveDate\":\"%s\"".formatted(LocalDate.now().plusDays(1)),
                items(future)), 200);
        activate(updated.get("id").asString());
        JsonNode list = body(call(get(URL)), 200);
        assertThat(find(list, updated.get("id").asString()).get("current").asBoolean()).isFalse();
        assertThat(find(list, id).get("current").asBoolean()).isTrue();
        assertThat(find(list, id).get("itemCount").asInt()).isEqualTo(2);

        // 复制给别的产品：新产品 B 照着电芯 A 的 BOM 改；按新产品重新检查（复制给正极卷 = 正极卷包含自己，不行）
        String cellB = product("电芯 B", "pcs");
        JsonNode copied = body(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"materialId\":\"%s\",\"revision\":\"A01\"}".formatted(cellB))), 201);
        assertThat(copied.get("materialId").asString()).isEqualTo(cellB);
        assertThat(copied.get("baseUnit").asString()).isEqualTo("pcs");
        assertThat(copied.get("items").size()).isEqualTo(2);
        JsonNode log = body(call(get(URL + "/" + copied.get("id").asString() + "/changes")), 200);
        assertThat(log.get(0).get("changes").get(0).get("after").asString()).endsWith("/A01");
        assertThat(error(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"materialId\":\"%s\",\"revision\":\"X1\"}".formatted(cathodeRoll)))))
                .isEqualTo("masterdata.bom.selfReference");
    }

    @Test
    void 规则_成环_自己包含自己_单位_重复() throws Exception {
        body(create(cell, "STANDARD", "A01", "", line(winding, cathodeRoll, "1", "m"), false), 201);
        // 正极卷的 BOM 里放电芯：电芯 → 正极卷 → 电芯
        assertThat(error(create(cathodeRoll, "STANDARD", "A01", "", line(coating, cell, "1", "pcs"), false)))
                .isEqualTo("masterdata.bom.cycle");
        // 替代料也算
        assertThat(error(create(cathodeRoll, "STANDARD", "A01", "", """
                {"operationId":"%s","materialId":"%s","quantity":1,"unit":"kg",
                 "alternates":[{"materialId":"%s","quantity":1,"unit":"pcs"}]}""".formatted(coating, ncm, cell),
                false))).isEqualTo("masterdata.bom.cycle");

        // 标准 BOM 不能包含自己，返工 BOM 可以（投入 NG 电芯本身 + 补的电解液）
        assertThat(error(create(cell, "STANDARD", "B01", "", line(winding, cell, "1", "pcs"), false)))
                .isEqualTo("masterdata.bom.selfReference");
        body(create(cell, "REWORK", "A01", "", line(filling, cell, "1", "pcs") + ","
                + line(filling, electrolyte, "2", "g"), true), 201);

        // 单位：kg 的物料不能用 m；铝箔可以用自己维护了换算的"卷"，也可以用同类别的 mm
        assertThat(error(create(cathodeRoll, "STANDARD", "A01", "", line(coating, ncm, "1", "m"), false)))
                .isEqualTo("masterdata.bom.unitNotConvertible");
        body(create(cathodeRoll, "STANDARD", "A01", "", line(coating, foil, "1", "roll") + ","
                + line(winding, foil, "5", "mm"), false), 201);

        // 同一工序 + 物料不能重复（同一物料分到两道工序可以）；替代料不能和主料相同
        assertThat(error(create(cathodeRoll, "STANDARD", "A02", "", line(coating, ncm, "1", "kg") + ","
                + line(coating, ncm, "2", "kg"), false))).isEqualTo("masterdata.bom.itemDuplicated");
        assertThat(error(create(cathodeRoll, "STANDARD", "A02", "", """
                {"operationId":"%s","materialId":"%s","quantity":1,"unit":"kg",
                 "alternates":[{"materialId":"%s","quantity":1,"unit":"kg"}]}""".formatted(coating, ncm, ncm),
                false))).isEqualTo("masterdata.bom.alternateDuplicated");

        // 父项要是产品；版本在同一产品 + 用途里唯一；损耗率要小于 100
        assertThat(error(create(ncm, "STANDARD", "A01", "", line(coating, foil, "1", "m"), false)))
                .isEqualTo("masterdata.bom.productNotFound");
        assertThat(error(create(cell, "STANDARD", "A01", "", line(winding, ncm, "1", "kg"), false)))
                .isEqualTo("masterdata.bom.revisionDuplicated");
        MockHttpServletResponse badLoss = create(cell, "STANDARD", "C01", "", """
                {"operationId":"%s","materialId":"%s","quantity":1,"unit":"kg","processLoss":100}"""
                .formatted(winding, ncm), false);
        assertThat(badLoss.getStatus()).isEqualTo(400);
    }

    @Test
    void 启用前必填_启用后可以直接改并记变更记录() throws Exception {
        // 草稿：没有工序、用量、单位，没有生效日期
        JsonNode draft = body(create(cell, "STANDARD", "D1", ",\"effectiveDate\":null", """
                {"materialId":"%s","alternates":[{"materialId":"%s"}]}""".formatted(ncm, ncmB), false), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly(
                "effectiveDate", "itemOperation", "itemQuantity", "itemUnit", "alternateQuantity", "alternateUnit");
        JsonNode listed = find(body(call(get(URL)), 200), draft.get("id").asString());
        assertThat(listed.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly(
                "effectiveDate", "itemOperation", "itemQuantity", "itemUnit", "alternateQuantity", "alternateUnit");
        assertThat(error(call(post(URL + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + draft.get("id").asString() + "\"]}"))))
                .isEqualTo("platform.data.incompleteBatch");

        // 启用的版本直接改：改用量、加一行、删一行，变更记录逐项列出
        JsonNode active = body(create(cell, "STANDARD", "A01", "", line(winding, ncm, "1", "kg") + ","
                + line(filling, electrolyte, "2", "g"), true), 201);
        JsonNode changed = body(update(active, "", line(winding, ncm, "1.5", "kg") + ","
                + line(winding, foil, "3", "m")), 200);
        assertThat(changed.get("status").asString()).isEqualTo("ACTIVE");
        // 改了以后还要完整：去掉工序不行
        assertThat(error(update(changed, "", "{\"materialId\":\"%s\",\"quantity\":1,\"unit\":\"kg\"}".formatted(ncm))))
                .isEqualTo("platform.data.incomplete");

        JsonNode changes = body(call(get(URL + "/" + active.get("id").asString() + "/changes")), 200);
        assertThat(changes.findValuesAsString("action")).containsExactly("UPDATE", "CREATE");
        JsonNode details = changes.get(0).get("changes");
        assertThat(details.findValuesAsString("field")).containsExactlyInAnyOrder("quantity", "ADDED", "REMOVED");
        JsonNode quantity = details.get(0);
        assertThat(quantity.get("before").asString()).isEqualTo("1");
        assertThat(quantity.get("after").asString()).isEqualTo("1.5");
        assertThat(changes.get(0).get("changedBy").asString()).isEqualTo("zhangsan");

        // 停用、删除：启用过的不能删除；草稿可以
        assertThat(call(post(URL + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + active.get("id").asString() + "\"]}")).getStatus()).isEqualTo(204);
        assertThat(call(delete(URL + "/" + active.get("id").asString())).getStatus()).isEqualTo(409);
        assertThat(call(delete(URL + "/" + draft.get("id").asString())).getStatus()).isEqualTo(204);
    }

    @Test
    void 工序下拉按产出这个产品的流程段分组_被BOM用到的草稿物料不能删除() throws Exception {
        // 流程：正极段（产出正极卷）→ 装配段（卷绕、注液，最后一段，产出电芯）
        String route = body(call(post(ROUTES).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","revision":"R1","names":{"zh-CN":"电芯"},"branches":[
                  {"kind":"SEGMENT","next":1,"outputMaterialId":"%s","steps":[{"operationId":"%s"}]},
                  {"kind":"SEGMENT","steps":[{"operationId":"%s"},{"operationId":"%s"}]}]}"""
                .formatted(cell, cathodeRoll, coating, winding, filling))), 201).get("id").asString();
        JsonNode forCell = body(call(get(URL + "/operation-groups?materialId=" + cell)), 200);
        assertThat(forCell.size()).isEqualTo(1);
        assertThat(forCell.get(0).get("routeId").asString()).isEqualTo(route);
        assertThat(forCell.get(0).get("operationIds").valueStream().map(JsonNode::asString).toList())
                .containsExactly(winding, filling);
        JsonNode forRoll = body(call(get(URL + "/operation-groups?materialId=" + cathodeRoll)), 200);
        assertThat(forRoll.get(0).get("operationIds").valueStream().map(JsonNode::asString).toList())
                .containsExactly(coating);
        assertThat(body(call(get(URL + "/operation-groups?materialId=" + ncm)), 200).isEmpty()).isTrue();

        // 编辑页的选项：物料带基本单位、BOM 默认单位、自己维护了换算的单位
        JsonNode options = body(call(get(URL + "/form-options")), 200);
        JsonNode foilOption = find(options.get("materials"), foil);
        assertThat(foilOption.get("extraUnits").valueStream().map(JsonNode::asString).toList()).containsExactly("roll");
        assertThat(options.get("units").findValuesAsString("category")).contains("MASS", "PACKAGE");

        String draftMaterial = body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"草稿料","groupId":"%s","unit":"kg"}""".formatted(code("M"), rawGroup()))), 201)
                .get("id").asString();
        body(create(cell, "STANDARD", "A01", "", line(winding, draftMaterial, "1", "kg"), false), 201);
        assertThat(error(call(delete(MATERIALS + "/" + draftMaterial)))).isEqualTo("masterdata.material.usedByBom");
    }

    // ---------- 工具 ----------

    private static String line(String operation, String material, String quantity, String unit) {
        return """
                {"operationId":"%s","materialId":"%s","quantity":%s,"unit":"%s"}"""
                .formatted(operation, material, quantity, unit);
    }

    /** 把查到的行原样转回入参（只保留入参有的字段） */
    private String items(JsonNode bom) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode item : bom.get("items")) {
            if (!sb.isEmpty()) {
                sb.append(',');
            }
            sb.append(line(item.get("operationId").asString(), item.get("materialId").asString(),
                    item.get("quantity").asString(), item.get("unit").asString()));
        }
        return sb.toString();
    }

    private MockHttpServletResponse create(String material, String usage, String revision, String extra,
                                           String items, boolean activate) throws Exception {
        String date = extra.contains("effectiveDate") ? "" : ",\"effectiveDate\":\"%s\"".formatted(LocalDate.now());
        String unit = extra.contains("baseUnit") ? "" : ",\"baseUnit\":\"" + (material.equals(cathodeRoll) ? "m" : "pcs") + "\"";
        return call(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"materialId":"%s","usage":"%s","revision":"%s"%s%s%s,"items":[%s],"activate":%s}"""
                .formatted(material, usage, revision, date, unit, extra, items, activate)));
    }

    private MockHttpServletResponse update(JsonNode bom, String extra, String items) throws Exception {
        String date = extra.contains("effectiveDate") ? ""
                : ",\"effectiveDate\":\"%s\"".formatted(bom.get("effectiveDate").asString());
        return call(put(URL + "/" + bom.get("id").asString()).contentType(MediaType.APPLICATION_JSON).content("""
                {"revision":"%s","baseQuantity":%s,"baseUnit":"%s"%s%s,"items":[%s],"version":%d}"""
                .formatted(bom.get("revision").asString(), bom.get("baseQuantity").asString(),
                        bom.get("baseUnit").asString(), date, extra, items, bom.get("version").asInt())));
    }

    private void activate(String id) throws Exception {
        MockHttpServletResponse response = call(post(URL + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + id + "\"]}"));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(204);
    }

    private String operation(String name) throws Exception {
        return body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"%s"},"polarity":"NONE","activate":true}"""
                .formatted(code("OP"), name))), 201).get("id").asString();
    }

    private String product(String name, String unit) throws Exception {
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"%s","activate":true}"""
                .formatted(code("P"), name, group("FG"), unit))), 201).get("id").asString();
    }

    private String material(String name, String unit, String extra) throws Exception {
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"%s"%s,"activate":true}"""
                .formatted(code("M"), name, rawGroup(), unit, extra))), 201).get("id").asString();
    }

    private String rawGroup() {
        return group("RAW");
    }

    private String group(String code) {
        return jdbc.sql("select id from masterdata.material_group where code = :code and parent_id is null and not deleted")
                .param("code", code).query(String.class).single();
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static JsonNode find(JsonNode all, String id) {
        for (JsonNode node : all) {
            if (node.get("id").asString().equals(id)) {
                return node;
            }
        }
        throw new AssertionError("没有找到 " + id);
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
