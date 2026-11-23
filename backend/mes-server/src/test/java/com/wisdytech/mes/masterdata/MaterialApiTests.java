package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static com.wisdytech.mes.TestRequests.xsrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 物料管理的接口测试，也是"一个主数据功能要测哪些东西"的样板。
 */
@IntegrationTest
class MaterialApiTests {

    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.material.read", () -> "masterdata.material.create",
            () -> "masterdata.material.edit", () -> "masterdata.material.delete",
            () -> "masterdata.material.import", () -> "masterdata.material.export");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(() -> "masterdata.material.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MaterialCatalog catalog;

    @Test
    void 新建_查询_修改_删除() throws Exception {
        String code = newCode();
        JsonNode created = body(call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":" 正极材料 NCM811 ","spec":"25kg/袋","revision":" B ","groupId":"@RAW@","unit":"kg","ext":{"supplierGrade":"A"}}
                """.formatted(code))), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("name").asString()).isEqualTo("正极材料 NCM811");
        assertThat(created.get("status").asString()).isEqualTo("DRAFT");
        assertThat(created.get("revision").asString()).as("物料版本，非必填").isEqualTo("B");
        assertThat(created.get("version").asInt()).isZero();
        assertThat(created.get("updatedBy").asString()).isEqualTo("zhangsan");
        assertThat(created.get("ext").get("supplierGrade").asString()).isEqualTo("A");

        JsonNode page = body(call(VIEWER, get(URL).param("keyword", code)), 200);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("code").asString()).isEqualTo(code);

        // 草稿可以改编码
        String newCode = newCode();
        JsonNode updated = body(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"正极材料","groupId":"@RAW@","unit":"kg","version":0}
                """.formatted(newCode))), 200);
        assertThat(updated.get("version").asInt()).isEqualTo(1);
        assertThat(updated.get("code").asString()).isEqualTo(newCode);
        assertThat(updated.get("spec").isNull()).isTrue();
        assertThat(updated.get("revision").isNull()).isTrue();

        assertThat(call(MANAGER, delete(URL + "/" + id)).getStatus()).isEqualTo(204);
        assertThat(call(MANAGER, get(URL + "/" + id)).getStatus()).isEqualTo(404);

        List<String> actions = jdbc.sql("""
                        select action from platform.audit_log
                        where entity_type = 'masterdata.material' and entity_id = :id order by id""")
                .param("id", String.valueOf(id)).query(String.class).list();
        assertThat(actions).containsExactly("CREATE", "UPDATE", "DELETE");
    }

    @Test
    void 启用后不能删除也不能改编码_只能停用_停用后可以重新启用() throws Exception {
        String code = newCode();
        long id = body(create(code), 201).get("id").asLong();
        assertThat(catalog.findByCode(code).orElseThrow().isReferenceable()).isFalse();

        // 草稿不需要停用
        assertThat(body(status("deactivate", id), 400).get("code").asString()).isEqualTo("platform.status.deactivateDraft");

        assertThat(status("activate", id).getStatus()).isEqualTo(204);
        assertThat(catalog.findByCode(code).orElseThrow().isReferenceable()).isTrue();

        MockHttpServletResponse deleting = call(MANAGER, delete(URL + "/" + id));
        assertThat(body(deleting, 409).get("code").asString()).isEqualTo("platform.status.deleteNotDraft");

        MockHttpServletResponse renaming = call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"%s","name":"改编码","groupId":"@RAW@","unit":"kg","version":1}""".formatted(newCode())));
        assertThat(body(renaming, 400).get("code").asString()).isEqualTo("platform.status.codeLocked");

        assertThat(status("deactivate", id).getStatus()).isEqualTo(204);
        assertThat(catalog.findByCode(code).orElseThrow().status().name()).isEqualTo("INACTIVE");
        assertThat(status("activate", id).getStatus()).isEqualTo(204);
        assertThat(catalog.findByCode(code).orElseThrow().isReferenceable()).isTrue();
    }

    @Test
    void 保存并启用_直接是启用状态() throws Exception {
        JsonNode created = body(call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"直接启用","groupId":"@RAW@","unit":"kg","activate":true}""".formatted(newCode()))), 201);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
    }

    @Test
    void 编码重复时按用户语言提示_删除后编码可以重新使用() throws Exception {
        String code = newCode();
        long id = body(create(code), 201).get("id").asLong();

        MockHttpServletResponse zh = create(code);
        assertThat(zh.getStatus()).isEqualTo(409);
        assertThat(body(zh, 409).get("message").asString()).isEqualTo("物料编码 " + code + " 已存在");

        MockHttpServletResponse en = call(MANAGER, post(URL).header("Accept-Language", "en-US")
                .contentType(MediaType.APPLICATION_JSON).content(createBody(code)));
        assertThat(body(en, 409).get("message").asString()).isEqualTo("Material code " + code + " already exists.");

        call(MANAGER, delete(URL + "/" + id));
        assertThat(create(code).getStatus()).isEqualTo(201);
    }

    @Test
    void 两人同时修改时后保存的人收到提示_不会悄悄覆盖() throws Exception {
        long id = body(create(newCode()), 201).get("id").asLong();
        String code = body(call(MANAGER, get(URL + "/" + id)), 200).get("code").asString();
        String edit = """
                {"code":"%s","name":"%s","groupId":"@RAW@","unit":"kg","version":0}""";
        assertThat(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted(code, "第一个人"))).getStatus()).isEqualTo(200);

        MockHttpServletResponse second = call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted(code, "第二个人")));
        assertThat(second.getStatus()).isEqualTo(409);
        assertThat(body(second, 409).get("code").asString()).isEqualTo("platform.data.staleVersion");
    }

    @Test
    void 填写有误时逐个字段提示() throws Exception {
        MockHttpServletResponse response = call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"含 空格","name":"","groupId":"@RAW@","unit":"kg"}"""));
        JsonNode error = body(response, 400);
        assertThat(error.get("code").asString()).isEqualTo("platform.request.invalid");
        // 名称是"启用前必填"，保存草稿时不检查；编码任何时候都检查
        assertThat(error.get("fieldErrors").findValuesAsString("field")).containsExactly("code");
        assertThat(error.get("fieldErrors").findValuesAsString("message"))
                .contains("只能包含字母、数字、点、横线和下划线");
    }

    @Test
    void 草稿可以先不填完必填项_启用时必须填全() throws Exception {
        // 只填编码，保存为草稿
        String code = newCode();
        JsonNode draft = body(call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(code))), 201);
        long id = draft.get("id").asLong();
        assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList())
                .containsExactly("name", "group", "unit");

        // 保存并启用时必须填全：逐个字段提示
        JsonNode direct = body(call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"name\":\"x\",\"activate\":true}".formatted(newCode()))), 400);
        assertThat(direct.get("code").asString()).isEqualTo("platform.data.incomplete");
        assertThat(direct.get("message").asString()).isEqualTo("还有必填项没有填写，填完才能启用");
        assertThat(direct.get("fieldErrors").findValuesAsString("field")).containsExactly("group", "unit");
        assertThat(direct.get("fieldErrors").findValuesAsString("message")).containsOnly("启用前必须填写");

        // 启用草稿：逐条列出缺什么，整批都不启用
        String complete = newCode();
        long other = body(create(complete), 201).get("id").asLong();
        JsonNode batch = body(call(MANAGER, post(URL + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + other + "," + id + "]}")), 400);
        assertThat(batch.get("code").asString()).isEqualTo("platform.data.incompleteBatch");
        assertThat(batch.get("message").asString())
                .isEqualTo("1 条数据还没有填完，不能启用：" + code + "（缺物料名称、物料组、计量单位）");
        assertThat(body(call(VIEWER, get(URL + "/" + other)), 200).get("status").asString()).isEqualTo("DRAFT");

        // 填全以后可以启用；启用后再清空必填项不行
        body(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"补全","groupId":"@RAW@","unit":"kg","version":0}""".formatted(code))), 200);
        assertThat(status("activate", id).getStatus()).isEqualTo(204);
        JsonNode cleared = body(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"补全","groupId":"@RAW@","unit":"","version":2}""".formatted(code))), 400);
        assertThat(cleared.get("fieldErrors").findValuesAsString("field")).containsExactly("unit");
    }

    @Test
    void 产品页面只查产品_物料页面查物料和工装备件() throws Exception {
        String prefix = "P" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        for (String type : List.of("FG", "SFG", "RAW", "SPARE")) {
            body(call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                    {"code":"%s-%s","name":"x","groupId":"@%s@","unit":"pcs"}""".formatted(prefix, type, type))), 201);
        }
        JsonNode products = body(call(VIEWER, get(URL).param("keyword", prefix).param("types", "PRODUCT")), 200);
        assertThat(products.get("items").findValuesAsString("type")).containsExactly("PRODUCT", "PRODUCT");
        JsonNode purchased = body(call(VIEWER, get(URL).param("keyword", prefix)
                .param("types", "PURCHASED", "TOOLING_SPARE")), 200);
        // 备件组 2026-11-18 起属于工装备件
        assertThat(purchased.get("items").findValuesAsString("type")).containsExactly("PURCHASED", "TOOLING_SPARE");
    }

    @Test
    void 只有查看权限的人不能新建() throws Exception {
        MockHttpServletResponse response = call(VIEWER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(createBody(newCode())));
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(body(response, 403).get("code").asString()).isEqualTo("platform.auth.forbidden");
    }

    @Test
    void 其他模块通过公开接口按编码查物料() throws Exception {
        String code = newCode();
        create(code);
        MaterialInfo info = catalog.findByCode(code).orElseThrow();
        assertThat(info.type()).isEqualTo("PURCHASED");
        assertThat(catalog.findByCode("NOT-EXISTS")).isEmpty();
    }

    @Test
    void 导出再导入_按编码新增或更新() throws Exception {
        String existing = newCode();
        long existingId = body(create(existing), 201).get("id").asLong();
        status("activate", existingId);

        MockHttpServletResponse exported = call(MANAGER, get(URL + "/export").param("keyword", existing));
        assertThat(exported.getStatus()).isEqualTo(200);
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exported.getContentAsByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("物料编码");
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo(existing);
            assertThat(sheet.getRow(0).getCell(3).getStringCellValue()).isEqualTo("版本");
            assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).isEqualTo("RAW");
            assertThat(sheet.getRow(1).getCell(7).getStringCellValue()).isEqualTo("物料");
            assertThat(sheet.getRow(1).getCell(8).getStringCellValue()).isEqualTo("启用");
        }

        String added = newCode();
        byte[] file = xlsx(
                List.of(existing, "改过的名称", "", "", "AUX", "kg", "", "物料", "停用"),
                List.of(added, "新物料", "规格A", "B", "PKG", "pcs", "物料组填编码", "", ""));
        JsonNode result = body(importFile(file, true), 200);
        assertThat(result.get("errors").isEmpty()).isTrue();
        assertThat(result.get("created").asInt()).isEqualTo(1);
        assertThat(result.get("updated").asInt()).isEqualTo(1);

        MaterialInfo changed = catalog.findByCode(existing).orElseThrow();
        assertThat(changed.name()).isEqualTo("改过的名称");
        assertThat(changed.type()).isEqualTo("PURCHASED");
        // 状态列导入时忽略：已有物料的状态不变，新物料按"导入后直接启用"处理
        assertThat(changed.status().name()).isEqualTo("ACTIVE");
        MaterialInfo created = catalog.findByCode(added).orElseThrow();
        assertThat(created.type()).isEqualTo("PURCHASED");
        assertThat(created.status().name()).isEqualTo("ACTIVE");
        assertThat(body(call(VIEWER, get(URL).param("keyword", added)), 200).get("items").get(0).get("revision").asString())
                .as("版本列在规格型号后面").isEqualTo("B");
    }

    @Test
    void 导入有错误时整批不导入_并指出每一行的问题() throws Exception {
        String good = newCode();
        String duplicated = newCode();
        byte[] file = xlsx(
                List.of(good, "正常的行", "", "", "RAW", "kg", "", ""),
                List.of(duplicated, "", "", "", "NO_SUCH", "kg", "", ""),
                List.of(duplicated, "重复", "", "", "RAW", "kg", "", ""));
        JsonNode result = body(importFile(file, false), 200);
        assertThat(result.get("created").asInt()).isZero();
        List<String> errors = result.get("errors").valueStream().map(JsonNode::asString).toList();
        assertThat(errors).anyMatch(e -> e.startsWith("第 3 行") && e.contains("物料组") && e.contains("NO_SUCH"));
        assertThat(errors).anyMatch(e -> e.startsWith("第 4 行") && e.contains("重复"));
        assertThat(catalog.findByCode(good)).isEmpty();
    }

    @Test
    void 导入为草稿时可以不填完_导入并启用时每一行都要填全() throws Exception {
        String partial = newCode();
        byte[] file = xlsx(List.of(partial, "", "", "", "", "", "", ""));
        JsonNode asActive = body(importFile(file, true), 200);
        assertThat(asActive.get("created").asInt()).isZero();
        List<String> errors = asActive.get("errors").valueStream().map(JsonNode::asString).toList();
        assertThat(errors).anyMatch(e -> e.startsWith("第 2 行") && e.contains("物料名称") && e.contains("启用前必须填写"));
        assertThat(errors).anyMatch(e -> e.startsWith("第 2 行") && e.contains("计量单位"));

        assertThat(body(importFile(file, false), 200).get("created").asInt()).isEqualTo(1);
        assertThat(catalog.findByCode(partial)).hasValueSatisfying(m -> assertThat(m.name()).isNull());
    }

    @Test
    void 不是Excel的文件给出明确提示() throws Exception {
        MockHttpServletResponse response = call(MANAGER, multipart(URL + "/import")
                .file(new MockMultipartFile("file", "a.xlsx", "application/octet-stream", "not excel".getBytes())));
        assertThat(body(response, 400).get("code").asString()).isEqualTo("platform.excel.unreadable");
    }

    private static final String URL = "/api/masterdata/materials";

    private static String newCode() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String createBody(String code) {
        return """
                {"code":"%s","name":"测试物料","groupId":"@RAW@","unit":"kg"}""".formatted(code);
    }

    private MockHttpServletResponse create(String code) throws Exception {
        return call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content(createBody(code)));
    }

    private MockHttpServletResponse importFile(byte[] file, boolean activate) throws Exception {
        return call(MANAGER, multipart(URL + "/import").param("activate", String.valueOf(activate))
                .file(new MockMultipartFile("file", "materials.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", file)));
    }

    private MockHttpServletResponse status(String action, long id) throws Exception {
        return call(MANAGER, post(URL + "/" + action).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + id + "]}"));
    }

    private MockHttpServletResponse call(RequestPostProcessor user, AbstractMockHttpServletRequestBuilder<?> request)
            throws Exception {
        return mvc.perform(request.with(user).with(xsrf()).with(groups())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    @SafeVarargs
    private static byte[] xlsx(List<String>... rows) throws Exception {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("表头");
            for (int r = 0; r < rows.length; r++) {
                Row row = sheet.createRow(r + 1);
                for (int c = 0; c < rows[r].size(); c++) {
                    row.createCell(c).setCellValue(rows[r].get(c));
                }
            }
            workbook.write(out);
            return out.toByteArray();
        }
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
