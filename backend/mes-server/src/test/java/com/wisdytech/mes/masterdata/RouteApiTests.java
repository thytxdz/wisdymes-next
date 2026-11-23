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
 * 工艺流程的接口测试（2026-11-20 决策）：分段（正负极段合并成装配段、再接化成段，Y 型）+ NG 分支、结构规则、启用前必填、
 * 启用后不能改只能复制新版本、和工序 / 物料 / 产线的引用关系。
 */
@IntegrationTest
class RouteApiTests {

    private static final String URL = "/api/masterdata/routes";
    private static final String OPS = "/api/masterdata/operations";
    private static final String PLANT = "/api/masterdata/plant-units";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.route.read", () -> "masterdata.route.create", () -> "masterdata.route.edit",
            () -> "masterdata.route.delete",
            () -> "masterdata.operation.read", () -> "masterdata.operation.create", () -> "masterdata.operation.edit",
            () -> "masterdata.operation.delete",
            () -> "masterdata.plant.read", () -> "masterdata.plant.create", () -> "masterdata.plant.edit",
            () -> "masterdata.plant.delete",
            () -> "masterdata.material.read", () -> "masterdata.material.create", () -> "masterdata.material.edit",
            () -> "masterdata.material.delete");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    // 每个测试自己建一套：产线、工序、产品
    String electrodeLine;
    String assemblyLine;
    String formationLine;
    String cathodeCoat;
    String anodeCoat;
    String winding;
    String ocv;
    String recharge;
    String rest;
    String cell;
    String cathodeRoll;
    String anodeRoll;

    @BeforeEach
    void setUp() throws Exception {
        long site = plantId("SITE", null, null, "");
        long area = plantId("AREA", site, null, "");
        long electrode = plantId("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        long assembly = plantId("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        long formation = plantId("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        long shop = plantId("WORKSHOP", site, null, "");
        for (long node : new long[] {site, area, electrode, assembly, formation, shop}) {
            activate(PLANT, String.valueOf(node));
        }
        electrodeLine = String.valueOf(electrode);
        assemblyLine = String.valueOf(assembly);
        formationLine = String.valueOf(formation);

        cathodeCoat = operation("正极涂布", "CATHODE", false);
        anodeCoat = operation("负极涂布", "ANODE", false);
        winding = operation("卷绕", "NONE", false);
        ocv = operation("OCV", "NONE", true);
        recharge = operation("补电", "NONE", false);
        rest = operation("常温搁置", "NONE", false);
        // 只有正极涂布、卷绕、OCV 有工位（分别在极片线、装配线、化成线上），其他工序没有工位（启用时只提示）
        body(plant("STATION", electrode, shop, ",\"operationId\":\"%s\",\"activate\":true".formatted(cathodeCoat)), 201);
        body(plant("STATION", assembly, shop, ",\"operationId\":\"%s\",\"activate\":true".formatted(winding)), 201);
        body(plant("STATION", formation, shop, ",\"operationId\":\"%s\",\"activate\":true".formatted(ocv)), 201);

        cell = product("电芯");
        cathodeRoll = product("正极卷");
        anodeRoll = product("负极卷");
    }

    @Test
    void Y型流程加NG分支_保存启用后不能改_复制成新版本() throws Exception {
        String revision = "A01";
        JsonNode created = body(create(cell, revision, yRoute(), true), 201);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(created.get("stepCount").asInt()).isEqualTo(6);
        assertThat(created.get("missing").isEmpty()).isTrue();

        JsonNode branches = created.get("branches");
        assertThat(branches.findValuesAsString("kind")).containsExactly("SEGMENT", "SEGMENT", "SEGMENT", "SEGMENT", "NG");
        JsonNode cathode = branches.get(0);
        assertThat(cathode.get("outputMaterialCode").asString()).isNotBlank();
        assertThat(cathode.get("next").asInt()).isEqualTo(2);
        assertThat(cathode.get("lines").get(0).get("id").asString()).isEqualTo(electrodeLine);
        assertThat(branches.get(2).get("next").asInt()).isEqualTo(3);
        assertThat(branches.get(3).get("next").isNull()).isTrue();
        JsonNode ng = branches.get(4);
        assertThat(ng.get("endType").asString()).isEqualTo("RETURN");
        assertThat(ng.has("maxLoops")).isFalse();
        // 步骤字段：正极涂布产出 1 m 极卷 = 1 m 半成品（分切极卷）= 8 个电芯
        JsonNode coat = cathode.get("steps").get(0);
        assertThat(coat.get("safeTransferMinutes").asInt()).isEqualTo(480);
        assertThat(coat.get("wipUnit").asString()).isEqualTo("m");
        assertThat(coat.get("semiFactor").decimalValue()).isEqualByComparingTo("1");
        assertThat(coat.get("finishedUnit").asString()).isEqualTo("pcs");
        assertThat(coat.get("finishedFactor").decimalValue()).isEqualByComparingTo("8.5");
        assertThat(coat.get("yieldPercent").decimalValue()).isEqualByComparingTo("98.5");
        assertThat(coat.get("maxRefeeds").asInt()).isEqualTo(2);
        JsonNode rested = branches.get(4).get("steps").get(1);
        assertThat(rested.get("minProcessSeconds").asInt()).isEqualTo(86400);
        assertThat(rested.get("maxProcessSeconds").asInt()).isEqualTo(172800);
        assertThat(branches.get(3).get("steps").get(0).get("judgeable").asBoolean()).isTrue();

        // 工序在这段的产线上没有工位：只提示。每段按自己的产线检查（卷绕在装配线、OCV 在化成线都有工位），
        // NG 分支的工序跟着来源那段（化成段）的产线检查
        assertThat(created.get("gaps").findValuesAsString("operationId"))
                .contains(anodeCoat, recharge, rest)
                .doesNotContain(cathodeCoat, winding, ocv);
        // 编辑页按产线筛选工序：工序带"哪些产线上有工位"
        JsonNode options = body(call(get(URL + "/form-options")), 200);
        assertThat(find(options.get("operations"), ocv).get("lineIds").get(0).asString()).isEqualTo(formationLine);

        // 列表：步骤数、全部适用产线
        JsonNode listed = find(body(call(get(URL)), 200), created.get("id").asString());
        assertThat(listed.get("branches").isEmpty()).isTrue();
        assertThat(listed.get("stepCount").asInt()).isEqualTo(6);
        assertThat(listed.get("lines").findValuesAsString("id"))
                .containsExactlyInAnyOrder(assemblyLine, electrodeLine, formationLine);
        assertThat(listed.get("missing").isEmpty()).isTrue();

        // 启用过的版本不能改
        String id = created.get("id").asString();
        assertThat(error(call(put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(routeBody(cell, revision, yRoute(), ",\"version\":" + created.get("version").asInt())))))
                .isEqualTo("masterdata.route.locked");
        // 启用的流程在用的工序不能停用
        assertThat(error(call(post(OPS + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + recharge + "\"]}")))).isEqualTo("masterdata.operation.usedByActiveRoute");

        // 复制为新版本：草稿，内容一样；版本号不能重复
        assertThat(error(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"A01\"}")))).isEqualTo("masterdata.route.revisionDuplicated");
        JsonNode copy = body(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"A02\"}")), 201);
        assertThat(copy.get("status").asString()).isEqualTo("DRAFT");
        assertThat(copy.get("branches").findValuesAsString("kind"))
                .containsExactly("SEGMENT", "SEGMENT", "SEGMENT", "SEGMENT", "NG");
        assertThat(copy.get("branches").get(1).get("next").asInt()).isEqualTo(2);
        assertThat(copy.get("stepCount").asInt()).isEqualTo(6);

        // 复制给别的产品（新产品照着老产品的流程改）：同一个版本号在别的产品下可以用；产品要是产品类型
        String cell2 = product("电芯 B");
        JsonNode other = body(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"%s\",\"revision\":\"A01\"}".formatted(cell2))), 201);
        assertThat(other.get("productId").asString()).isEqualTo(cell2);
        assertThat(other.get("status").asString()).isEqualTo("DRAFT");
        assertThat(other.get("stepCount").asInt()).isEqualTo(6);
        assertThat(error(call(post(URL + "/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"%s\",\"revision\":\"A01\"}".formatted(cell2)))))
                .isEqualTo("masterdata.route.revisionDuplicated");

        // 草稿可以改：只留正极段 → 装配段（只有一段流向装配段，不是合并，产出物料可以不填）
        String smaller = """
                {"kind":"SEGMENT","next":1,"lineIds":["%s"],"steps":[{"operationId":"%s","wipUnit":"m"}]},
                {"kind":"SEGMENT","lineIds":["%s"],"steps":[{"operationId":"%s","wipUnit":"pcs"},
                  {"operationId":"%s","wipUnit":"pcs"}]}"""
                .formatted(electrodeLine, cathodeCoat, assemblyLine, winding, ocv);
        JsonNode changed = body(call(put(URL + "/" + copy.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content(routeBody(cell, "A02", smaller, ",\"version\":" + copy.get("version").asInt()))), 200);
        assertThat(changed.get("stepCount").asInt()).isEqualTo(3);
        assertThat(changed.get("missing").isEmpty()).isTrue();

        // 同一产品可以同时有两个启用版本
        activate(URL, changed.get("id").asString());
        // 草稿能删除；启用的不能删
        assertThat(error(call(delete(URL + "/" + id)))).isEqualTo("platform.status.deleteNotDraft");
    }

    @Test
    void 结构规则_至少一段_工序不重复_下一段不成环_极性一致_NG来源要能判定_返回点不晚于来源() throws Exception {
        assertThat(error(create(cell, "R1", """
                {"kind":"NG","targetOperationId":"%s","steps":[]}""".formatted(ocv), false)))
                .isEqualTo("masterdata.route.segmentRequired");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s"},{"operationId":"%s"}]}""".formatted(winding, winding), false)))
                .isEqualTo("masterdata.route.operationDuplicated");
        // 下一段：不能是自己、不能成环、不能是 NG 分支、不能超出范围
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":0,"steps":[{"operationId":"%s"}]}""".formatted(winding), false)))
                .isEqualTo("masterdata.route.nextInvalid");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":1,"steps":[{"operationId":"%s"}]},
                {"kind":"SEGMENT","next":0,"steps":[{"operationId":"%s"}]}""".formatted(cathodeCoat, winding), false)))
                .isEqualTo("masterdata.route.nextInvalid");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":1,"steps":[{"operationId":"%s"}]},
                {"kind":"NG","targetOperationId":"%s","steps":[]}""".formatted(ocv, ocv), false)))
                .isEqualTo("masterdata.route.nextInvalid");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":5,"steps":[{"operationId":"%s"}]}""".formatted(winding), false)))
                .isEqualTo("masterdata.route.nextInvalid");
        // 一段里同时有正极和负极的工序
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s"},{"operationId":"%s"},{"operationId":"%s"}]}"""
                .formatted(cathodeCoat, winding, anodeCoat), false))).isEqualTo("masterdata.route.polarityMismatch");
        // 正极段不能流向负极段
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":1,"steps":[{"operationId":"%s"}]},
                {"kind":"SEGMENT","steps":[{"operationId":"%s"}]}"""
                .formatted(cathodeCoat, anodeCoat), false))).isEqualTo("masterdata.route.nextPolarityMismatch");
        // 产出要是产品
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":1,"outputMaterialId":"%s","steps":[{"operationId":"%s"}]},
                {"kind":"SEGMENT","steps":[{"operationId":"%s"}]}"""
                .formatted(ocv, cathodeCoat, winding), false))).isEqualTo("masterdata.route.outputNotProduct");
        // 卷绕没有判定参数，不能拉 NG 分支
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s"},{"operationId":"%s"}]},
                {"kind":"NG","targetOperationId":"%s","endType":"HOLD","steps":[{"operationId":"%s"}]}"""
                .formatted(winding, ocv, winding, recharge), false))).isEqualTo("masterdata.route.ngSourceNotJudgeable");
        // 返回点在来源之后；返回点在另一段
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s"},{"operationId":"%s"}]},
                {"kind":"NG","targetOperationId":"%s","endType":"RETURN","returnOperationId":"%s",
                 "steps":[{"operationId":"%s"}]}"""
                .formatted(ocv, winding, ocv, winding, recharge), false))).isEqualTo("masterdata.route.ngReturnInvalid");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","next":1,"steps":[{"operationId":"%s"}]},
                {"kind":"SEGMENT","steps":[{"operationId":"%s"}]},
                {"kind":"NG","targetOperationId":"%s","endType":"RETURN","returnOperationId":"%s",
                 "steps":[{"operationId":"%s"}]}"""
                .formatted(winding, ocv, ocv, winding, recharge), false))).isEqualTo("masterdata.route.ngReturnInvalid");
        // 步骤字段：最短加工时长不能大于最长；单位和折算系数一起填；先有在制品主单位；单位要存在
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s","minProcessSeconds":60,"maxProcessSeconds":30}]}"""
                .formatted(winding), false))).isEqualTo("masterdata.route.processRange");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s","wipUnit":"m","semiUnit":"m"}]}"""
                .formatted(winding), false))).isEqualTo("masterdata.route.factorPair");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s","finishedUnit":"pcs","finishedFactor":8}]}"""
                .formatted(winding), false))).isEqualTo("masterdata.route.wipUnitFirst");
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s","wipUnit":"no-such"}]}"""
                .formatted(winding), false))).isEqualTo("masterdata.route.unitNotFound");
        // NG 分支没写结束方式时默认待处置
        JsonNode created = body(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s"},{"operationId":"%s"}]},
                {"kind":"NG","targetOperationId":"%s","returnOperationId":"%s","steps":[{"operationId":"%s"}]}"""
                .formatted(winding, ocv, ocv, winding, recharge), false), 201);
        JsonNode ng = created.get("branches").get(1);
        assertThat(ng.get("endType").asString()).isEqualTo("HOLD");
        assertThat(ng.get("returnOperationId").isNull()).isTrue();
        assertThat(error(create(cell, "R1", """
                {"kind":"SEGMENT","steps":[{"operationId":"%s"}]}""".formatted(winding), false)))
                .isEqualTo("masterdata.route.revisionDuplicated");
    }

    @Test
    void 草稿可以不完整_启用前要补全_引用的数据要是启用的_被引用的不能删() throws Exception {
        JsonNode draft = body(call(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","revision":"D1","names":{},"branches":[
                  {"kind":"SEGMENT","steps":[{"operationId":"%s"}]},
                  {"kind":"NG","targetOperationId":"%s","steps":[]}]}"""
                .formatted(cell, cathodeCoat, ocv))), 400);
        // NG 来源要在某一段上：上面 OCV 不在流程里
        assertThat(draft.get("code").asString()).isEqualTo("masterdata.route.ngSourceInvalid");

        // 第 0 段没选产线；第 1、2 段合并到第 0 段但没填产出物料；第 2 段没有步骤；
        // 第 0、3 段都没有下一段（没汇到同一个最后一段）；NG 分支没有步骤；步骤没有在制品主单位
        JsonNode created = body(call(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","revision":"D1","names":{},"branches":[
                  {"kind":"SEGMENT","steps":[{"operationId":"%s"}]},
                  {"kind":"SEGMENT","next":0,"steps":[{"operationId":"%s"}]},
                  {"kind":"SEGMENT","next":0,"steps":[]},
                  {"kind":"SEGMENT","steps":[{"operationId":"%s"}]},
                  {"kind":"NG","targetOperationId":"%s","steps":[]}]}"""
                .formatted(cell, ocv, cathodeCoat, winding, ocv))), 201);
        assertThat(created.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly(
                "names", "segmentLines", "wipUnit", "mergeOutput", "segmentSteps", "ngSteps", "joined");
        JsonNode listed = find(body(call(get(URL)), 200), created.get("id").asString());
        assertThat(listed.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly(
                "names", "segmentLines", "wipUnit", "mergeOutput", "segmentSteps", "ngSteps", "joined");
        assertThat(error(call(post(URL + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + created.get("id").asString() + "\"]}"))))
                .isEqualTo("platform.data.incompleteBatch");

        // 草稿工序、草稿产品被流程引用后不能删除；产线也一样
        String draftOp = body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content(
                "{\"code\":\"%s\",\"names\":{\"zh-CN\":\"x\"}}".formatted(code("OP")))), 201).get("id").asString();
        String draftProduct = body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content(
                "{\"code\":\"%s\",\"name\":\"x\",\"groupId\":\"%s\",\"unit\":\"pcs\"}".formatted(code("M"), fgGroup()))),
                201).get("id").asString();
        long site = plantId("SITE", null, null, "");
        long area = plantId("AREA", site, null, "");
        long draftLine = plantId("LINE", area, null, ",\"lineType\":\"PRODUCTION\"");
        JsonNode withDrafts = body(create(draftProduct, "D1", """
                {"kind":"SEGMENT","lineIds":["%d"],"steps":[{"operationId":"%s"}]}""".formatted(draftLine, draftOp), false),
                201);
        assertThat(error(call(delete(OPS + "/" + draftOp)))).isEqualTo("masterdata.operation.inUse");
        assertThat(error(call(delete(MATERIALS + "/" + draftProduct)))).isEqualTo("masterdata.material.usedByRoute");
        assertThat(error(call(delete(PLANT + "/" + draftLine)))).isEqualTo("masterdata.plant.lineInRoute");
        // 补上产线、名称、在制品主单位也不能启用：产品、工序、产线都还是草稿
        String withName = routeBody(draftProduct, "D1", """
                {"kind":"SEGMENT","lineIds":["%d"],"steps":[{"operationId":"%s","wipUnit":"pcs"}]}"""
                        .formatted(draftLine, draftOp),
                ",\"version\":" + withDrafts.get("version").asInt());
        body(call(put(URL + "/" + withDrafts.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content(withName)), 200);
        assertThat(error(call(post(URL + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + withDrafts.get("id").asString() + "\"]}"))))
                .isEqualTo("masterdata.route.productNotActive");
        // 删掉流程以后就能删了
        assertThat(call(delete(URL + "/" + withDrafts.get("id").asString())).getStatus()).isEqualTo(204);
        assertThat(call(delete(OPS + "/" + draftOp)).getStatus()).isEqualTo(204);
    }

    @Test
    void 跨工序时间限制_结束要在起始后面_不能相邻_复制时一起复制() throws Exception {
        // 正极涂布完成后 15 天内必须进 OCV（中间隔着卷绕），至少搁置 1 天
        String limit = """
                ,"timeLimits":[{"fromOperationId":"%s","toOperationId":"%s","minMinutes":1440,"maxMinutes":21600,
                  "remark":"自放电"}]""".formatted(cathodeCoat, ocv);
        JsonNode created = body(call(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(routeBody(cell, "T1", yRoute(), limit + ",\"activate\":true"))), 201);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
        JsonNode saved = created.get("timeLimits").get(0);
        assertThat(saved.get("fromOperationId").asString()).isEqualTo(cathodeCoat);
        assertThat(saved.get("toOperationCode").asString()).isNotBlank();
        assertThat(saved.get("maxMinutes").asInt()).isEqualTo(21600);
        assertThat(saved.get("remark").asString()).isEqualTo("自放电");
        assertThat(saved.get("fromOperationCode").asString()).isNotBlank();

        // 复制为新版本时一起复制
        JsonNode copy = body(call(post(URL + "/" + created.get("id").asString() + "/copy")
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"T2\"}")), 201);
        assertThat(copy.get("timeLimits").get(0).get("toOperationId").asString()).isEqualTo(ocv);

        // 结束在起始前面；两段不在一条路上（正极段走不到负极段）
        assertThat(limitError(ocv, cathodeCoat, "null", "60")).isEqualTo("masterdata.route.limitOrder");
        assertThat(limitError(cathodeCoat, anodeCoat, "null", "60")).isEqualTo("masterdata.route.limitOrder");
        // 相邻的两步（正极段的最后一步 → 装配段的第一步）：最长用起始工序的安全流转时间，只填最短（静置）可以
        assertThat(limitError(cathodeCoat, winding, "null", "60")).isEqualTo("masterdata.route.limitAdjacent");
        assertThat(call(post(URL).contentType(MediaType.APPLICATION_JSON).content(routeBody(cell, "T8", yRoute(), """
                ,"timeLimits":[{"fromOperationId":"%s","toOperationId":"%s","minMinutes":60}],"activate":false"""
                .formatted(cathodeCoat, winding)))).getStatus()).isEqualTo(201);
        // NG 分支里的步骤不能用
        assertThat(limitError(cathodeCoat, recharge, "null", "60")).isEqualTo("masterdata.route.limitStepInvalid");
        // 最短、最长至少一个；最短不能大于最长
        assertThat(limitError(cathodeCoat, ocv, "null", "null")).isEqualTo("masterdata.route.limitValue");
        assertThat(limitError(cathodeCoat, ocv, "120", "60")).isEqualTo("masterdata.route.limitRange");
        // 不能重复
        String twice = """
                ,"timeLimits":[{"fromOperationId":"%1$s","toOperationId":"%2$s","maxMinutes":60},
                  {"fromOperationId":"%1$s","toOperationId":"%2$s","minMinutes":10}],"activate":false"""
                .formatted(cathodeCoat, ocv);
        assertThat(error(call(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(routeBody(cell, "T9", yRoute(), twice))))).isEqualTo("masterdata.route.limitDuplicated");
    }

    private String limitError(String from, String to, String min, String max) throws Exception {
        String extra = """
                ,"timeLimits":[{"fromOperationId":"%s","toOperationId":"%s","minMinutes":%s,"maxMinutes":%s}],
                 "activate":false""".formatted(from, to, min, max);
        return error(call(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(routeBody(cell, "T9", yRoute(), extra))));
    }

    /**
     * 正极段（极片线：正极涂布）、负极段（极片线：负极涂布）合并到装配段（装配线：卷绕），再接化成段（化成线：OCV）；
     * OCV 的 NG 分支：补电 → 搁置 → 回到 OCV（次数由 OCV 的工序复投次数限制）。
     */
    private String yRoute() {
        return """
                {"kind":"SEGMENT","next":2,"outputMaterialId":"%s","lineIds":["%s"],"steps":[{"operationId":"%s",
                  "safeTransferMinutes":480,"wipUnit":"m","semiUnit":"m","semiFactor":1,"finishedUnit":"pcs",
                  "finishedFactor":8.5,"yieldPercent":98.5,"maxRefeeds":2}]},
                {"kind":"SEGMENT","next":2,"outputMaterialId":"%s","lineIds":["%s"],"steps":[{"operationId":"%s","wipUnit":"pcs"}]},
                {"kind":"SEGMENT","next":3,"lineIds":["%s"],"steps":[{"operationId":"%s","wipUnit":"pcs"}]},
                {"kind":"SEGMENT","lineIds":["%s"],"steps":[{"operationId":"%s","wipUnit":"pcs","cycleSeconds":1.2}]},
                {"kind":"NG","targetOperationId":"%s","endType":"RETURN","returnOperationId":"%s",
                 "lineIds":["%s"],"steps":[{"operationId":"%s","wipUnit":"pcs"},
                  {"operationId":"%s","wipUnit":"pcs","minProcessSeconds":86400,"maxProcessSeconds":172800}]}"""
                .formatted(cathodeRoll, electrodeLine, cathodeCoat, anodeRoll, electrodeLine, anodeCoat,
                        assemblyLine, winding, formationLine, ocv, ocv, ocv, electrodeLine, recharge, rest);
    }

    private static String routeBody(String product, String revision, String branches, String extra) {
        return """
                {"productId":"%s","revision":"%s","names":{"zh-CN":"电芯流程"},"branches":[%s]%s}"""
                .formatted(product, revision, branches, extra);
    }

    private MockHttpServletResponse create(String product, String revision, String branches, boolean activate)
            throws Exception {
        return call(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(routeBody(product, revision, branches, ",\"activate\":" + activate)));
    }

    private String operation(String name, String polarity, boolean judge) throws Exception {
        String params = judge ? """
                ,"params":[{"paramType":"PRODUCT","code":"VOLT","names":{"zh-CN":"电压"},"dataType":"NUMBER",
                  "judge":true}]""" : "";
        return body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"%s"},"polarity":"%s"%s,"activate":true}"""
                .formatted(code("OP"), name, polarity, params))), 201).get("id").asString();
    }

    private String product(String name) throws Exception {
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"pcs","activate":true}"""
                .formatted(code("P"), name, fgGroup()))), 201).get("id").asString();
    }

    private String fgGroup() {
        return jdbc.sql("select id from masterdata.material_group where code = 'FG' and parent_id is null and not deleted")
                .query(String.class).single();
    }

    private void activate(String base, String id) throws Exception {
        MockHttpServletResponse response = call(post(base + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + id + "\"]}"));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(204);
    }

    private MockHttpServletResponse plant(String kind, Long parentId, Long workshopId, String extra) throws Exception {
        String code = code("PL");
        return call(post(PLANT).contentType(MediaType.APPLICATION_JSON).content("""
                {"kind":"%s","code":"%s","name":"%s","parentId":%s,"workshopId":%s%s}"""
                .formatted(kind, code, kind + "-" + code, parentId, workshopId, extra)));
    }

    private long plantId(String kind, Long parentId, Long workshopId, String extra) throws Exception {
        return body(plant(kind, parentId, workshopId, extra), 201).get("id").asLong();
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
        throw new AssertionError("没有找到 " + id);
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
