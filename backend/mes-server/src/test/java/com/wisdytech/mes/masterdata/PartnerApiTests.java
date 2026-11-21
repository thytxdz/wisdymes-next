package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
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
import java.util.List;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 客户、供应商的接口测试（2026-11-17 决策）：两张表、一个联系人、物料可以关联多个供应商。
 * 供应商类型是系统字典、可以多选，物料只能关联类型对得上的供应商（2026-11-18 决策）。
 */
@IntegrationTest
class PartnerApiTests {

    private static final String CUSTOMER = "/api/masterdata/customers";
    private static final String SUPPLIER = "/api/masterdata/suppliers";
    private static final String MATERIAL = "/api/masterdata/materials";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.customer.read", () -> "masterdata.customer.create", () -> "masterdata.customer.edit",
            () -> "masterdata.customer.delete", () -> "masterdata.supplier.read", () -> "masterdata.supplier.create",
            () -> "masterdata.supplier.edit", () -> "masterdata.supplier.delete", () -> "masterdata.material.read",
            () -> "masterdata.material.create", () -> "masterdata.material.edit");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(
            () -> "masterdata.customer.read", () -> "masterdata.material.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Test
    void 客户_新建_查询_修改_删除_国家统一存大写() throws Exception {
        String code = newCode();
        JsonNode created = body(call(MANAGER, post(CUSTOMER).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":" 欧洲客户 ","shortName":"EU","country":"DE","contactEmail":"buyer@example.com"}"""
                .formatted(code))), 201);
        String id = created.get("id").asString();
        assertThat(created.get("name").asString()).isEqualTo("欧洲客户");
        assertThat(created.get("country").asString()).isEqualTo("DE");
        assertThat(body(call(VIEWER, get(CUSTOMER).param("keyword", "EU")), 200).get("items").findValuesAsString("code"))
                .contains(code);

        JsonNode updated = body(call(MANAGER, put(CUSTOMER + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"欧洲客户","country":"FR","version":0}""".formatted(code))), 200);
        assertThat(updated.get("country").asString()).isEqualTo("FR");
        assertThat(updated.get("shortName").isNull()).isTrue();

        assertThat(call(MANAGER, delete(CUSTOMER + "/" + id)).getStatus()).isEqualTo(204);
        List<String> actions = jdbc.sql("""
                        select action from platform.audit_log
                        where entity_type = 'masterdata.customer' and entity_id = :id order by id""")
                .param("id", id).query(String.class).list();
        assertThat(actions).containsExactly("CREATE", "UPDATE", "DELETE");
    }

    @Test
    void 客户_名称启用前必填_编码重复_填写有误_只有查看权限不能新建() throws Exception {
        assertThat(body(call(MANAGER, post(CUSTOMER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"activate\":true}".formatted(newCode()))), 400)
                .get("fieldErrors").findValuesAsString("field")).containsExactly("name");
        String code = newCode();
        body(call(MANAGER, post(CUSTOMER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(code))), 201);
        assertThat(body(call(MANAGER, post(CUSTOMER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(code))), 409).get("message").asString())
                .isEqualTo("客户编码 " + code + " 已存在");
        assertThat(body(call(MANAGER, post(CUSTOMER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"country\":\"Germany\",\"contactEmail\":\"x\"}".formatted(newCode()))), 400)
                .get("fieldErrors").findValuesAsString("field")).containsExactlyInAnyOrder("country", "contactEmail");
        assertThat(call(VIEWER, post(CUSTOMER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(newCode()))).getStatus()).isEqualTo(403);
    }

    @Test
    void 供应商类型是系统字典_可以多选_启用前至少选一个_可以按类型查询() throws Exception {
        assertThat(body(call(VIEWER, get(SUPPLIER + "/types")), 200).findValuesAsString("value"))
                .containsExactly("MATERIAL", "EQUIPMENT", "TOOLING_SPARE");
        // 设备厂家同时卖备件：一个供应商两个类型
        JsonNode supplier = body(createSupplier(newCode(), "\"TOOLING_SPARE\",\"EQUIPMENT\",\"EQUIPMENT\"", true), 201);
        String id = supplier.get("id").asString();
        assertThat(supplier.get("supplierTypes").valueStream().map(JsonNode::asString).toList())
                .containsExactly("EQUIPMENT", "TOOLING_SPARE");
        assertThat(createSupplier(newCode(), "\"NO_SUCH\"", false).getStatus()).isEqualTo(400);
        assertThat(body(createSupplier(newCode(), "", true), 400).get("fieldErrors").findValuesAsString("field"))
                .containsExactly("supplierTypes");
        // 草稿可以先不选
        JsonNode draft = body(createSupplier(newCode(), "", false), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("supplierTypes");

        // 按类型查询：有这个类型的都查得到
        List<String> equipment = body(call(MANAGER, get(SUPPLIER).param("supplierType", "EQUIPMENT").param("size", "500")),
                200).get("items").findValuesAsString("id");
        assertThat(equipment).contains(id);
        assertThat(body(call(MANAGER, get(SUPPLIER).param("supplierType", "MATERIAL").param("size", "500")), 200)
                .get("items").findValuesAsString("id")).doesNotContain(id);
        assertThat(body(call(MANAGER, get(SUPPLIER + "/options").param("type", "TOOLING_SPARE")), 200)
                .findValuesAsString("id")).contains(id);
        assertThat(body(call(MANAGER, get(SUPPLIER + "/options").param("type", "MATERIAL")), 200)
                .findValuesAsString("id")).doesNotContain(id);

        // 去掉一个类型
        JsonNode updated = body(call(MANAGER, put(SUPPLIER + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","supplierTypes":["EQUIPMENT"],"version":0}""".formatted(supplier.get("code")
                .asString()))), 200);
        assertThat(updated.get("supplierTypes").valueStream().map(JsonNode::asString).toList()).containsExactly("EQUIPMENT");
    }

    @Test
    void 物料只能关联类型对得上的供应商_产品不能关联_没选物料组不能关联() throws Exception {
        String materialSupplier = body(createSupplier(newCode(), "\"MATERIAL\"", true), 201).get("id").asString();
        String spareSupplier = body(createSupplier(newCode(), "\"TOOLING_SPARE\"", true), 201).get("id").asString();

        assertThat(body(createMaterial(newCode(), "RAW", spareSupplier), 400).get("code").asString())
                .isEqualTo("masterdata.material.supplierTypeMismatch.MATERIAL");
        assertThat(body(createMaterial(newCode(), "SPARE", materialSupplier), 400).get("code").asString())
                .isEqualTo("masterdata.material.supplierTypeMismatch.TOOLING_SPARE");
        assertThat(createMaterial(newCode(), "SPARE", spareSupplier).getStatus()).isEqualTo(201);
        assertThat(body(createMaterial(newCode(), "FG", materialSupplier), 400).get("code").asString())
                .isEqualTo("masterdata.material.supplierNotAllowed");
        assertThat(body(createMaterial(newCode(), null, materialSupplier), 400).get("code").asString())
                .isEqualTo("masterdata.material.supplierNeedsGroup");
    }

    @Test
    void 物料可以关联多个供应商_只能新加启用的供应商_停用后关系保留() throws Exception {
        String a = body(createSupplier(newCode(), "\"MATERIAL\"", true), 201).get("id").asString();
        String b = body(createSupplier(newCode(), "\"MATERIAL\"", true), 201).get("id").asString();
        String draft = body(createSupplier(newCode(), "\"MATERIAL\"", false), 201).get("id").asString();
        // 有物料权限也能取到供应商选项（只有启用的）
        List<String> options = body(call(VIEWER, get(SUPPLIER + "/options")), 200).findValuesAsString("id");
        assertThat(options).contains(a, b).doesNotContain(draft);

        String code = newCode();
        String raw = group("RAW");
        JsonNode material = body(call(MANAGER, post(MATERIAL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"隔膜","groupId":"%s","supplierIds":["%s","%s"]}""".formatted(code, raw, a, b))), 201);
        assertThat(material.get("suppliers").findValuesAsString("id")).containsExactlyInAnyOrder(a, b);
        String id = material.get("id").asString();

        assertThat(body(call(MANAGER, put(MATERIAL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"隔膜","groupId":"%s","supplierIds":["%s","%s"],"version":0}""".formatted(code, raw, a, draft))), 400)
                .get("code").asString()).isEqualTo("masterdata.material.supplierNotActive");

        // 供应商停用后，已有的关系保留，物料照常可以保存
        call(MANAGER, post(SUPPLIER + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + b + "\"]}"));
        JsonNode saved = body(call(MANAGER, put(MATERIAL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"隔膜改名","groupId":"%s","supplierIds":["%s","%s"],"version":0}""".formatted(code, raw, a, b))), 200);
        assertThat(saved.get("suppliers").findValuesAsString("status")).contains("INACTIVE");
        // 不传 supplierIds 表示不改；传空列表表示清空
        JsonNode untouched = body(call(MANAGER, put(MATERIAL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"隔膜","groupId":"%s","version":1}""".formatted(code, raw))), 200);
        assertThat(untouched.get("suppliers")).hasSize(2);
        JsonNode cleared = body(call(MANAGER, put(MATERIAL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"隔膜","groupId":"%s","supplierIds":[],"version":2}""".formatted(code, raw))), 200);
        assertThat(cleared.get("suppliers")).isEmpty();
    }

    // ---------- 工具 ----------

    private static String newCode() {
        return "P" + UUID.randomUUID().toString().substring(0, 7).toUpperCase();
    }

    /** @param types JSON 数组里的内容，例如 {@code "MATERIAL","EQUIPMENT"} */
    private MockHttpServletResponse createSupplier(String code, String types, boolean activate) throws Exception {
        return call(MANAGER, post(SUPPLIER).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"供应商%s","supplierTypes":[%s],"activate":%s}""".formatted(code, code, types, activate)));
    }

    /** @param groupCode 预置物料组的编码，null 表示不选物料组 */
    private MockHttpServletResponse createMaterial(String code, String groupCode, String supplierId) throws Exception {
        String group = groupCode == null ? "null" : "\"" + group(groupCode) + "\"";
        return call(MANAGER, post(MATERIAL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","groupId":%s,"supplierIds":["%s"]}""".formatted(code, group, supplierId)));
    }

    private String group(String code) {
        return jdbc.sql("select id from masterdata.material_group where code = :c and not deleted")
                .param("c", code).query(String.class).single();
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
