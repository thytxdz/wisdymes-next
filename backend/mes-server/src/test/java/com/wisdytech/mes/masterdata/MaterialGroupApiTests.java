package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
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
 * 物料组的接口测试（2026-11-17 决策）：客户维护的分类树，只有顶层组选物料类型，子组和物料自动带出。
 */
@IntegrationTest
class MaterialGroupApiTests {

    private static final String URL = "/api/masterdata/material-groups";
    private static final String MATERIAL = "/api/masterdata/materials";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.materialGroup.read", () -> "masterdata.materialGroup.create",
            () -> "masterdata.materialGroup.edit", () -> "masterdata.materialGroup.delete",
            () -> "masterdata.material.read", () -> "masterdata.material.create", () -> "masterdata.material.edit");
    private static final RequestPostProcessor MATERIAL_ONLY = user("lisi").authorities(() -> "masterdata.material.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Test
    void 装好就有默认的顶层物料组_有物料权限也能取() throws Exception {
        JsonNode all = body(call(MATERIAL_ONLY, get(URL)), 200);
        assertThat(all.findValuesAsString("code")).contains("FG", "SFG", "RAW", "AUX", "PKG", "SPARE", "TOOL");
        assertThat(call(MATERIAL_ONLY, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"X\"}")).getStatus()).isEqualTo(403);
    }

    @Test
    void 子组继承顶层组的物料类型_物料选物料组后自动带出物料类型() throws Exception {
        String root = id(create("{\"code\":\"%s\",\"name\":\"原材料\",\"materialType\":\"PURCHASED\",\"activate\":true}"
                .formatted(newCode())));
        // 子组填了物料类型也不保存，继承顶层组的
        JsonNode child = body(create("""
                {"code":"%s","name":"正极材料","parentId":"%s","materialType":"PRODUCT","activate":true}"""
                .formatted(newCode(), root)), 201);
        assertThat(child.get("materialType").isNull()).isTrue();
        assertThat(child.get("effectiveMaterialType").asString()).isEqualTo("PURCHASED");

        JsonNode material = body(call(MANAGER, post(MATERIAL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"NCM811","groupId":"%s","unit":"kg","activate":true}"""
                .formatted(newCode(), child.get("id").asString()))), 201);
        assertThat(material.get("type").asString()).isEqualTo("PURCHASED");
        assertThat(material.get("groupName").asString()).isEqualTo("正极材料");

        // 按上级物料组查询，下级组的物料也查得到
        JsonNode found = body(call(MANAGER, get(MATERIAL).param("groupId", root)), 200);
        assertThat(found.get("items").findValuesAsString("code")).contains(material.get("code").asString());
    }

    @Test
    void 顶层组启用前必须选物料类型_启用后不能改类型和上级() throws Exception {
        JsonNode draft = body(create("{\"code\":\"%s\"}".formatted(newCode())), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList())
                .containsExactly("name", "materialType");
        String code = newCode();
        String id = id(create("{\"code\":\"%s\",\"name\":\"产品\",\"materialType\":\"PRODUCT\",\"activate\":true}"
                .formatted(code)));
        MockHttpServletResponse changed = call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"%s","name":"成品","materialType":"PURCHASED","sortOrder":0,"version":0}"""
                        .formatted(code)));
        assertThat(body(changed, 400).get("code").asString()).isEqualTo("masterdata.materialGroup.structureLocked");
    }

    @Test
    void 启用过的物料不能换到别的物料类型的物料组_有物料在用的组不能删除() throws Exception {
        String purchased = id(create("{\"code\":\"%s\",\"name\":\"物料\",\"materialType\":\"PURCHASED\",\"activate\":true}"
                .formatted(newCode())));
        String finished = id(create("{\"code\":\"%s\",\"name\":\"产品\",\"materialType\":\"PRODUCT\",\"activate\":true}"
                .formatted(newCode())));
        String code = newCode();
        JsonNode material = body(call(MANAGER, post(MATERIAL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","groupId":"%s","unit":"kg","activate":true}""".formatted(code, purchased))), 201);
        MockHttpServletResponse moved = call(MANAGER, put(MATERIAL + "/" + material.get("id").asString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"code":"%s","name":"x","groupId":"%s","unit":"kg","version":0}""".formatted(code, finished)));
        assertThat(body(moved, 400).get("code").asString()).isEqualTo("masterdata.material.typeLocked");

        String draftGroup = id(create("{\"code\":\"%s\",\"name\":\"草稿组\",\"materialType\":\"PURCHASED\"}"
                .formatted(newCode())));
        body(call(MANAGER, post(MATERIAL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","groupId":"%s"}""".formatted(newCode(), draftGroup))), 201);
        assertThat(body(call(MANAGER, delete(URL + "/" + draftGroup)), 409).get("code").asString())
                .isEqualTo("masterdata.materialGroup.inUse");
    }

    // ---------- 工具 ----------

    private static String newCode() {
        return "G" + UUID.randomUUID().toString().substring(0, 7).toUpperCase();
    }

    private MockHttpServletResponse create(String body) throws Exception {
        return call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String id(MockHttpServletResponse response) throws Exception {
        return body(response, 201).get("id").asString();
    }

    private MockHttpServletResponse call(RequestPostProcessor user, AbstractMockHttpServletRequestBuilder<?> request)
            throws Exception {
        return mvc.perform(request.with(user).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
