package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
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

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 工序和工序参数的接口测试（2026-11-19 决策）：参数分 4 类随工序保存、只对某类参数有意义的字段不保存、
 * 启用后参数的身份不能改、工位选工序、Excel 导入。
 */
@IntegrationTest
class OperationApiTests {

    private static final String URL = "/api/masterdata/operations";
    private static final String PLANT = "/api/masterdata/plant-units";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.operation.read", () -> "masterdata.operation.create", () -> "masterdata.operation.edit",
            () -> "masterdata.operation.delete", () -> "masterdata.operation.import", () -> "masterdata.operation.export",
            () -> "masterdata.plant.read", () -> "masterdata.plant.create", () -> "masterdata.plant.edit",
            () -> "masterdata.plant.delete");
    private static final RequestPostProcessor PLANT_ONLY = user("lisi").authorities(() -> "masterdata.plant.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Test
    void 参数分三类随工序保存_只对某类参数有意义的字段不保存() throws Exception {
        String code = newCode();
        JsonNode created = body(create("""
                {"code":"%s","names":{"zh-CN":"正极涂布","en-US":"Cathode coating"},"polarity":"CATHODE",
                 "reportPoint":true,"params":[
                  {"paramType":"PRODUCT","code":"AREAL_AVG","names":{"zh-CN":"平均面密度"},"dataType":"NUMBER",
                   "unit":"G_M2","decimals":2,"judge":true,"spc":true,"source":"MANUAL","special":true},
                  {"paramType":"PRODUCT","code":"AREAL_ONLINE","names":{"zh-CN":"在线面密度"},
                   "dataType":"NUMBER","unit":"G_M2","collectMode":"SAMPLED","judge":true,"spc":true},
                  {"paramType":"SETTING","code":"OVEN_T_SET","names":{"zh-CN":"烘箱设定温度"},
                   "dataType":"NUMBER","unit":"DEG_C","collectMode":"SAMPLED","source":"MANUAL","special":true,"required":true},
                  {"paramType":"PROCESS","code":"OVEN_T","names":{"zh-CN":"烘箱温度"},"dataType":"NUMBER",
                   "unit":"DEG_C","settingCode":"OVEN_T_SET","judge":true,"spc":true,"special":true},
                  {"paramType":"PROCESS","code":"OPERATOR_NOTE","names":{"zh-CN":"备注"},"dataType":"TEXT",
                   "unit":"DEG_C","decimals":2,"collectMode":"PER_UNIT"}
                 ],"activate":true}""".formatted(code)), 201);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(created.get("polarity").asString()).isEqualTo("CATHODE");
        assertThat(created.get("reportPoint").asBoolean()).isTrue();
        assertThat(created.get("codingPoint").asBoolean()).isFalse();
        assertThat(created.get("paramCounts").get("PROCESS").asInt()).isEqualTo(2);

        // 产品特性默认按产品采集，可以判定、做 SPC
        JsonNode result = param(created, "AREAL_AVG");
        assertThat(result.get("judge").asBoolean()).isTrue();
        assertThat(result.get("spc").asBoolean()).isTrue();
        assertThat(result.get("source").asString()).isEqualTo("MANUAL");
        assertThat(result.get("collectMode").asString()).isEqualTo("PER_UNIT");
        assertThat(result.get("special").asBoolean()).isTrue();
        // 连续测的产品特性（在线面密度）不参与判定
        JsonNode online = param(created, "AREAL_ONLINE");
        assertThat(online.get("judge").asBoolean()).isFalse();
        assertThat(online.get("spc").asBoolean()).isFalse();
        // 过程特性默认按时间采样，不判定；数据来源默认设备采集
        JsonNode oven = param(created, "OVEN_T");
        assertThat(oven.get("settingCode").asString()).isEqualTo("OVEN_T_SET");
        assertThat(oven.get("collectMode").asString()).isEqualTo("SAMPLED");
        assertThat(oven.get("source").asString()).isEqualTo("EQUIPMENT");
        assertThat(oven.get("judge").asBoolean()).isFalse();
        assertThat(oven.get("special").asBoolean()).isTrue();
        // 设备设定没有采集方式、数据来源、特殊特性、必采
        JsonNode setting = param(created, "OVEN_T_SET");
        assertThat(setting.get("collectMode").isNull()).isTrue();
        assertThat(setting.get("source").isNull()).isTrue();
        assertThat(setting.get("special").asBoolean()).isFalse();
        assertThat(setting.get("required").asBoolean()).isFalse();
        // 文本没有单位和小数位
        JsonNode note = param(created, "OPERATOR_NOTE");
        assertThat(note.get("unit").isNull()).isTrue();
        assertThat(note.get("decimals").isNull()).isTrue();
        assertThat(note.get("collectMode").asString()).isEqualTo("PER_UNIT");

        // 列表只带每类参数的个数
        JsonNode listed = find(body(call(MANAGER, get(URL)), 200), created.get("id").asString());
        assertThat(listed.get("params").isEmpty()).isTrue();
        assertThat(listed.get("paramCounts").get("PRODUCT").asInt()).isEqualTo(2);
    }

    @Test
    void 参数编码不能重复_要有名称_单位要是字典里的_设定参数要存在() throws Exception {
        assertThat(error(create(withParams("""
                {"paramType":"PRODUCT","code":"P1","names":{"zh-CN":"a"},"dataType":"NUMBER"},
                {"paramType":"SETTING","code":"P1","names":{"zh-CN":"b"},"dataType":"NUMBER"}"""))))
                .isEqualTo("masterdata.operation.paramCodeDuplicated");
        assertThat(error(create(withParams("""
                {"paramType":"PRODUCT","code":"P1","names":{"zh-CN":" "},"dataType":"NUMBER"}"""))))
                .isEqualTo("masterdata.operation.paramNameRequired");
        assertThat(error(create(withParams("""
                {"paramType":"PRODUCT","code":"P1","names":{"zh-CN":"a"},"dataType":"NUMBER","unit":"NO_SUCH"}"""))))
                .isEqualTo("masterdata.operation.paramUnitInvalid");
        assertThat(error(create(withParams("""
                {"paramType":"PROCESS","code":"P1","names":{"zh-CN":"a"},"dataType":"NUMBER","settingCode":"X"}"""))))
                .isEqualTo("masterdata.operation.paramSettingNotFound");
    }

    @Test
    void 启用前必须有名称_启用后编码和参数的身份不能改_但可以加参数和改名称() throws Exception {
        JsonNode draft = body(create("{\"code\":\"%s\",\"names\":{}}".formatted(newCode())), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("names");
        assertThat(error(status("activate", draft.get("id").asString()))).isEqualTo("platform.data.incompleteBatch");

        String code = newCode();
        JsonNode active = body(create("""
                {"code":"%s","names":{"zh-CN":"辊压"},"params":[
                 {"paramType":"PRODUCT","code":"THICK","names":{"zh-CN":"厚度"},"dataType":"NUMBER","unit":"UM"}
                ],"activate":true}""".formatted(code)), 201);
        String id = active.get("id").asString();
        String paramId = param(active, "THICK").get("id").asString();

        // 改数据类型不行
        assertThat(error(update(id, code, 0, """
                {"id":"%s","paramType":"PRODUCT","code":"THICK","names":{"zh-CN":"厚度"},"dataType":"TEXT"}"""
                .formatted(paramId)))).isEqualTo("masterdata.operation.paramLocked");
        // 改名称、加参数可以
        JsonNode changed = body(update(id, code, 0, """
                {"id":"%s","paramType":"PRODUCT","code":"THICK","names":{"zh-CN":"极片厚度"},"dataType":"NUMBER","unit":"UM"},
                {"paramType":"SETTING","code":"GAP","names":{"zh-CN":"辊缝"},"dataType":"NUMBER","unit":"UM"}"""
                .formatted(paramId)), 200);
        assertThat(param(changed, "THICK").get("id").asString()).isEqualTo(paramId);
        assertThat(param(changed, "THICK").get("names").get("zh-CN").asString()).isEqualTo("极片厚度");
        assertThat(changed.get("params").size()).isEqualTo(2);
        // 编码不能改
        assertThat(error(update(id, newCode(), 1, ""))).isEqualTo("platform.status.codeLocked");
    }

    @Test
    void 工位选工序_工序被启用的工位用着不能停用_有工位引用不能删除_工段有工序不能删除() throws Exception {
        long site = plantId("SITE", null, null, "");
        long area = plantId("AREA", site, null, "");
        long line = plantId("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        long shop = plantId("WORKSHOP", site, null, "");
        String draftOp = body(create("{\"code\":\"%s\",\"names\":{\"zh-CN\":\"卷绕\"},\"areaId\":\"%d\"}"
                .formatted(newCode(), area)), 201).get("id").asString();

        // 启用的工位只能选启用的工序
        MockHttpServletResponse activeStation = plant("STATION", line, shop,
                ",\"operationId\":\"%s\",\"activate\":true".formatted(draftOp));
        assertThat(error(activeStation)).isEqualTo("masterdata.plant.parentNotActive");
        for (long node : new long[] {site, area, line, shop}) {
            assertThat(call(MANAGER, post(PLANT + "/activate").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"ids\":[" + node + "]}")).getStatus()).isEqualTo(204);
        }
        assertThat(error(plant("STATION", line, shop, ",\"operationId\":\"%s\",\"activate\":true".formatted(draftOp))))
                .isEqualTo("masterdata.plant.operationNotActive");
        assertThat(status("activate", draftOp).getStatus()).isEqualTo(204);
        JsonNode station = body(plant("STATION", line, shop,
                ",\"operationId\":\"%s\",\"activate\":true".formatted(draftOp)), 201);
        assertThat(station.get("operationId").asString()).isEqualTo(draftOp);

        // 工序详情里能看到做它的工位；有工厂结构权限就能取工序选项
        JsonNode detail = body(call(MANAGER, get(URL + "/" + draftOp)), 200);
        assertThat(detail.get("stations").get(0).get("code").asString()).isEqualTo(station.get("code").asString());
        assertThat(body(call(PLANT_ONLY, get(URL + "/options")), 200).findValuesAsString("id")).contains(draftOp);
        assertThat(call(PLANT_ONLY, get(URL)).getStatus()).isEqualTo(403);

        assertThat(error(status("deactivate", draftOp))).isEqualTo("masterdata.operation.usedByActiveStation");
        assertThat(error(call(MANAGER, post(PLANT + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + area + "]}")))).isEqualTo("masterdata.plant.hasActiveChildren");

        // 草稿工序被草稿工位引用时也不能删除
        String other = body(create("{\"code\":\"%s\",\"names\":{\"zh-CN\":\"叠片\"},\"areaId\":\"%d\"}"
                .formatted(newCode(), area)), 201).get("id").asString();
        body(plant("STATION", line, shop, ",\"operationId\":\"%s\"".formatted(other)), 201);
        assertThat(error(call(MANAGER, delete(URL + "/" + other)))).isEqualTo("masterdata.operation.inUse");

        // 工段下面有工序时不能删除
        long otherArea = plantId("AREA", site, null, "");
        body(create("{\"code\":\"%s\",\"areaId\":\"%d\",\"names\":{}}".formatted(newCode(), otherArea)), 201);
        assertThat(error(call(MANAGER, delete(PLANT + "/" + otherArea)))).isEqualTo("masterdata.plant.areaHasOperations");
    }

    @Test
    void 用Excel导入工序和参数_名称写到当前语言_字典字段填名称或编码都行() throws Exception {
        String a = newCode();
        String b = newCode();
        JsonNode result = body(call(MANAGER, multipart(URL + "/import").param("activate", "true")
                .file(file(xlsx(List.of(a, "注液", "", "不区分", "是", "否", "10", ""),
                        List.of(b, "化成", "", "NONE", "", "是", "20", "首次充电"))))), 200);
        assertThat(result.get("errors").isEmpty()).as(result.toString()).isTrue();
        assertThat(result.get("created").asInt()).isEqualTo(2);

        JsonNode params = body(call(MANAGER, multipart(URL + "/params/import")
                .file(file(xlsx(
                        List.of(a, "产品特性", "INJ_WEIGHT", "注液量", "数值", "g", "2", "是", "是", "", "人工录入", "", "", "是", ""),
                        List.of(a, "PROCESS", "VACUUM", "真空度", "NUMBER", "kPa", "", "", "", "", "",
                                "SAMPLED", "", "", ""))))), 200);
        assertThat(params.get("errors").isEmpty()).as(params.toString()).isTrue();
        assertThat(params.get("created").asInt()).isEqualTo(2);

        JsonNode operation = find(body(call(MANAGER, get(URL)), 200), null, a);
        JsonNode detail = body(call(MANAGER, get(URL + "/" + operation.get("id").asString())), 200);
        assertThat(detail.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(detail.get("reportPoint").asBoolean()).isTrue();
        JsonNode weight = param(detail, "INJ_WEIGHT");
        assertThat(weight.get("unit").asString()).isEqualTo("G");
        assertThat(weight.get("judge").asBoolean()).isTrue();
        assertThat(weight.get("source").asString()).isEqualTo("MANUAL");
        assertThat(weight.get("special").asBoolean()).isTrue();
        assertThat(param(detail, "VACUUM").get("collectMode").asString()).isEqualTo("SAMPLED");

        // 错误的行逐行报出来，整批不导入
        JsonNode bad = body(call(MANAGER, multipart(URL + "/params/import")
                .file(file(xlsx(List.of("NO_SUCH_OP", "产品特性", "X", "x", "数值", "", "", "", "", "", "", "", "", ""),
                        List.of(a, "不存在的类型", "Y", "y", "数值", "", "", "", "", "", "", "", "", ""))))), 200);
        assertThat(bad.get("errors").size()).isEqualTo(2);

        // 导出的参数文件能读出来
        MockHttpServletResponse exported = call(MANAGER, get(URL + "/params/export"));
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exported.getContentAsByteArray()))) {
            assertThat(workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("工序编码");
        }
    }

    // ---------- 工具 ----------

    private static String newCode() {
        return "OP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String withParams(String params) {
        return "{\"code\":\"%s\",\"names\":{\"zh-CN\":\"x\"},\"params\":[%s]}".formatted(newCode(), params);
    }

    private MockHttpServletResponse create(String body) throws Exception {
        return call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private MockHttpServletResponse update(String id, String code, int version, String params) throws Exception {
        return call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"辊压"},"sortOrder":0,"params":[%s],"version":%d}"""
                .formatted(code, params, version)));
    }

    private MockHttpServletResponse status(String action, String id) throws Exception {
        return call(MANAGER, post(URL + "/" + action).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + id + "\"]}"));
    }

    private MockHttpServletResponse plant(String kind, Long parentId, Long workshopId, String extra) throws Exception {
        String code = "PL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return call(MANAGER, post(PLANT).contentType(MediaType.APPLICATION_JSON).content("""
                {"kind":"%s","code":"%s","name":"%s","parentId":%s,"workshopId":%s%s}"""
                .formatted(kind, code, kind + "-" + code, parentId, workshopId, extra)));
    }

    private long plantId(String kind, Long parentId, Long workshopId, String extra) throws Exception {
        return body(plant(kind, parentId, workshopId, extra), 201).get("id").asLong();
    }

    private static JsonNode param(JsonNode operation, String code) {
        for (JsonNode p : operation.get("params")) {
            if (p.get("code").asString().equals(code)) {
                return p;
            }
        }
        throw new AssertionError("没有参数 " + code);
    }

    private static JsonNode find(JsonNode all, String id) {
        return find(all, id, null);
    }

    private static JsonNode find(JsonNode all, String id, String code) {
        for (JsonNode node : all) {
            if (node.get("id").asString().equals(id) || node.get("code").asString().equals(code)) {
                return node;
            }
        }
        throw new AssertionError("没有找到 " + id + " / " + code);
    }

    private static MockMultipartFile file(byte[] content) {
        return new MockMultipartFile("file", "operations.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content);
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

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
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
