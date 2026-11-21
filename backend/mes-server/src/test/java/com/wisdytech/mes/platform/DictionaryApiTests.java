package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.TestDeclarations;
import org.junit.jupiter.api.AfterEach;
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
 * 字典配置：系统字典只能改显示名称（物料类型），业务字典由客户维护值（草稿 → 启用 → 停用）。
 */
@IntegrationTest
class DictionaryApiTests {

    private static final String MATERIAL_TYPE = "/api/platform/dicts/masterdata.materialType";
    private static final String REASON = "/api/platform/dicts/" + TestDeclarations.REASON_DICT;
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.dict.read", () -> "masterdata.dict.edit", () -> "test.dict.read", () -> "test.dict.edit");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(() -> "masterdata.dict.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @AfterEach
    void clean() {
        jdbc.sql("delete from platform.dict_label_override").update();
    }

    @Test
    void 系统字典只能改显示名称_所有地方跟着变_名称留空就恢复默认() throws Exception {
        JsonNode values = body(call(VIEWER, get(MATERIAL_TYPE + "/system-values")), 200);
        assertThat(values.findValuesAsString("value")).contains("PURCHASED", "PRODUCT");
        assertThat(values.get(0).get("defaultNames").get("zh-CN").asString()).isEqualTo("产品");

        JsonNode saved = body(call(MANAGER, put(MATERIAL_TYPE + "/system-values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[{\"value\":\"PRODUCT\",\"names\":{\"zh-CN\":\"产成品\"},\"version\":null}]}")), 200);
        JsonNode finished = saved.valueStream().filter(v -> v.get("value").asString().equals("PRODUCT")).findFirst()
                .orElseThrow();
        assertThat(finished.get("names").get("zh-CN").asString()).isEqualTo("产成品");

        JsonNode labels = body(call(VIEWER, get("/api/platform/dicts/labels")), 200);
        assertThat(labels.get("masterdata.materialType").get("PRODUCT").asString()).isEqualTo("产成品");
        JsonNode english = body(call(VIEWER, get("/api/platform/dicts/labels").header("Accept-Language", "en-US")), 200);
        assertThat(english.get("masterdata.materialType").get("PRODUCT").asString()).isEqualTo("Product");

        // 不能新增值；没有编辑权限不能改
        assertThat(call(MANAGER, put(MATERIAL_TYPE + "/system-values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[{\"value\":\"NEW\",\"names\":{\"zh-CN\":\"新\"},\"version\":null}]}")).getStatus())
                .isEqualTo(400);
        assertThat(call(VIEWER, put(MATERIAL_TYPE + "/system-values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[]}")).getStatus()).isEqualTo(403);

        int version = finished.get("version").asInt();
        body(call(MANAGER, put(MATERIAL_TYPE + "/system-values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[{\"value\":\"PRODUCT\",\"names\":{\"zh-CN\":\"\"},\"version\":" + version + "}]}")), 200);
        assertThat(body(call(VIEWER, get("/api/platform/dicts/labels")), 200).get("masterdata.materialType")
                .get("PRODUCT").asString()).isEqualTo("产品");
    }

    @Test
    void 业务字典值_草稿不能被选_启用后不能删除只能停用() throws Exception {
        String code = "R" + UUID.randomUUID().toString().substring(0, 6);
        JsonNode created = body(call(MANAGER, post(REASON + "/values").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"缺料","en-US":"Material shortage"},"sortOrder":1}""".formatted(code))), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("status").asString()).isEqualTo("DRAFT");
        assertThat(body(call(MANAGER, get(REASON + "/options")), 200).findValuesAsString("value")).doesNotContain(code);

        assertThat(call(MANAGER, post(REASON + "/values/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + id + "]}")).getStatus()).isEqualTo(204);
        JsonNode options = body(call(MANAGER, get(REASON + "/options").header("Accept-Language", "en-US")), 200);
        assertThat(options.toString()).contains(code, "Material shortage");

        assertThat(body(call(MANAGER, delete(REASON + "/values/" + id)), 409).get("code").asString())
                .isEqualTo("platform.status.deleteNotDraft");
        assertThat(call(MANAGER, post(REASON + "/values/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + id + "]}")).getStatus()).isEqualTo(204);
        assertThat(body(call(MANAGER, get(REASON + "/options")), 200).findValuesAsString("value")).doesNotContain(code);
        // 停用后历史数据照常显示名称
        assertThat(body(call(MANAGER, get("/api/platform/dicts/labels")), 200).get(TestDeclarations.REASON_DICT)
                .get(code).asString()).isEqualTo("缺料");
    }

    @Test
    void 名称启用前至少填一种语言_草稿可以先不填_编码不能重复() throws Exception {
        assertThat(body(call(MANAGER, post(REASON + "/values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"X1\",\"names\":{\"zh-CN\":\" \"},\"activate\":true}")), 400)
                .get("fieldErrors").findValuesAsString("field")).containsExactly("names");
        String draftCode = "D" + UUID.randomUUID().toString().substring(0, 6);
        JsonNode draft = body(call(MANAGER, post(REASON + "/values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"names\":{}}".formatted(draftCode))), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("names");
        assertThat(body(call(MANAGER, post(REASON + "/values/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + draft.get("id").asLong() + "]}")), 400).get("code").asString())
                .isEqualTo("platform.data.incompleteBatch");
        String code = "D" + UUID.randomUUID().toString().substring(0, 6);
        body(call(MANAGER, post(REASON + "/values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"names\":{\"zh-CN\":\"a\"}}".formatted(code))), 201);
        assertThat(call(MANAGER, post(REASON + "/values").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"names\":{\"zh-CN\":\"b\"}}".formatted(code))).getStatus()).isEqualTo(409);
    }

    @Test
    void 每个字典都有中英文名称和说明_系统字典值都有默认名称() throws Exception {
        for (String locale : new String[] {"zh-CN", "en-US"}) {
            for (String kind : new String[] {"SYSTEM", "BUSINESS"}) {
                JsonNode list = body(call(MANAGER, get("/api/platform/dicts").param("kind", kind)
                        .header("Accept-Language", locale)), 200);
                for (JsonNode dict : list) {
                    assertThat(dict.get("name").asString()).as(dict.get("code").asString()).doesNotStartWith("dict.");
                    assertThat(dict.get("hint").asString()).as(dict.get("code").asString()).doesNotStartWith("dict.");
                }
            }
            JsonNode labels = body(call(MANAGER, get("/api/platform/dicts/labels").header("Accept-Language", locale)), 200);
            labels.properties().forEach(e -> e.getValue().properties().forEach(v ->
                    assertThat(v.getValue().asString()).as(e.getKey() + "." + v.getKey()).doesNotStartWith("dict.")));
        }
    }

    private MockHttpServletResponse call(RequestPostProcessor who, AbstractMockHttpServletRequestBuilder<?> request)
            throws Exception {
        return mvc.perform(request.with(who).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
