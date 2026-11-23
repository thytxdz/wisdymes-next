package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 设备台账的接口测试（2026-11-21 决策，第 1 批）：挂工位（多对多、只能挂型号能做的工序）、
 * 非生产设备、资产状态手动修改和记录、相关数据的保护。
 */
@IntegrationTest
class EquipmentApiTests {

    private static final String URL = "/api/masterdata/equipment";
    private static final String MODELS = "/api/masterdata/equipment-models";
    private static final String OPS = "/api/masterdata/operations";
    private static final String PLANT = "/api/masterdata/plant-units";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.equipment.read", () -> "masterdata.equipment.create", () -> "masterdata.equipment.edit",
            () -> "masterdata.equipment.delete", () -> "masterdata.equipment.import",
            () -> "masterdata.equipment.export",
            () -> "masterdata.equipmentModel.read", () -> "masterdata.equipmentModel.create",
            () -> "masterdata.equipmentModel.edit",
            () -> "masterdata.operation.read", () -> "masterdata.operation.create",
            () -> "masterdata.plant.read", () -> "masterdata.plant.create", () -> "masterdata.plant.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    String ocv1;
    String ocv2;
    String coat;
    long line;
    long workshop;
    long stationOcv1;
    long stationOcv2;
    long stationCoat;
    JsonNode ocvModel;

