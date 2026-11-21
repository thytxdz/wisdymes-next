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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 计量单位和物料单位的接口测试（2026-11-17 决策）：同类别自动换算、跨类别在物料上维护、默认单位只能选能换算的、
 * 启用后不能改换算关系和基本单位。
 */
@IntegrationTest
class UnitOfMeasureApiTests {

    private static final String UOM = "/api/masterdata/uoms";
    private static final String MATERIAL = "/api/masterdata/materials";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.uom.read", () -> "masterdata.uom.create", () -> "masterdata.uom.edit",
            () -> "masterdata.uom.delete", () -> "masterdata.material.read", () -> "masterdata.material.create",
            () -> "masterdata.material.edit");
    private static final RequestPostProcessor MATERIAL_ONLY = user("lisi").authorities(() -> "masterdata.material.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    MaterialCatalog catalog;

    @Autowired
    JdbcClient jdbc;

    @Test
    void 装好就有常用单位_有物料权限也能取单位选项() throws Exception {
        JsonNode options = body(call(MATERIAL_ONLY, get(UOM + "/options")), 200);
        assertThat(options.findValuesAsString("code")).contains("kg", "t", "m", "pcs", "roll");
        assertThat(call(MATERIAL_ONLY, get(UOM)).getStatus()).isEqualTo(403);
    }

    @Test
    void 草稿单位可以先不填完_启用后不能改类别和换算系数() throws Exception {
        String code = newCode();
        JsonNode draft = body(createUom("{\"code\":\"%s\",\"names\":{}}".formatted(code)), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList())
                .containsExactly("names", "category");
        long id = draft.get("id").asLong();
        assertThat(body(activate(UOM, id), 400).get("code").asString()).isEqualTo("platform.data.incompleteBatch");

        JsonNode filled = body(updateUom(id, code, "MASS", "0.5", 0), 200);
        assertThat(filled.get("missing").isEmpty()).isTrue();
        assertThat(activate(UOM, id).getStatus()).isEqualTo(204);
        assertThat(body(updateUom(id, code, "MASS", "0.6", 2), 400).get("code").asString())
                .isEqualTo("masterdata.uom.conversionLocked");

        // 包装类没有通用换算系数：填了也不保存
        JsonNode pack = body(createUom("""
                {"code":"%s","names":{"zh-CN":"筐"},"category":"PACKAGE","factor":3,"activate":true}"""
                .formatted(newCode())), 201);
        assertThat(pack.get("factor").isNull()).isTrue();
        assertThat(body(createUom("{\"code\":\"kg\",\"names\":{}}"), 409).get("code").asString())
                .isEqualTo("masterdata.uom.codeDuplicated");
    }

    @Test
    void 同类别自动换算_跨类别在物料上维护() throws Exception {
        // 铜箔：基本单位 m，库存按卷（1 卷 = 1200 m），BOM 用 mm
        String foil = newCode();
        JsonNode created = body(createMaterial("""
                {"code":"%s","name":"铜箔","groupId":"@RAW@","unit":"m","stockUnit":"roll","bomUnit":"mm",
                 "conversions":[{"unit":"roll","factor":1200}],"activate":true}""".formatted(foil)), 201);
        assertThat(created.get("stockUnit").asString()).isEqualTo("roll");
        assertThat(created.get("conversions").get(0).get("factor").asInt()).isEqualTo(1200);

        assertThat(catalog.toBaseQuantity(foil, new BigDecimal("3"), "roll")).isEqualByComparingTo("3600");
        assertThat(catalog.toBaseQuantity(foil, new BigDecimal("2500"), "mm")).isEqualByComparingTo("2.5");
        assertThat(catalog.toBaseQuantity(foil, new BigDecimal("1"), "km")).isEqualByComparingTo("1000");
        assertThat(catalog.convertibleUnits(foil)).contains("m", "mm", "km", "roll").doesNotContain("kg", "barrel");
        assertThatThrownBy(() -> catalog.toBaseQuantity(foil, BigDecimal.ONE, "kg"))
                .hasMessage("masterdata.material.unitNotConvertible");

        // 正极材料：来料按吨、BOM 按千克，不用在物料上维护任何换算
        String powder = newCode();
        body(createMaterial("""
                {"code":"%s","name":"正极材料","groupId":"@RAW@","unit":"kg","stockUnit":"t","bomUnit":"kg"}"""
                .formatted(powder)), 201);
        assertThat(catalog.toBaseQuantity(powder, new BigDecimal("2"), "t")).isEqualByComparingTo("2000");
    }

    @Test
    void 默认单位只能选能换算的_同类别的不用也不能在物料上换算() throws Exception {
        assertThat(body(createMaterial("""
                {"code":"%s","name":"x","groupId":"@RAW@","unit":"kg","stockUnit":"barrel"}""".formatted(newCode())), 400)
                .get("message").asString()).isEqualTo("单位 barrel 不能换算成基本单位 kg：请选择同一类别的单位，或者先在物料换算里维护它");
        assertThat(body(createMaterial("""
                {"code":"%s","name":"x","groupId":"@RAW@","unit":"kg","conversions":[{"unit":"t","factor":999}]}"""
                .formatted(newCode())), 400).get("code").asString()).isEqualTo("masterdata.material.conversionRedundant");
        assertThat(body(createMaterial("""
                {"code":"%s","name":"x","groupId":"@RAW@","stockUnit":"t"}""".formatted(newCode())), 400)
                .get("code").asString()).isEqualTo("masterdata.material.baseUnitFirst");
        assertThat(body(createMaterial("""
                {"code":"%s","name":"x","groupId":"@RAW@","unit":"NO_SUCH"}""".formatted(newCode())), 400)
                .get("code").asString()).isEqualTo("masterdata.material.unitNotFound");
    }

    @Test
    void 启用的物料只能用启用的单位_启用后不能改基本单位_在用的单位不能停用() throws Exception {
        String draftUnit = newCode();
        long unitId = body(createUom("""
                {"code":"%s","names":{"zh-CN":"草稿单位"},"category":"COUNT","factor":10}""".formatted(draftUnit)), 201)
                .get("id").asLong();
        // 草稿物料可以先用草稿单位，启用时不行
        long materialId = body(createMaterial("""
                {"code":"%s","name":"x","groupId":"@RAW@","unit":"%s"}""".formatted(newCode(), draftUnit)), 201)
                .get("id").asLong();
        assertThat(body(activate(MATERIAL, materialId), 400).get("code").asString())
                .isEqualTo("masterdata.material.unitNotActive");
        assertThat(activate(UOM, unitId).getStatus()).isEqualTo(204);
        assertThat(activate(MATERIAL, materialId).getStatus()).isEqualTo(204);

        // 启用后不能改基本单位
        JsonNode current = body(call(MANAGER, get(MATERIAL + "/" + materialId)), 200);
        MockHttpServletResponse changed = call(MANAGER, put(MATERIAL + "/" + materialId)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"code":"%s","name":"x","groupId":"@RAW@","unit":"pcs","version":%d}"""
                        .formatted(current.get("code").asString(), current.get("version").asInt())));
        assertThat(body(changed, 400).get("code").asString()).isEqualTo("masterdata.material.baseUnitLocked");

        // 还有启用的物料在用，单位不能停用
        assertThat(body(call(MANAGER, post(UOM + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + unitId + "]}")), 409).get("code").asString())
                .isEqualTo("masterdata.uom.usedByActive");
    }

    // ---------- 工具 ----------

    private static String newCode() {
        return "U" + UUID.randomUUID().toString().substring(0, 7).toUpperCase();
    }

    private MockHttpServletResponse createUom(String body) throws Exception {
        return call(MANAGER, post(UOM).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private MockHttpServletResponse updateUom(long id, String code, String category, String factor, int version)
            throws Exception {
        return call(MANAGER, put(UOM + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"测试单位"},"category":"%s","factor":%s,"decimals":3,"version":%d}"""
                .formatted(code, category, factor, version)));
    }

    private MockHttpServletResponse createMaterial(String body) throws Exception {
        return call(MANAGER, post(MATERIAL).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private MockHttpServletResponse activate(String base, long id) throws Exception {
        return call(MANAGER, post(base + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + id + "]}"));
    }

    private MockHttpServletResponse call(RequestPostProcessor user, AbstractMockHttpServletRequestBuilder<?> request)
            throws Exception {
        return mvc.perform(request.with(user).with(xsrf()).with(groups())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    /** 请求里的 @RAW@、@FG@ 这类占位符换成预置物料组（按编码）的 ID */
    private RequestPostProcessor groups() {
        return request -> {
            byte[] content = request.getContentAsByteArray();
            if (content != null && content.length > 0) {
                String text = new String(content, StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("@([A-Z]+)@").matcher(text);
                StringBuilder replaced = new StringBuilder();
                while (m.find()) {
                    String id = jdbc.sql("select id from masterdata.material_group where code = :c and not deleted")
                            .param("c", m.group(1)).query(String.class).single();
                    m.appendReplacement(replaced, id);
                }
                m.appendTail(replaced);
                request.setContent(replaced.toString().getBytes(StandardCharsets.UTF_8));
            }
            return request;
        };
    }
}
