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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 设备型号、工艺标准、配方的接口测试（2026-11-21 决策）：工艺标准只放产品参数、判定参数启用前要有上下限、
 * 启用后不能改只能升版；参数配方的设定值和范围；匀浆配方按目标固含量算加入量；化成工步按类型清字段和检查。
 */
@IntegrationTest
class ProcessApiTests {

    private static final String MODELS = "/api/masterdata/equipment-models";
    private static final String STANDARDS = "/api/masterdata/process-standards";
    private static final String RECIPES = "/api/masterdata/recipes";
    private static final String OPS = "/api/masterdata/operations";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final String SUPPLIERS = "/api/masterdata/suppliers";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.equipmentModel.read", () -> "masterdata.equipmentModel.create",
            () -> "masterdata.equipmentModel.edit", () -> "masterdata.equipmentModel.delete",
            () -> "masterdata.processStandard.read", () -> "masterdata.processStandard.create",
            () -> "masterdata.processStandard.edit", () -> "masterdata.processStandard.delete",
            () -> "masterdata.recipe.read", () -> "masterdata.recipe.create", () -> "masterdata.recipe.edit",
            () -> "masterdata.recipe.delete",
            () -> "masterdata.operation.read", () -> "masterdata.operation.create", () -> "masterdata.operation.edit",
            () -> "masterdata.operation.delete",
            () -> "masterdata.material.read", () -> "masterdata.material.create", () -> "masterdata.material.delete",
            () -> "masterdata.supplier.read", () -> "masterdata.supplier.create");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    /** 涂布：产品特性 厚度（判定）、外观（是否，判定）、在线面密度（连续测）；设备设定 烘箱温度、程序名；过程特性 烘箱实际温度 */
    String coating;
    Map<String, String> param = new HashMap<>();
    String cathode;

    @BeforeEach
    void setUp() throws Exception {
        JsonNode op = body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"正极涂布"},"polarity":"CATHODE","activate":true,"params":[
                  {"paramType":"PRODUCT","code":"THK","names":{"zh-CN":"厚度"},"dataType":"NUMBER","judge":true,"source":"EQUIPMENT"},
                  {"paramType":"PRODUCT","code":"LOOK","names":{"zh-CN":"外观"},"dataType":"BOOLEAN","judge":true,"source":"MANUAL"},
                  {"paramType":"PRODUCT","code":"AREAL","names":{"zh-CN":"在线面密度"},"dataType":"NUMBER","collectMode":"SAMPLED"},
                  {"paramType":"SETTING","code":"OVEN_SET","names":{"zh-CN":"烘箱温度设定"},"dataType":"NUMBER"},
                  {"paramType":"SETTING","code":"PROGRAM","names":{"zh-CN":"程序名"},"dataType":"TEXT"},
                  {"paramType":"PROCESS","code":"OVEN_PV","names":{"zh-CN":"烘箱实际温度"},"dataType":"NUMBER","settingCode":"OVEN_SET"}]}"""
                .formatted(code("OP")))), 201);
        coating = op.get("id").asString();
        op.get("params").forEach(p -> param.put(p.get("code").asString(), p.get("id").asString()));
        cathode = product("正极卷");
    }

    @Test
    void 设备型号_厂家是设备供应商_可以做多道工序_被配方用到的工序不能去掉() throws Exception {
        JsonNode draft = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s"}""".formatted(code("EM")))), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList())
                .containsExactly("name", "operationIds");
        assertThat(error(call(post(MODELS + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + draft.get("id").asString() + "\"]}")))).isEqualTo("platform.data.incompleteBatch");

        // 厂家：类型里要有"设备"，要是启用的
        String materialSupplier = supplier("MATERIAL", true);
        String draftSupplier = supplier("EQUIPMENT", false);
        String vendor = supplier("EQUIPMENT", true);
        assertThat(error(createModel("厂家不对", materialSupplier, coating))).isEqualTo("masterdata.equipmentModel.supplierNotEquipment");
        assertThat(error(createModel("厂家没启用", draftSupplier, coating))).isEqualTo("masterdata.equipmentModel.supplierNotActive");

        // 一个型号做多道工序：OCV1、OCV2 用同一个型号
        String ocv1 = plainOperation("OCV1");
        String ocv2 = plainOperation("OCV2");
        JsonNode ocvModel = body(createModel("OCV 测试仪", vendor, ocv1, ocv2), 201);
        assertThat(ocvModel.get("supplierId").asString()).isEqualTo(vendor);
        assertThat(ocvModel.get("operations").findValuesAsString("id")).containsExactly(ocv1, ocv2);
        String cell = product("电芯");
        String modelId = ocvModel.get("id").asString();
        body(createRecipeFor(cell, ocv1, "PARAMETER", modelId, "A01", "", false), 201);
        body(createRecipeFor(cell, ocv2, "PARAMETER", modelId, "A01", "", false), 201);
        // 型号不做的工序不能用它建配方
        assertThat(error(createRecipeFor(cell, coating, "PARAMETER", modelId, "A01", "", false)))
                .isEqualTo("masterdata.recipe.modelOperationMismatch");
        // 配方的表单选项里，型号带着它能做的所有工序和厂家名称
        JsonNode options = body(call(get(RECIPES + "/form-options")), 200);
        JsonNode option = find(options.get("models"), modelId);
        assertThat(option.get("operationIds").size()).isEqualTo(2);
        assertThat(option.get("supplierName").asString()).startsWith("设备厂");

        // OCV2 已经有配方了，不能从型号上去掉；加一道工序可以
        String ocv3 = plainOperation("OCV3");
        assertThat(error(updateModel(ocvModel, vendor, ocv1))).isEqualTo("masterdata.equipmentModel.operationLocked");
        JsonNode updated = body(updateModel(ocvModel, vendor, ocv1, ocv2, ocv3), 200);
        assertThat(updated.get("operations").size()).isEqualTo(3);

        // 草稿型号被草稿配方用了，也不能删
        JsonNode draftModel = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"涂布机 C","operationIds":["%s"]}""".formatted(code("EM"), coating))), 201);
        body(createRecipe("PARAMETER", draftModel.get("id").asString(), "A01", settingParams("120"), false), 201);
        assertThat(error(call(delete(MODELS + "/" + draftModel.get("id").asString()))))
                .isEqualTo("masterdata.equipmentModel.usedByRecipe");
    }

    private MockHttpServletResponse createModel(String name, String supplier, String... operations) throws Exception {
        return call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","supplierId":"%s","operationIds":[%s],"activate":true}"""
                .formatted(code("EM"), name, supplier, ids(operations))));
    }

    private MockHttpServletResponse updateModel(JsonNode model, String supplier, String... operations) throws Exception {
        return call(put(MODELS + "/" + model.get("id").asString()).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","supplierId":"%s","operationIds":[%s],"version":%d}"""
                .formatted(model.get("code").asString(), model.get("name").asString(), supplier, ids(operations),
                        model.get("version").asInt())));
    }

    private static String ids(String... ids) {
        return String.join(",", java.util.Arrays.stream(ids).map(id -> "\"" + id + "\"").toList());
    }

    private String plainOperation(String name) throws Exception {
        return body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"%s"},"polarity":"NONE","activate":true}""".formatted(code("OP"), name))),
                201).get("id").asString();
    }

    private String supplier(String type, boolean activate) throws Exception {
        return body(call(post(SUPPLIERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"设备厂 %s","supplierTypes":["%s"],"activate":%s}"""
                .formatted(code("S"), type, type, activate))), 201).get("id").asString();
    }

    @Test
    void 工艺标准_只放产品参数_判定参数要有上下限_启用后只能升版() throws Exception {
        // 设备参数不能放工艺标准
        assertThat(error(createStandard(cathode, "A01", item("OVEN_SET", "", "120", ""), false)))
                .isEqualTo("masterdata.processStandard.paramNotAllowed");
        assertThat(error(createStandard(cathode, "A01", item("THK", "110", "100", "120"), false)))
                .isEqualTo("masterdata.process.rangeInvalid");

        // 只填了在线面密度：涂布的判定参数（厚度、外观）还没有上下限，不能启用
        JsonNode draft = body(createStandard(cathode, "A01", item("AREAL", "18", "18.5", "19") + ","
                + "{\"paramId\":\"%s\"}".formatted(param.get("THK")), false), 201);
        assertThat(draft.get("items").size()).as("什么都没填的行不保存").isEqualTo(1);
        assertThat(draft.get("operationCount").asInt()).isEqualTo(1);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("judgeLimits");
        String id = draft.get("id").asString();
        assertThat(error(activate(STANDARDS, id))).isEqualTo("platform.data.incompleteBatch");

        // 是否参数的期望值只能是 true / false；数值参数的期望值清掉
        String items = item("AREAL", "18", "18.5", "19") + "," + item("THK", "100", "110", "120") + ","
                + "{\"paramId\":\"%s\",\"targetText\":\"yes\"}".formatted(param.get("LOOK"));
        assertThat(error(updateStandard(draft, items))).isEqualTo("masterdata.process.booleanInvalid");
        items = items.replace("\"yes\"", "\"true\"");
        JsonNode updated = body(updateStandard(draft, items), 200);
        assertThat(updated.get("missing").isEmpty()).isTrue();
        assertThat(updated.get("items").get(1).get("target").decimalValue()).isEqualByComparingTo("110");
        assertThat(activate(STANDARDS, id).getStatus()).isEqualTo(204);

        // 启用后不能改，只能复制出新版本；也可以复制给别的产品
        JsonNode active = body(call(get(STANDARDS + "/" + id)), 200);
        assertThat(active.get("current").asBoolean()).isTrue();
        assertThat(error(updateStandard(active, items))).isEqualTo("masterdata.process.notEditable");
        JsonNode next = body(call(post(STANDARDS + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"A02\"}")), 201);
        assertThat(next.get("status").asString()).isEqualTo("DRAFT");
        assertThat(next.get("items").size()).isEqualTo(3);
        assertThat(next.get("effectiveDate").asString()).isEqualTo(LocalDate.now().toString());
        String anode = product("负极卷");
        JsonNode copied = body(call(post(STANDARDS + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"materialId\":\"%s\",\"revision\":\"A01\"}".formatted(anode))), 201);
        assertThat(copied.get("materialId").asString()).isEqualTo(anode);
        assertThat(error(call(post(STANDARDS + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"A02\"}")))).isEqualTo("masterdata.process.revisionDuplicated");
        assertThat(error(call(delete(STANDARDS + "/" + id)))).isEqualTo("platform.status.deleteNotDraft");
        assertThat(call(delete(STANDARDS + "/" + next.get("id").asString())).getStatus()).isEqualTo(204);

        // 被工艺标准用到的参数不能从工序上删掉；被用到的产品不能删
        JsonNode op = body(call(get(OPS + "/" + coating)), 200);
        assertThat(error(call(put(OPS + "/" + coating).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"正极涂布"},"polarity":"CATHODE","sortOrder":0,"params":[],"version":%d}"""
                .formatted(op.get("code").asString(), op.get("version").asInt())))))
                .isEqualTo("masterdata.operation.paramInUse");
    }

    @Test
    void 参数配方_设定值和范围_过程参数只有范围_启用前要有设定值() throws Exception {
        String model = model("涂布机 B");
        // 产品参数不能放配方
        assertThat(error(createRecipe("PARAMETER", model, "A01", """
                {"paramId":"%s","lowerLimit":100}""".formatted(param.get("THK")), false)))
                .isEqualTo("masterdata.recipe.paramNotAllowed");

        // 设定参数：设定值 + 范围（下发还是校验看设备调哪个接口，配方里不存）；过程参数：只留范围（填了设定值也清掉）
        JsonNode draft = body(createRecipe("PARAMETER", model, "A01", """
                {"paramId":"%s","target":120,"lowerLimit":118,"upperLimit":122},
                {"paramId":"%s","remark":"人工在设备上选"},
                {"paramId":"%s","target":120,"lowerLimit":115,"upperLimit":125}"""
                .formatted(param.get("OVEN_SET"), param.get("PROGRAM"), param.get("OVEN_PV")), false), 201);
        JsonNode params = draft.get("params");
        assertThat(params.get(0).has("mode")).isFalse();
        assertThat(params.get(1).get("remark").asString()).isEqualTo("人工在设备上选");
        assertThat(params.get(2).get("target").isNull()).isTrue();
        assertThat(params.get(2).get("lowerLimit").decimalValue()).isEqualByComparingTo("115");
        // 程序名（文本设定参数）还没填设定值
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("settingTarget");

        JsonNode fixed = body(call(put(RECIPES + "/" + draft.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"equipmentModelId":"%s","revision":"A01","effectiveDate":"%s","params":[
                          {"paramId":"%s","target":120,"lowerLimit":118,"upperLimit":122},
                          {"paramId":"%s","targetText":"NCM-120"}],"version":%d}"""
                        .formatted(model, LocalDate.now(), param.get("OVEN_SET"), param.get("PROGRAM"),
                                draft.get("version").asInt()))), 200);
        assertThat(fixed.get("missing").isEmpty()).isTrue();

        // 数值设定参数可以只填范围（作业指导书写"≥ 115"）；设定值和范围都不填才算缺
        JsonNode rangeOnly = body(call(put(RECIPES + "/" + fixed.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"equipmentModelId":"%s","revision":"A01","effectiveDate":"%s","params":[
                          {"paramId":"%s","lowerLimit":115},
                          {"paramId":"%s","targetText":"NCM-120"}],"version":%d}"""
                        .formatted(model, LocalDate.now(), param.get("OVEN_SET"), param.get("PROGRAM"),
                                fixed.get("version").asInt()))), 200);
        assertThat(rangeOnly.get("params").get(0).get("target").isNull()).isTrue();
        assertThat(rangeOnly.get("missing").isEmpty()).isTrue();
        JsonNode empty = body(call(put(RECIPES + "/" + fixed.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"equipmentModelId":"%s","revision":"A01","effectiveDate":"%s","params":[
                          {"paramId":"%s","remark":"还没定"},
                          {"paramId":"%s","targetText":"NCM-120"}],"version":%d}"""
                        .formatted(model, LocalDate.now(), param.get("OVEN_SET"), param.get("PROGRAM"),
                                rangeOnly.get("version").asInt()))), 200);
        assertThat(empty.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("settingTarget");
        fixed = body(call(put(RECIPES + "/" + fixed.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"equipmentModelId":"%s","revision":"A01","effectiveDate":"%s","params":[
                          {"paramId":"%s","target":120,"lowerLimit":118,"upperLimit":122},
                          {"paramId":"%s","targetText":"NCM-120"}],"version":%d}"""
                        .formatted(model, LocalDate.now(), param.get("OVEN_SET"), param.get("PROGRAM"),
                                empty.get("version").asInt()))), 200);
        assertThat(activate(RECIPES, fixed.get("id").asString()).getStatus()).isEqualTo(204);
        assertThat(body(call(get(RECIPES + "/" + fixed.get("id").asString())), 200).get("current").asBoolean()).isTrue();

        // 同一产品 + 工序 + 型号的各版本类型要一样；通用（不选型号）的是另一组
        assertThat(error(createRecipe("FORMATION", model, "A02", "", false))).isEqualTo("masterdata.recipe.typeConflict");
        assertThat(createRecipe("FORMATION", null, "A01", "", false).getStatus()).isEqualTo(201);
    }

    @Test
    void 匀浆配方_按目标固含量算加入量_投料比例合计100() throws Exception {
        String pvdf = material("PVDF");
        String nmp = material("NMP");
        String ncm = material("NCM811");
        String sp = material("导电炭黑");
        String glue = product("PVDF 胶液");

        // 制胶：PVDF 100%，目标固含量 8% → PVDF 加 8%，NMP 92%
        JsonNode glueRecipe = body(createMixing(glue, "8", """
                {"materialId":"%s","kind":"BINDER","dryRatio":100},
                {"materialId":"%s","kind":"SOLVENT","dryRatio":50}""".formatted(pvdf, nmp), "", false), 201);
        JsonNode mats = glueRecipe.get("materials");
        assertThat(mats.get(0).get("wetRatio").decimalValue()).isEqualByComparingTo("8");
        assertThat(mats.get(1).get("dryRatio").isNull()).as("溶剂不填配比").isTrue();
        assertThat(mats.get(1).get("wetRatio").decimalValue()).isEqualByComparingTo("92");
        assertThat(glueRecipe.get("solventRatio").decimalValue()).isEqualByComparingTo("92");

        // 匀浆：NCM 96、炭黑 2、胶液（固含量 8%）折干 2，目标固含量 70%
        // → NCM 67.2、炭黑 1.4、胶液 2 × 70 ÷ 8 = 17.5、NMP 100 − 86.1 = 13.9
        String materials = """
                {"materialId":"%s","kind":"ACTIVE","dryRatio":96},
                {"materialId":"%s","kind":"CONDUCTIVE","dryRatio":2},
                {"materialId":"%s","kind":"GLUE","dryRatio":2,"solidContent":8},
                {"materialId":"%s","kind":"SOLVENT"}""".formatted(ncm, sp, glue, nmp);
        String steps = """
                {"action":"FEED","materialId":"%s","feedPercent":100},
                {"action":"FEED_MIX","materialId":"%s","feedPercent":100,"durationMin":30,"revolutionRpm":25,"dispersionRpm":1500},
                {"action":"FEED","materialId":"%s","feedPercent":60},
                {"action":"MIX","durationMin":60,"revolutionRpm":30,"dispersionRpm":2500,"vacuumKpa":-90,"vacuumTol":5}"""
                .formatted(glue, sp, ncm);
        JsonNode slurry = body(createMixing(cathode, "70", materials, steps, false), 201);
        mats = slurry.get("materials");
        assertThat(mats.get(0).get("wetRatio").decimalValue()).isEqualByComparingTo("67.2");
        assertThat(mats.get(1).get("wetRatio").decimalValue()).isEqualByComparingTo("1.4");
        assertThat(mats.get(2).get("wetRatio").decimalValue()).isEqualByComparingTo("17.5");
        assertThat(mats.get(3).get("wetRatio").decimalValue()).isEqualByComparingTo("13.9");
        assertThat(slurry.get("mixingSteps").get(3).get("vacuumKpa").decimalValue()).isEqualByComparingTo("-90");
        // NCM 只投了 60%，NMP 没投
        assertThat(slurry.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("feedTotal");

        // 投料的物料要在配比里；配比里不能有产品自己
        assertThat(error(createMixing(cathode, "70", materials, """
                {"action":"FEED","materialId":"%s","feedPercent":100}""".formatted(pvdf), false)))
                .isEqualTo("masterdata.recipe.stepMaterialNotInRecipe");
        assertThat(error(createMixing(cathode, "70", """
                {"materialId":"%s","kind":"ACTIVE","dryRatio":100}""".formatted(cathode), "", false)))
                .isEqualTo("masterdata.recipe.selfReference");

        // 补齐投料、目标固含量太高（溶剂算出来小于 0）不能启用
        String full = steps.replace("\"feedPercent\":60", "\"feedPercent\":100") + """
                ,{"action":"FEED","materialId":"%s","feedPercent":100}""".formatted(nmp);
        JsonNode tooDry = body(createMixing(cathode, "99", materials, full, false), 201);
        assertThat(tooDry.get("solventRatio").decimalValue().signum()).isNegative();
        assertThat(tooDry.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("solventRatio");
        JsonNode ok = body(createMixing(glue, "70", materials.replace(glue, pvdf).replace(",\"solidContent\":8", ""),
                full.replace(glue, pvdf), true), 201);
        assertThat(ok.get("status").asString()).isEqualTo("ACTIVE");
    }

    @Test
    void 化成配方_按工步类型清字段_取容量工步_只填设备配方号也能启用() throws Exception {
        String cell = product("电芯");
        String formation = body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"分容"},"polarity":"NONE","activate":true}""".formatted(code("OP")))),
                201).get("id").asString();

        // 工步在化成柜厂家系统里维护：只填设备配方号
        JsonNode external = body(createRecipeFor(cell, formation, "FORMATION", null, "V1", """
                ,"equipmentRecipeCode":"FC-280-01\"""", false), 201);
        assertThat(external.get("missing").isEmpty()).isTrue();

        // 静置填了电流也清掉；恒流放电没有截止条件不完整；取容量只能是恒流放电
        JsonNode steps = body(createRecipeFor(cell, formation, "FORMATION", null, "V2", """
                ,"formationSteps":[
                  {"stepType":"REST","durationMin":10,"currentA":5},
                  {"stepType":"CCCV_CHARGE","currentA":14,"voltageV":4.2,"cutoffCurrentA":1.4,"cutoffVoltageV":4.3},
                  {"stepType":"REST","durationMin":10},
                  {"stepType":"CC_DISCHARGE","currentA":14,"capacityStep":true}]""", false), 201);
        JsonNode list = steps.get("formationSteps");
        assertThat(list.get(0).get("currentA").isNull()).isTrue();
        assertThat(list.get(1).get("cutoffVoltageV").isNull()).as("恒流恒压充电按截止电流停").isTrue();
        assertThat(list.get(3).get("capacityStep").asBoolean()).isTrue();
        assertThat(steps.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("stepValues");
        assertThat(error(createRecipeFor(cell, formation, "FORMATION", null, "V3", """
                ,"formationSteps":[{"stepType":"CC_CHARGE","currentA":14,"cutoffVoltageV":4.2,"capacityStep":true}]""",
                false))).isEqualTo("masterdata.recipe.capacityStepInvalid");
    }

    @Test
    void 特殊特性按产品定_工序给默认值_配方按当前工艺标准显示() throws Exception {
        // 配方：产品还没有工艺标准时，用工序的默认特殊特性（这里工序上都没标）
        String model = model("涂布机 S");
        JsonNode recipe = body(createRecipe("PARAMETER", model, "A01", settingParams("120"), false), 201);
        assertThat(recipe.get("specialParamIds").isEmpty()).isTrue();

        // 工艺标准：产品特性、过程特性都能标；设备设定不能标
        String spec = "[\"%s\",\"%s\"]".formatted(param.get("THK"), param.get("OVEN_PV"));
        assertThat(error(call(post(STANDARDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"materialId":"%s","revision":"S01","effectiveDate":"%s","items":[%s],"specials":["%s"]}"""
                .formatted(cathode, LocalDate.now(), item("THK", "100", "", "120"), param.get("OVEN_SET"))))))
                .isEqualTo("masterdata.processStandard.specialNotAllowed");
        String items = item("THK", "100", "", "120") + ",{\"paramId\":\"%s\",\"targetText\":\"true\"}"
                .formatted(param.get("LOOK"));
        JsonNode standard = body(call(post(STANDARDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"materialId":"%s","revision":"S01","effectiveDate":"%s","items":[%s],"specials":%s,"activate":true}"""
                .formatted(cathode, LocalDate.now(), items, spec))), 201);
        assertThat(standard.get("specials").valueStream().map(JsonNode::asString).toList())
                .containsExactlyInAnyOrder(param.get("THK"), param.get("OVEN_PV"));

        // 配方按产品当前使用的工艺标准显示特殊特性
        JsonNode again = body(call(get(RECIPES + "/" + recipe.get("id").asString())), 200);
        assertThat(again.get("specialParamIds").valueStream().map(JsonNode::asString).toList())
                .containsExactlyInAnyOrder(param.get("THK"), param.get("OVEN_PV"));

        // 复制为新版本时特殊特性一起复制
        JsonNode copied = body(call(post(STANDARDS + "/" + standard.get("id").asString() + "/copy")
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"S02\"}")), 201);
        assertThat(copied.get("specials").size()).isEqualTo(2);

        // 工艺标准的选项里有产品特性和过程特性，没有设备设定
        JsonNode options = body(call(get(STANDARDS + "/form-options")), 200);
        assertThat(options.get("params").findValuesAsString("paramType")).contains("PRODUCT", "PROCESS")
                .doesNotContain("SETTING");
    }

    // ---------- 工具 ----------

    private String item(String code, String lower, String target, String upper) {
        StringBuilder sb = new StringBuilder("{\"paramId\":\"" + param.get(code) + "\"");
        if (!lower.isEmpty()) {
            sb.append(",\"lowerLimit\":").append(lower);
        }
        if (!target.isEmpty()) {
            sb.append(",\"target\":").append(target);
        }
        if (!upper.isEmpty()) {
            sb.append(",\"upperLimit\":").append(upper);
        }
        return sb.append('}').toString();
    }

    private String settingParams(String target) {
        return """
                {"paramId":"%s","target":%s},{"paramId":"%s","targetText":"P1"}"""
                .formatted(param.get("OVEN_SET"), target, param.get("PROGRAM"));
    }

    private MockHttpServletResponse createStandard(String material, String revision, String items, boolean activate)
            throws Exception {
        return call(post(STANDARDS).contentType(MediaType.APPLICATION_JSON).content("""
                {"materialId":"%s","revision":"%s","effectiveDate":"%s","items":[%s],"activate":%s}"""
                .formatted(material, revision, LocalDate.now(), items, activate)));
    }

    private MockHttpServletResponse updateStandard(JsonNode s, String items) throws Exception {
        return call(put(STANDARDS + "/" + s.get("id").asString()).contentType(MediaType.APPLICATION_JSON).content("""
                {"revision":"%s","effectiveDate":"%s","items":[%s],"version":%d}"""
                .formatted(s.get("revision").asString(), s.get("effectiveDate").asString(), items,
                        s.get("version").asInt())));
    }

    private MockHttpServletResponse createRecipe(String type, String model, String revision, String params,
                                                 boolean activate) throws Exception {
        return createRecipeFor(cathode, coating, type, model, revision, ",\"params\":[" + params + "]", activate);
    }

    private MockHttpServletResponse createMixing(String material, String solid, String materials, String steps,
                                                 boolean activate) throws Exception {
        return createRecipeFor(material, coating, "MIXING", null, code("R"), """
                ,"targetSolidContent":%s,"materials":[%s],"mixingSteps":[%s]""".formatted(solid, materials, steps),
                activate);
    }

    private MockHttpServletResponse createRecipeFor(String material, String operation, String type, String model,
                                                    String revision, String extra, boolean activate) throws Exception {
        String modelJson = model == null ? "" : ",\"equipmentModelId\":\"" + model + "\"";
        return call(post(RECIPES).contentType(MediaType.APPLICATION_JSON).content("""
                {"recipeType":"%s","materialId":"%s","operationId":"%s"%s,"revision":"%s","effectiveDate":"%s"%s,
                 "activate":%s}""".formatted(type, material, operation, modelJson, revision.substring(0,
                Math.min(20, revision.length())), LocalDate.now(), extra, activate)));
    }

    private MockHttpServletResponse activate(String url, String id) throws Exception {
        return call(post(url + "/activate").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"));
    }

    private String model(String name) throws Exception {
        return body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","operationIds":["%s"],"activate":true}"""
                .formatted(code("EM"), name, coating))), 201).get("id").asString();
    }

    private String product(String name) throws Exception {
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"kg","activate":true}"""
                .formatted(code("P"), name, group("FG")))), 201).get("id").asString();
    }

    private String material(String name) throws Exception {
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"kg","activate":true}"""
                .formatted(code("M"), name, group("RAW")))), 201).get("id").asString();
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
        throw new AssertionError("没有找到 " + id + "，共 " + List.of(all).size());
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