    @BeforeEach
    void setUp() throws Exception {
        ocv1 = operation("OCV1");
        ocv2 = operation("OCV2");
        coat = operation("涂布");
        long site = plant("SITE", null, null, ",\"address\":\"一号路\"");
        long area = plant("AREA", site, null, "");
        line = plant("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        workshop = plant("WORKSHOP", site, null, "");
        stationOcv1 = plant("STATION", line, workshop, ",\"operationId\":\"%s\"".formatted(ocv1));
        stationOcv2 = plant("STATION", line, workshop, ",\"operationId\":\"%s\"".formatted(ocv2));
        stationCoat = plant("STATION", line, workshop, ",\"operationId\":\"%s\"".formatted(coat));
        ocvModel = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"OCV 测试仪","operationIds":["%s","%s"],"activate":true}"""
                .formatted(code("EM"), ocv1, ocv2))), 201);
    }

    @Test
    void 挂工位_多对多_只能挂型号能做的工序() throws Exception {
        String model = ocvModel.get("id").asString();
        // 一台设备挂 OCV1、OCV2 两个工位
        JsonNode tester = body(create(model, "[%d,%d]".formatted(stationOcv1, stationOcv2), ",\"grade\":\"KEY\""), 201);
        assertThat(tester.get("stations").findValuesAsString("code")).hasSize(2);
        assertThat(tester.get("stations").get(0).get("lineCode").asString()).isNotBlank();
        assertThat(tester.get("category").asString()).isEqualTo("PRODUCTION");
        assertThat(tester.get("assetStatus").asString()).isEqualTo("COMMISSIONING");
        // 一个工位也可以挂多台设备
        body(create(model, "[%d]".formatted(stationOcv1), ""), 201);
        // 型号不做涂布，不能挂涂布工位；没选型号不能挂工位；等级要是字典里的
        assertThat(error(create(model, "[%d]".formatted(stationCoat), "")))
                .isEqualTo("masterdata.equipment.stationOperationMismatch");
        assertThat(error(create(null, "[%d]".formatted(stationOcv1), "")))
                .isEqualTo("masterdata.equipment.modelRequiredForStation");
        assertThat(error(create(model, "[]", ",\"grade\":\"NO_SUCH\""))).isEqualTo("masterdata.equipment.gradeInvalid");

        // 保护：型号上去掉 OCV2，但有设备挂着 OCV2 的工位；工位换工序
        assertThat(error(call(put(MODELS + "/" + model).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"OCV 测试仪","operationIds":["%s"],"version":%d}"""
                .formatted(ocvModel.get("code").asString(), ocv1, ocvModel.get("version").asInt())))))
                .isEqualTo("masterdata.equipmentModel.operationMounted");
        JsonNode station = body(call(get(PLANT + "/" + stationOcv2)), 200);
        assertThat(error(call(put(PLANT + "/" + stationOcv2).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","parentId":%d,"workshopId":%d,"operationId":"%s","sortOrder":0,"version":%d}"""
                .formatted(station.get("code").asString(), line, workshop, coat, station.get("version").asInt())))))
                .isEqualTo("masterdata.plant.stationHasEquipment");
    }

    @Test
    void 资产状态_手动修改记录_报废前要先卸下() throws Exception {
        String model = ocvModel.get("id").asString();
        JsonNode x = body(create(model, "[%d]".formatted(stationOcv1), ""), 201);
        String id = x.get("id").asString();
        JsonNode inUse = body(changeAsset(id, "IN_USE", "验收通过"), 200);
        assertThat(inUse.get("assetStatus").asString()).isEqualTo("IN_USE");
        JsonNode logs = body(call(get(URL + "/" + id + "/asset-logs")), 200);
        assertThat(logs.size()).isEqualTo(2);
        assertThat(logs.get(0).get("fromStatus").asString()).isEqualTo("COMMISSIONING");
        assertThat(logs.get(0).get("remark").asString()).isEqualTo("验收通过");
        assertThat(logs.get(0).get("changedBy").asString()).isEqualTo("zhangsan");

        // 还挂着工位，不能报废；卸下以后可以；报废的不能再挂
        assertThat(error(changeAsset(id, "SCRAPPED", null))).isEqualTo("masterdata.equipment.unmountFirst");
        JsonNode unmounted = body(update(inUse, "[]"), 200);
        body(changeAsset(id, "SCRAPPED", "老化"), 200);
        JsonNode scrapped = body(call(get(URL + "/" + id)), 200);
        assertThat(error(update(scrapped, "[%d]".formatted(stationOcv1)))).isEqualTo("masterdata.equipment.notMountable");
        assertThat(unmounted.get("stations").isEmpty()).isTrue();
    }

    @Test
    void 非生产设备_型号不用选工序_位置填车间() throws Exception {
        JsonNode envModel = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"除湿机","category":"ENVIRONMENT","activate":true}""".formatted(code("EM")))), 201);
        assertThat(envModel.get("status").asString()).isEqualTo("ACTIVE");
        JsonNode dryer = body(call(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"除湿机 1 号","modelId":"%s","workshopId":"%d","assetStatus":"IN_USE",
                 "assetNo":"FA-0001","serialNo":"SN123","activate":true}"""
                .formatted(code("EQ"), envModel.get("id").asString(), workshop))), 201);
        assertThat(dryer.get("category").asString()).isEqualTo("ENVIRONMENT");
        assertThat(dryer.get("workshopName").asString()).startsWith("WORKSHOP");
        assertThat(dryer.get("assetStatus").asString()).isEqualTo("IN_USE");
        JsonNode listed = body(call(get(URL)), 200);
        assertThat(listed.findValuesAsString("code")).contains(dryer.get("code").asString());
        // 生产类型号还是要选工序
        JsonNode prod = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"卷绕机"}""".formatted(code("EM")))), 201);
        assertThat(prod.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("operationIds");
    }


    @Test
    void 导入_只有编码名称必填_空单元格不改已有内容() throws Exception {
        String a = code("EQ");
        String b = code("EQ");
        String model = ocvModel.get("code").asString();
        String st1 = plantCode(stationOcv1);
        String st2 = plantCode(stationOcv2);
        // 第一次只导入编码和名称：草稿、安装调试
        JsonNode first = body(importFile(xlsx(List.of(a, "化成柜 1"), List.of(b, "化成柜 2")), false), 200);
        assertThat(first.get("created").asInt()).isEqualTo(2);
        JsonNode x = find(a);
        assertThat(x.get("status").asString()).isEqualTo("DRAFT");
        assertThat(x.get("assetStatus").asString()).isEqualTo("COMMISSIONING");

        // 第二次补型号、等级、出厂日期、工位
        JsonNode second = body(importFile(xlsx(row(a, "化成柜 1", model, "KEY", "", "", "", "2026/11/01", "", "",
                st1 + "，" + st2)), false), 200);
        assertThat(second.get("errors").isEmpty()).as(second.toString()).isTrue();
        assertThat(second.get("updated").asInt()).isEqualTo(1);
        x = find(a);
        assertThat(x.get("modelCode").asString()).isEqualTo(model);
        assertThat(x.get("grade").asString()).isEqualTo("KEY");
        assertThat(x.get("manufactureDate").asString()).isEqualTo("2026-11-01");
        assertThat(x.get("stations").size()).isEqualTo(2);

        // 第三次只改名称：其他已经维护的内容不变
        body(importFile(xlsx(List.of(a, "化成柜 1 号")), false), 200);
        x = find(a);
        assertThat(x.get("name").asString()).isEqualTo("化成柜 1 号");
        assertThat(x.get("modelCode").asString()).isEqualTo(model);
        assertThat(x.get("stations").size()).isEqualTo(2);
    }

    @Test
    void 导入_有错误整批不导入_逐行列出() throws Exception {
        String a = code("EQ");
        body(importFile(xlsx(List.of(a, "设备 A")), false), 200);
        String fresh = code("EQ");
        String model = ocvModel.get("code").asString();
        JsonNode result = body(importFile(xlsx(
                List.of(fresh, "新设备"),
                row(code("EQ"), "", "NO-SUCH-MODEL"),
                row(code("EQ"), "工位不对", model, "", "", "", "", "", "", "", plantCode(stationCoat)),
                row(a, "设备 A", "", "", "在用"),
                row(fresh, "重复", "", "", "", "", "", "2026-13-40")), false), 200);
        List<String> errors = result.get("errors").valueStream().map(JsonNode::asString).toList();
        assertThat(errors).as(errors.toString()).hasSize(6);
        assertThat(errors.get(0)).contains("第 3 行").contains("必须填写");
        assertThat(errors.get(1)).contains("NO-SUCH-MODEL");
        assertThat(String.join("\n", errors)).contains(fresh).contains("2026-13-40");
        // 一行都没写进去
        assertThat(body(call(get(URL)), 200).findValuesAsString("code")).doesNotContain(fresh);

        // 导入并启用：新设备要有型号
        JsonNode activate = body(importFile(xlsx(List.of(code("EQ"), "没型号")), true), 200);
        assertThat(activate.get("errors").get(0).asString()).contains("设备型号");
    }

    @Test
    void 导出的文件改完可以直接导回来() throws Exception {
        String model = ocvModel.get("id").asString();
        JsonNode x = body(create(model, "[%d]".formatted(stationOcv1), ",\"grade\":\"KEY\""), 201);
        String c = x.get("code").asString();
        MockHttpServletResponse exported = call(get(URL + "/export"));
        assertThat(exported.getStatus()).isEqualTo(200);
        List<String> mine = null;
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exported.getContentAsByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(2).getStringCellValue()).isEqualTo("设备型号（编码）");
            for (Row r : sheet) {
                if (r.getRowNum() > 0 && r.getCell(0).getStringCellValue().equals(c)) {
                    mine = new ArrayList<>();
                    for (int i = 0; i < 19; i++) {
                        mine.add(r.getCell(i) == null ? "" : r.getCell(i).toString());
                    }
                }
            }
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get(2)).isEqualTo(ocvModel.get("code").asString());
        assertThat(mine.get(4)).isEqualTo("安装调试");
        assertThat(mine.get(10)).isEqualTo(plantCode(stationOcv1));
        mine.set(1, "改过的名称");
        JsonNode result = body(importFile(xlsx(mine), false), 200);
        assertThat(result.get("errors").isEmpty()).as(result.toString()).isTrue();
        assertThat(result.get("updated").asInt()).isEqualTo(1);
        assertThat(find(c).get("name").asString()).isEqualTo("改过的名称");
        assertThat(find(c).get("stations").size()).isEqualTo(1);
    }

    @Test
    void 批量修改_只改选中的字段_有一台不满足整批不改() throws Exception {
        String model = ocvModel.get("id").asString();
        JsonNode a = body(create(null, "[]", ",\"grade\":\"KEY\",\"workshopId\":\"%d\"".formatted(workshop)), 201);
        JsonNode b = body(create(model, "[%d]".formatted(stationOcv1), ""), 201);
        String ids = "[\"%s\",\"%s\"]".formatted(a.get("id").asString(), b.get("id").asString());
        // 型号、等级一起改；车间没选，不动
        call(post(URL + "/batch-update").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":%s,"fields":["MODEL","GRADE"],"modelId":"%s","grade":"GENERAL"}""".formatted(ids, model)));
        JsonNode a2 = find(a.get("code").asString());
        assertThat(a2.get("modelId").asString()).isEqualTo(model);
        assertThat(a2.get("grade").asString()).isEqualTo("GENERAL");
        assertThat(a2.get("workshopId").asString()).isEqualTo(String.valueOf(workshop));
        // 选了字段但值为空 = 清空
        assertThat(call(post(URL + "/batch-update").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":%s,"fields":["GRADE"]}""".formatted(ids))).getStatus()).isEqualTo(204);
        JsonNode cleared = find(b.get("code").asString()).path("grade");
        assertThat(cleared.isNull() || cleared.isMissingNode()).as(cleared.toString()).isTrue();

        // 换成不做 OCV 的型号：b 挂着 OCV1 工位，整批不改
        JsonNode coater = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"涂布机","operationIds":["%s"],"activate":true}""".formatted(code("EM"), coat))), 201);
        assertThat(error(call(post(URL + "/batch-update").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":%s,"fields":["MODEL"],"modelId":"%s"}""".formatted(ids, coater.get("id").asString())))))
                .isEqualTo("masterdata.equipment.stationOperationMismatch");
        assertThat(find(a.get("code").asString()).get("modelId").asString()).isEqualTo(model);

        // 挂着工位的不能清空型号；启用的设备不能清空型号
        assertThat(error(call(post(URL + "/batch-update").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":%s,"fields":["MODEL"]}""".formatted(ids))))).isEqualTo("masterdata.equipment.modelRequiredForStation");
        String onlyA = "[\"%s\"]".formatted(a.get("id").asString());
        call(post(URL + "/activate").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":" + onlyA + "}"));
        assertThat(error(call(post(URL + "/batch-update").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":%s,"fields":["MODEL"]}""".formatted(onlyA))))).isEqualTo("platform.data.incompleteBatch");
    }

    // ---------- 工具 ----------

    private JsonNode find(String code) throws Exception {
        for (JsonNode x : body(call(get(URL)), 200)) {
            if (x.get("code").asString().equals(code)) {
                return x;
            }
        }
        throw new AssertionError("找不到设备 " + code);
    }

    private String plantCode(long id) throws Exception {
        return body(call(get(PLANT + "/" + id)), 200).get("code").asString();
    }

    private MockHttpServletResponse importFile(byte[] file, boolean activate) throws Exception {
        return call(multipart(URL + "/import").param("activate", String.valueOf(activate))
                .file(new MockMultipartFile("file", "equipment.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", file)));
    }

    private static List<String> row(String... cells) {
        return List.of(cells);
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

    private MockHttpServletResponse create(String model, String stations, String extra) throws Exception {
        String modelJson = model == null ? "null" : "\"" + model + "\"";
        return call(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"设备","modelId":%s,"stationIds":%s%s}"""
                .formatted(code("EQ"), modelJson, stations, extra)));
    }

    private MockHttpServletResponse update(JsonNode x, String stations) throws Exception {
        return call(put(URL + "/" + x.get("id").asString()).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","modelId":"%s","stationIds":%s,"version":%d}"""
                .formatted(x.get("code").asString(), x.get("name").asString(), x.get("modelId").asString(), stations,
                        x.get("version").asInt())));
    }

    private MockHttpServletResponse changeAsset(String id, String status, String remark) throws Exception {
        String remarkJson = remark == null ? "" : ",\"remark\":\"" + remark + "\"";
        return call(post(URL + "/" + id + "/asset-status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"assetStatus\":\"" + status + "\"" + remarkJson + "}"));
    }

    private String operation(String name) throws Exception {
        return body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"%s"},"polarity":"NONE","activate":true}""".formatted(code("OP"), name))),
                201).get("id").asString();
    }

    private long plant(String kind, Long parent, Long workshopId, String extra) throws Exception {
        String c = code(kind.substring(0, 2));
        return body(call(post(PLANT).contentType(MediaType.APPLICATION_JSON).content("""
                {"kind":"%s","code":"%s","name":"%s-%s","parentId":%s,"workshopId":%s%s,"activate":true}"""
                .formatted(kind, c, kind, c, parent, workshopId, extra))), 201).get("id").asLong();
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
