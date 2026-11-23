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
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 上料点的接口测试（2026-11-22 决策）：型号模板自动带出每台设备的上料点（编码 = 设备编码-模板编码，换型号、删模板后停用）；
 * 公共上料点关联的设备要做同一道工序、限定产线时要挂在这条产线上；允许的物料可以是物料或物料组。
 */
@IntegrationTest
class FeedingPointApiTests {

    private static final String URL = "/api/masterdata/feeding-points";
    private static final String MODELS = "/api/masterdata/equipment-models";
    private static final String EQUIPMENT = "/api/masterdata/equipment";
    private static final String OPS = "/api/masterdata/operations";
    private static final String PLANT = "/api/masterdata/plant-units";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.feedingPoint.read", () -> "masterdata.feedingPoint.create",
            () -> "masterdata.feedingPoint.edit", () -> "masterdata.feedingPoint.delete",
            () -> "masterdata.equipment.read", () -> "masterdata.equipment.create", () -> "masterdata.equipment.edit",
            () -> "masterdata.equipment.delete",
            () -> "masterdata.equipmentModel.read", () -> "masterdata.equipmentModel.create",
            () -> "masterdata.equipmentModel.edit",
            () -> "masterdata.operation.read", () -> "masterdata.operation.create",
            () -> "masterdata.plant.read", () -> "masterdata.plant.create", () -> "masterdata.plant.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String coat;
    String press;
    long line;
    long otherLine;
    long stationCoat;
    long stationCoat2;
    String coater;
    String material;
    String group;

