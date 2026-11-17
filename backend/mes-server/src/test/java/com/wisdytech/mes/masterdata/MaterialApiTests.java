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
                {"code":"%s","name":" 正极材料 NCM811 ","spec":"25kg/袋","type":"RAW","unit":"kg","ext":{"supplierGrade":"A"}}
                """.formatted(code))), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("name").asString()).isEqualTo("正极材料 NCM811");
        assertThat(created.get("status").asString()).isEqualTo("DRAFT");
        assertThat(created.get("version").asInt()).isZero();
        assertThat(created.get("updatedBy").asString()).isEqualTo("zhangsan");
        assertThat(created.get("ext").get("supplierGrade").asString()).isEqualTo("A");

        JsonNode page = body(call(VIEWER, get(URL).param("keyword", code)), 200);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("code").asString()).isEqualTo(code);

        // 草稿可以改编码
        String newCode = newCode();
        JsonNode updated = body(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"正极材料","type":"RAW","unit":"kg","version":0}
                """.formatted(newCode))), 200);
        assertThat(updated.get("version").asInt()).isEqualTo(1);
        assertThat(updated.get("code").asString()).isEqualTo(newCode);
        assertThat(updated.get("spec").isNull()).isTrue();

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
                        {"code":"%s","name":"改编码","type":"RAW","unit":"kg","version":1}""".formatted(newCode())));
        assertThat(body(renaming, 400).get("code").asString()).isEqualTo("platform.status.codeLocked");

        assertThat(status("deactivate", id).getStatus()).isEqualTo(204);
        assertThat(catalog.findByCode(code).orElseThrow().status().name()).isEqualTo("INACTIVE");
        assertThat(status("activate", id).getStatus()).isEqualTo(204);
        assertThat(catalog.findByCode(code).orElseThrow().isReferenceable()).isTrue();
    }

    @Test
    void 保存并启用_直接是启用状态() throws Exception {
        JsonNode created = body(call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"直接启用","type":"RAW","unit":"kg","activate":true}""".formatted(newCode()))), 201);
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
                {"code":"%s","name":"%s","type":"RAW","unit":"kg","version":0}""";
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
                        {"code":"含 空格","name":"","type":"RAW","unit":"kg"}"""));
        JsonNode error = body(response, 400);
        assertThat(error.get("code").asString()).isEqualTo("platform.request.invalid");
        assertThat(error.get("fieldErrors").findValuesAsString("field")).containsExactlyInAnyOrder("code", "name");
        assertThat(error.get("fieldErrors").findValuesAsString("message"))
                .contains("只能包含字母、数字、点、横线和下划线");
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
        assertThat(info.type()).isEqualTo("RAW");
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
            assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).isEqualTo("原材料");
            assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).isEqualTo("启用");
        }

        String added = newCode();
        byte[] file = xlsx(
                List.of(existing, "改过的名称", "", "成品", "pcs", "", "停用"),
                List.of(added, "新物料", "规格A", "Packaging", "pcs", "英文类型名也认", ""));
        JsonNode result = body(importFile(file, true), 200);
        assertThat(result.get("errors").isEmpty()).isTrue();
        assertThat(result.get("created").asInt()).isEqualTo(1);
        assertThat(result.get("updated").asInt()).isEqualTo(1);

        MaterialInfo changed = catalog.findByCode(existing).orElseThrow();
        assertThat(changed.name()).isEqualTo("改过的名称");
        assertThat(changed.type()).isEqualTo("FINISHED");
        // 状态列导入时忽略：已有物料的状态不变，新物料按"导入后直接启用"处理
        assertThat(changed.status().name()).isEqualTo("ACTIVE");
        MaterialInfo created = catalog.findByCode(added).orElseThrow();
        assertThat(created.type()).isEqualTo("PACKAGING");
        assertThat(created.status().name()).isEqualTo("ACTIVE");
    }

    @Test
    void 导入有错误时整批不导入_并指出每一行的问题() throws Exception {
        String good = newCode();
        String duplicated = newCode();
        byte[] file = xlsx(
                List.of(good, "正常的行", "", "RAW", "kg", "", ""),
                List.of(duplicated, "", "", "不存在的类型", "kg", "", ""),
                List.of(duplicated, "重复", "", "RAW", "kg", "", ""));
        JsonNode result = body(importFile(file, false), 200);
        assertThat(result.get("created").asInt()).isZero();
        List<String> errors = result.get("errors").valueStream().map(JsonNode::asString).toList();
        assertThat(errors).anyMatch(e -> e.startsWith("第 3 行") && e.contains("物料类型") && e.contains("不存在的类型"));
        assertThat(errors).anyMatch(e -> e.startsWith("第 3 行") && e.contains("物料名称"));
        assertThat(errors).anyMatch(e -> e.startsWith("第 4 行") && e.contains("重复"));
        assertThat(catalog.findByCode(good)).isEmpty();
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
                {"code":"%s","name":"测试物料","type":"RAW","unit":"kg"}""".formatted(code);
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
        return mvc.perform(request.with(user).with(xsrf())).andReturn().getResponse();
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
}