    @BeforeEach
    void setUp() throws Exception {
        coat = operation("涂布");
        press = operation("辊压");
        long site = plant("SITE", null, null, ",\"address\":\"一号路\"");
        long area = plant("AREA", site, null, "");
        line = plant("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        otherLine = plant("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        long workshop = plant("WORKSHOP", site, null, "");
        stationCoat = plant("STATION", line, workshop, ",\"operationId\":\"%s\"".formatted(coat));
        stationCoat2 = plant("STATION", otherLine, workshop, ",\"operationId\":\"%s\"".formatted(coat));
        coater = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"涂布机","operationIds":["%s"],"activate":true}""".formatted(code("EM"), coat))), 201)
                .get("id").asString();
        material = jdbc.sql("select id::text from masterdata.material where not deleted limit 1").query(String.class)
                .optional().orElse(null);
        group = jdbc.sql("select id::text from masterdata.material_group where not deleted limit 1").query(String.class)
                .single();
    }

    @Test
    void 型号模板带出每台设备的上料点_改模板跟着变_删模板或换型号后停用() throws Exception {
        String a = equipment(coater, stationCoat);
        String b = equipment(coater, stationCoat2);
        String aCode = body(call(get(EQUIPMENT + "/" + a)), 200).get("code").asString();

        JsonNode templates = body(call(put(URL + "/templates/" + coater).contentType(MediaType.APPLICATION_JSON).content("""
                {"templates":[{"code":"UA","name":"放卷A","allowed":[{"materialGroupId":"%s"}]},
                              {"code":"UB","name":"放卷B","allowed":[{"materialGroupId":"%s"}]},
                              {"code":"SL","name":"浆料罐"}]}""".formatted(group, group))), 200);
        assertThat(templates.size()).isEqualTo(3);
        assertThat(templates.get(0).get("equipmentCount").asInt()).isEqualTo(2);
        // 型号只做一道工序，模板没填工序时用这道
        JsonNode points = body(call(get(URL)), 200);
        JsonNode ua = findBy(points, "code", aCode + "-UA");
        assertThat(ua.get("kind").asString()).isEqualTo("EQUIPMENT");
        assertThat(ua.get("name").asString()).isEqualTo("放卷A");
        assertThat(ua.get("operationId").asString()).isEqualTo(coat);
        assertThat(ua.get("allowed").get(0).get("materialGroupId").asString()).isEqualTo(group);
        assertThat(ua.get("equipment").get(0).get("id").asString()).isEqualTo(a);
        assertThat(countFor(points, a)).isEqualTo(3);
        assertThat(countFor(points, b)).isEqualTo(3);

        // 改名、删掉一个模板：带出的上料点跟着改名、停用（同一个上料点，id 不变）
        String uaId = ua.get("id").asString();
        JsonNode t = body(call(get(URL + "/templates/" + coater)), 200);
        body(call(put(URL + "/templates/" + coater).contentType(MediaType.APPLICATION_JSON).content("""
                {"templates":[{"id":"%s","code":"UA","name":"1号放卷"},{"id":"%s","code":"UB","name":"2号放卷"}]}"""
                .formatted(t.get(0).get("id").asString(), t.get(1).get("id").asString()))), 200);
        points = body(call(get(URL)), 200);
        JsonNode renamed = findBy(points, "code", aCode + "-UA");
        assertThat(renamed.get("id").asString()).isEqualTo(uaId);
        assertThat(renamed.get("name").asString()).isEqualTo("1号放卷");
        assertThat(findBy(points, "code", aCode + "-SL").get("status").asString()).isEqualTo("INACTIVE");
        // 模板编码重复、工序不是型号能做的：不行
        assertThat(error(call(put(URL + "/templates/" + coater).contentType(MediaType.APPLICATION_JSON).content("""
                {"templates":[{"code":"X","name":"x"},{"code":"x","name":"y"}]}""")))).isEqualTo(
                "masterdata.feedingPoint.templateCodeDuplicated");
        assertThat(error(call(put(URL + "/templates/" + coater).contentType(MediaType.APPLICATION_JSON).content("""
                {"templates":[{"code":"X","name":"x","operationId":"%s"}]}""".formatted(press)))))
                .isEqualTo("masterdata.feedingPoint.operationNotOfModel");

        // 设备删掉后，它的上料点都停用
        assertThat(call(delete(EQUIPMENT + "/" + a)).getStatus()).isEqualTo(204);
        points = body(call(get(URL)), 200);
        assertThat(findBy(points, "code", aCode + "-UA").get("status").asString()).isEqualTo("INACTIVE");
        // 设备上料点不能当公共上料点改
        assertThat(error(call(delete(URL + "/" + uaId)))).isEqualTo("masterdata.feedingPoint.notPublic");
    }

    @Test
    void 公共上料点_设备要做同一道工序_限定产线时要挂在这条产线上_编码不重复() throws Exception {
        String a = equipment(coater, stationCoat);
        String b = equipment(coater, stationCoat2);
        String pressModel = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"辊压机","operationIds":["%s"],"activate":true}""".formatted(code("EM"), press))), 201)
                .get("id").asString();
        String c = equipment(pressModel, null);

        String code = code("FP");
        String allowed = material == null ? "{\"materialGroupId\":\"%s\"}".formatted(group)
                : "{\"materialId\":\"%s\"},{\"materialGroupId\":\"%s\"}".formatted(material, group);
        JsonNode created = body(createPublic(code, null, "\"%s\",\"%s\"".formatted(a, b), allowed), 201);
        assertThat(created.get("kind").asString()).isEqualTo("PUBLIC");
        assertThat(created.get("equipment").size()).isEqualTo(2);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");

        assertThat(error(createPublic(code, null, "\"%s\"".formatted(a), ""))).isEqualTo("masterdata.feedingPoint.codeDuplicated");
        // 辊压机不做涂布
        assertThat(error(createPublic(code("FP"), null, "\"%s\",\"%s\"".formatted(a, c), "")))
                .isEqualTo("masterdata.feedingPoint.equipmentOperation");
        // 限定产线：b 挂在另一条线上
        assertThat(error(createPublic(code("FP"), line, "\"%s\",\"%s\"".formatted(a, b), "")))
                .isEqualTo("masterdata.feedingPoint.equipmentLine");
        body(createPublic(code("FP"), line, "\"%s\"".formatted(a), ""), 201);
        // 物料和物料组只能选一个
        assertThat(error(createPublic(code("FP"), null, "\"%s\"".formatted(a),
                "{\"materialGroupId\":\"%s\",\"materialId\":\"%s\"}".formatted(group, material == null ? group : material))))
                .isEqualTo("masterdata.feedingPoint.allowedInvalid");

        // 修改、停用、删除
        String id = created.get("id").asString();
        JsonNode updated = body(call(put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"集中供料罐","operationId":"%s","equipmentIds":["%s"],"version":%d}"""
                .formatted(code, coat, a, created.get("version").asInt()))), 200);
        assertThat(updated.get("equipment").size()).isEqualTo(1);
        assertThat(updated.get("allowed").isEmpty()).isTrue();
        call(post(URL + "/deactivate").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"));
        assertThat(findBy(body(call(get(URL)), 200), "id", id).get("status").asString()).isEqualTo("INACTIVE");
        assertThat(call(delete(URL + "/" + id)).getStatus()).isEqualTo(204);
    }

    // ---------- 工具 ----------

    private MockHttpServletResponse createPublic(String code, Long lineId, String equipmentIds, String allowed)
            throws Exception {
        return call(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"公共上料点","operationId":"%s","lineId":%s,"equipmentIds":[%s],"allowed":[%s]}"""
                .formatted(code, coat, lineId == null ? "null" : "\"" + lineId + "\"", equipmentIds, allowed)));
    }

    private String equipment(String model, Long station) throws Exception {
        return body(call(post(EQUIPMENT).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"设备","modelId":"%s","stationIds":%s}"""
                .formatted(code("EQ"), model, station == null ? "[]" : "[" + station + "]"))), 201).get("id").asString();
    }

    private static int countFor(JsonNode points, String equipmentId) {
        int n = 0;
        for (JsonNode p : points) {
            if (p.get("kind").asString().equals("EQUIPMENT") && p.get("status").asString().equals("ACTIVE")
                    && p.get("equipment").get(0).get("id").asString().equals(equipmentId)) {
                n++;
            }
        }
        return n;
    }

    private String operation(String name) throws Exception {
        return body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"%s"},"activate":true}""".formatted(code("OP"), name))), 201)
                .get("id").asString();
    }

    private long plant(String kind, Long parent, Long workshopId, String extra) throws Exception {
        String c = code(kind.substring(0, 2));
        return body(call(post(PLANT).contentType(MediaType.APPLICATION_JSON).content("""
                {"kind":"%s","code":"%s","name":"%s-%s","parentId":%s,"workshopId":%s%s,"activate":true}"""
                .formatted(kind, c, kind, c, parent, workshopId, extra))), 201).get("id").asLong();
    }

    private static JsonNode findBy(JsonNode all, String field, String value) {
        for (JsonNode node : all) {
            if (node.get(field).asString().equals(value)) {
                return node;
            }
        }
        throw new AssertionError("没有找到 " + field + "=" + value);
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
