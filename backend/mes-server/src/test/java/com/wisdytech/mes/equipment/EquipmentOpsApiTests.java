package com.wisdytech.mes.equipment;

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
import java.util.ArrayList;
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
 * 设备运维第 1 批的接口测试（2026-11-26）：工装台账与装机（位置属于型号、一个位置一件、拆下待修自动报修、
 * 用过的不能删）、检查计划（启用前必填、只有点检能按班次）、任务生成与合并、执行判定与转报修、确认、
 * 取消顺延、维修工单全流程（状态守卫、版本冲突、退回要原因）、资产履历、权限。
 */
@IntegrationTest
class EquipmentOpsApiTests {

    private static final String TOOLING = "/api/equipment/tooling";
    private static final String POSITIONS = "/api/equipment/tooling-positions";
    private static final String PLANS = "/api/equipment/care-plans";
    private static final String TASKS = "/api/equipment/care-tasks";
    private static final String REPAIRS = "/api/equipment/repairs";
    private static final String EVENTS = "/api/equipment/asset-events";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final RequestPostProcessor OPERATOR = user("eqop").authorities(
            () -> "equipment.tooling.read", () -> "equipment.tooling.create", () -> "equipment.tooling.edit",
            () -> "equipment.tooling.delete", () -> "equipment.tooling.install", () -> "equipment.tooling.scrap",
            () -> "equipment.toolingPosition.read", () -> "equipment.toolingPosition.edit",
            () -> "equipment.carePlan.read", () -> "equipment.carePlan.create", () -> "equipment.carePlan.edit",
            () -> "equipment.carePlan.delete",
            () -> "equipment.careTask.read", () -> "equipment.careTask.execute", () -> "equipment.careTask.confirm",
            () -> "equipment.careTask.cancel", () -> "equipment.careTask.generate",
            () -> "equipment.repair.read", () -> "equipment.repair.create", () -> "equipment.repair.handle",
            () -> "equipment.repair.confirm", () -> "equipment.repair.cancel", () -> "equipment.assetEvent.read",
            () -> "masterdata.material.read", () -> "masterdata.material.create");
    private static final RequestPostProcessor VIEWER = user("eqview").authorities(
            () -> "equipment.tooling.read", () -> "equipment.repair.read", () -> "equipment.careTask.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    long model;
    long otherModel;
    long eq1;
    long eq2;
    String eq1Code;
    String dieType;

    @BeforeEach
    void setUp() throws Exception {
        model = model();
        otherModel = model();
        eq1Code = code("EQ");
        eq1 = equipment(eq1Code, model);
        eq2 = equipment(code("EQ"), model);
        dieType = toolingType("涂布模头");
    }

    // ---------- 工装 ----------

    @Test
    void 工装_位置属于型号_一个位置一件_更换拆下待修自动报修_维修关闭回到闲置() throws Exception {
        JsonNode positions = body(call(put(POSITIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"modelId":"%d","rows":[{"code":"DIE-01","name":"模头位","sortOrder":1},
                {"code":"ROLL-01","name":"背辊位","sortOrder":2}]}""".formatted(model))), 200);
        assertThat(positions.size()).isEqualTo(2);
        long diePos = positions.get(0).get("id").asLong();
        // 同一批里编码重复
        assertThat(error(call(put(POSITIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"modelId":"%d","rows":[{"code":"A","name":"a"},{"code":"a","name":"b"}]}""".formatted(otherModel)))))
                .isEqualTo("equipment.position.codeDuplicated");

        JsonNode a = createTooling(code("TL"));
        JsonNode b = createTooling(code("TL"));
        assertThat(a.get("state").asString()).isEqualTo("IDLE");
        assertThat(a.get("name").asString()).isEqualTo("涂布模头");
        // 编码重复（不分大小写）
        assertThat(error(call(post(TOOLING).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","materialId":"%s"}""".formatted(a.get("code").asString().toLowerCase(), dieType)))))
                .isEqualTo("equipment.tooling.codeDuplicated");

        // 装上：位置要属于设备的型号
        long foreignPos = body(call(put(POSITIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"modelId":"%d","rows":[{"code":"X-01","name":"别的型号"}]}""".formatted(otherModel))), 200)
                .get(0).get("id").asLong();
        assertThat(error(call(post(TOOLING + "/" + a.get("id").asString() + "/install")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"equipmentId":"%d","positionId":"%d","version":%d}"""
                        .formatted(eq1, foreignPos, a.get("version").asInt())))))
                .isEqualTo("equipment.tooling.positionNotOfModel");
        JsonNode installed = body(call(post(TOOLING + "/" + a.get("id").asString() + "/install")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"equipmentId":"%d","positionId":"%d","version":%d}"""
                        .formatted(eq1, diePos, a.get("version").asInt()))), 200);
        assertThat(installed.get("state").asString()).isEqualTo("IN_USE");
        assertThat(installed.get("mounted").get("equipmentCode").asString()).isEqualTo(eq1Code);
        // 同一位置不能再装
        assertThat(error(call(post(TOOLING + "/" + b.get("id").asString() + "/install")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"equipmentId":"%d","positionId":"%d","version":%d}"""
                        .formatted(eq1, diePos, b.get("version").asInt())))))
                .isEqualTo("equipment.tooling.positionOccupied");
        // 装过的位置不能删
        assertThat(error(call(put(POSITIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"modelId":"%d","rows":[]}""".formatted(model))))).isEqualTo("equipment.position.inUse");

        // 更换：A 拆下待修，装上 B
        JsonNode slots = body(call(post(TOOLING + "/replace").contentType(MediaType.APPLICATION_JSON).content("""
                {"equipmentId":"%d","positionId":"%d","newToolingId":"%s","to":"REPAIR","reason":"唇口划伤"}"""
                .formatted(eq1, diePos, b.get("id").asString()))), 200);
        assertThat(slots.get(0).get("toolingCode").asString()).isEqualTo(b.get("code").asString());
        JsonNode aNow = body(call(get(TOOLING + "/" + a.get("id").asString())), 200);
        assertThat(aNow.get("state").asString()).isEqualTo("REPAIR");
        JsonNode orders = body(call(get(REPAIRS + "?assetType=TOOLING&assetId=" + a.get("id").asString())), 200);
        assertThat(orders.get("total").asInt()).isEqualTo(1);
        JsonNode order = orders.get("items").get(0);
        assertThat(order.get("source").asString()).isEqualTo("TOOLING_REMOVAL");
        assertThat(order.get("title").asString()).isEqualTo("唇口划伤");

        // 用过的工装不能删，不能装（维修中）
        assertThat(call(delete(TOOLING + "/" + a.get("id").asString())).getStatus()).isEqualTo(409);
        // 维修工单走完，工装回到闲置
        closeRepair(order.get("id").asString());
        assertThat(body(call(get(TOOLING + "/" + a.get("id").asString())), 200).get("state").asString())
                .isEqualTo("IDLE");

        // 拆下 B（闲置）再报废；装在设备上时不能报废
        JsonNode bNow = body(call(get(TOOLING + "/" + b.get("id").asString())), 200);
        assertThat(error(call(post(TOOLING + "/" + b.get("id").asString() + "/scrap")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"version":%d}""".formatted(bNow.get("version").asInt())))))
                .isEqualTo("equipment.tooling.removeFirst");
        JsonNode removed = body(call(post(TOOLING + "/" + b.get("id").asString() + "/remove")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"to":"IDLE","version":%d}""".formatted(bNow.get("version").asInt()))), 200);
        assertThat(removed.get("mounted").isNull()).isTrue();
        JsonNode scrapped = body(call(post(TOOLING + "/" + b.get("id").asString() + "/scrap")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"version":%d,"reason":"寿命到期"}""".formatted(removed.get("version").asInt()))), 200);
        assertThat(scrapped.get("state").asString()).isEqualTo("SCRAPPED");

        // 没用过的可以删
        JsonNode c = createTooling(code("TL"));
        assertThat(call(delete(TOOLING + "/" + c.get("id").asString())).getStatus()).isEqualTo(204);

        // 履历：设备上有装上、拆下
        JsonNode events = body(call(get(EVENTS + "?assetType=EQUIPMENT&assetId=" + eq1)), 200);
        List<String> types = new ArrayList<>();
        events.get("items").forEach(e -> types.add(e.get("eventType").asString()));
        assertThat(types).contains("INSTALL", "REMOVE");
        // 只能查看的人不能新建
        assertThat(mvc.perform(post(TOOLING).with(VIEWER).with(xsrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"X\",\"materialId\":\"%s\"}".formatted(dieType))).andReturn().getResponse()
                .getStatus()).isEqualTo(403);
    }

    // ---------- 计划与任务 ----------

    @Test
    void 计划_启用前必填_只有点检能按班次_停用的不生成() throws Exception {
        JsonNode draft = body(call(post(PLANS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","kind":"MAINTENANCE","targetType":"EQUIPMENT","triggerType":"CALENDAR"}"""
                .formatted(code("PM")))), 201);
        assertThat(draft.get("plan").get("status").asString()).isEqualTo("DRAFT");
        List<String> missing = new ArrayList<>();
        draft.get("plan").get("missingFields").forEach(f -> missing.add(f.asString()));
        assertThat(missing).containsExactlyInAnyOrder("name", "targetClassId", "cycleDays", "level", "items");
        assertThat(call(post(PLANS + "/activate").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":["%s"]}""".formatted(draft.get("plan").get("id").asString()))).getStatus()).isEqualTo(400);
        // 保养不能按班次
        assertThat(error(call(post(PLANS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","kind":"MAINTENANCE","targetType":"EQUIPMENT","triggerType":"SHIFT"}"""
                .formatted(code("PM")))))).isEqualTo("equipment.plan.shiftOnlyInspection");
        // 级别要在字典里
        assertThat(error(call(post(PLANS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","kind":"MAINTENANCE","targetType":"EQUIPMENT","triggerType":"CALENDAR","level":"L9"}"""
                .formatted(code("PM")))))).isEqualTo("equipment.plan.levelInvalid");
        // 草稿能删
        assertThat(call(delete(PLANS + "/" + draft.get("plan").get("id").asString())).getStatus()).isEqualTo(204);
        // 启用的不能删、不能改对象
        JsonNode active = plan("MAINTENANCE", "L1", 30, false, null);
        assertThat(call(delete(PLANS + "/" + active.get("plan").get("id").asString())).getStatus()).isEqualTo(409);
        assertThat(error(call(put(PLANS + "/" + active.get("plan").get("id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(planBody(active.get("plan").get("code").asString(),
                        "MAINTENANCE", "L1", 30, false, otherModel, null,
                        active.get("plan").get("version").asInt())))))
                .isEqualTo("equipment.plan.targetLocked");
        // 停用后不再生成任务
        body(call(post(PLANS + "/deactivate").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":["%s"]}""".formatted(active.get("plan").get("id").asString()))), 204);
        body(call(post(TASKS + "/generate")), 200);
        assertThat(tasksOf(eq1, "MAINTENANCE")).isEmpty();
    }

    @Test
    void 任务_到期接近的计划合成一个任务_执行判定_转报修_完成后从完成日顺延() throws Exception {
        // 两个保养计划：一级 30 天、二级 90 天，都今天到期 → 每台设备一个任务、项目合在一起
        JsonNode monthly = plan("MAINTENANCE", "L1", 30, false, null);
        JsonNode quarterly = plan("MAINTENANCE", "L2", 90, false, null);
        JsonNode generated = body(call(post(TASKS + "/generate")), 200);
        assertThat(generated.get("created").asInt()).isGreaterThanOrEqualTo(2);
        List<JsonNode> tasks = tasksOf(eq1, "MAINTENANCE");
        assertThat(tasks).hasSize(1);
        JsonNode task = body(call(get(TASKS + "/" + tasks.get(0).get("id").asString())), 200);
        assertThat(task.get("plans").size()).isEqualTo(2);
        assertThat(task.get("lines").size()).isEqualTo(4);
        // 再生成一次不重复
        body(call(post(TASKS + "/generate")), 200);
        assertThat(tasksOf(eq1, "MAINTENANCE")).hasSize(1);

        // 少填一项不行
        String taskId = task.get("task").get("id").asString();
        JsonNode lines = task.get("lines");
        assertThat(error(call(post(TASKS + "/" + taskId + "/execute").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"lines":[{"lineId":"%s","valueCheck":true}]}"""
                        .formatted(task.get("task").get("version").asInt(), lines.get(0).get("id").asString())))))
                .isEqualTo("equipment.task.lineMissing");
        // 数值项超上限 → 不合格，同时报修
        JsonNode done = body(call(post(TASKS + "/" + taskId + "/execute").contentType(MediaType.APPLICATION_JSON)
                .content(executeBody(task, "12.5", true))), 200);
        assertThat(done.get("task").get("status").asString()).isEqualTo("DONE");
        assertThat(done.get("task").get("result").asString()).isEqualTo("FAIL");
        assertThat(done.get("task").get("repairOrderCode").isNull()).isFalse();
        // 已经报修过不能再转
        assertThat(error(call(post(TASKS + "/" + taskId + "/repair").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(done.get("task").get("version").asInt())))))
                .isEqualTo("equipment.task.alreadyReported");
        // 从完成日（今天）顺延各自的周期
        JsonNode detail = body(call(get(PLANS + "/" + quarterly.get("plan").get("id").asString())), 200);
        JsonNode schedule = findSchedule(detail, eq1);
        assertThat(schedule.get("nextDue").asString()).isEqualTo(LocalDate.now().plusDays(90).toString());
        assertThat(findSchedule(body(call(get(PLANS + "/" + monthly.get("plan").get("id").asString())), 200), eq1)
                .get("nextDue").asString()).isEqualTo(LocalDate.now().plusDays(30).toString());
        // 履历
        JsonNode events = body(call(get(EVENTS + "?assetType=EQUIPMENT&assetId=" + eq1)), 200);
        List<String> types = new ArrayList<>();
        events.get("items").forEach(e -> types.add(e.get("eventType").asString()));
        assertThat(types).contains("MAINTENANCE_DONE", "REPAIR_REPORTED");
    }

    @Test
    void 任务_要确认的退回重做_取消跳过本次_单台例外() throws Exception {
        // eq2 例外：不做
        JsonNode p = plan("CALIBRATION", null, 14, true, eq2);
        body(call(post(TASKS + "/generate")), 200);
        assertThat(tasksOf(eq2, "CALIBRATION")).isEmpty();
        JsonNode task = body(call(get(TASKS + "/" + tasksOf(eq1, "CALIBRATION").get(0).get("id").asString())), 200);
        String id = task.get("task").get("id").asString();
        JsonNode executed = body(call(post(TASKS + "/" + id + "/execute").contentType(MediaType.APPLICATION_JSON)
                .content(executeBody(task, "10", false))), 200);
        assertThat(executed.get("task").get("status").asString()).isEqualTo("PENDING_CONFIRM");
        assertThat(executed.get("task").get("result").asString()).isEqualTo("PASS");
        // 退回要写原因
        assertThat(error(call(post(TASKS + "/" + id + "/confirm").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"approved":false}""".formatted(executed.get("task").get("version").asInt())))))
                .isEqualTo("equipment.task.rejectReasonRequired");
        JsonNode rejected = body(call(post(TASKS + "/" + id + "/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"approved":false,"note":"记录不全"}"""
                        .formatted(executed.get("task").get("version").asInt()))), 200);
        assertThat(rejected.get("task").get("status").asString()).isEqualTo("OPEN");
        // 旧版本号再确认 → 冲突
        assertThat(call(post(TASKS + "/" + id + "/confirm").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"approved":true}""".formatted(executed.get("task").get("version").asInt())))
                .getStatus()).isEqualTo(409);
        // 取消（跳过本次）：从到期日顺延 14 天
        JsonNode cancelled = body(call(post(TASKS + "/" + id + "/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"reason":"设备停产"}""".formatted(rejected.get("task").get("version").asInt()))),
                200);
        assertThat(cancelled.get("task").get("status").asString()).isEqualTo("CANCELLED");
        JsonNode schedule = findSchedule(body(call(get(PLANS + "/" + p.get("plan").get("id").asString())), 200), eq1);
        assertThat(schedule.get("nextDue").asString()).isEqualTo(LocalDate.now().plusDays(14).toString());
        assertThat(schedule.get("lastDoneAt").isNull()).isTrue();
    }

    // ---------- 维修工单 ----------

    @Test
    void 维修工单_接单_委外_返回_完成_退回_关闭_状态守卫() throws Exception {
        JsonNode created = body(call(post(REPAIRS).contentType(MediaType.APPLICATION_JSON).content("""
                {"assetType":"EQUIPMENT","assetId":"%d","title":"放卷张力报警","stopped":true,"urgency":"HIGH"}"""
                .formatted(eq1))), 201);
        JsonNode order = created.get("order");
        String id = order.get("id").asString();
        assertThat(order.get("status").asString()).isEqualTo("REPORTED");
        assertThat(order.get("code").asString()).startsWith("RO");
        // 待接单不能直接完成
        assertThat(error(call(post(REPAIRS + "/" + id + "/finish").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"causeCode":"MECHANICAL","solution":"换轴承"}""".formatted(order.get("version").asInt())))))
                .isEqualTo("equipment.repair.wrongStatus");
        JsonNode accepted = act(id, "accept", "{\"version\":%d}".formatted(order.get("version").asInt()));
        assertThat(accepted.get("status").asString()).isEqualTo("IN_REPAIR");
        assertThat(accepted.get("responseMinutes").isNull()).isFalse();
        // 同一个版本再接单 → 冲突
        assertThat(call(post(REPAIRS + "/" + id + "/accept").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(order.get("version").asInt()))).getStatus()).isEqualTo(409);
        JsonNode out = act(id, "outsource", """
                {"version":%d,"vendor":"浩能售后","expectedReturn":"%s"}"""
                .formatted(accepted.get("version").asInt(), LocalDate.now().plusDays(3)));
        assertThat(out.get("status").asString()).isEqualTo("OUTSOURCED");
        JsonNode back = act(id, "return", "{\"version\":%d}".formatted(out.get("version").asInt()));
        assertThat(back.get("status").asString()).isEqualTo("IN_REPAIR");
        // 原因必须在字典里
        assertThat(error(call(post(REPAIRS + "/" + id + "/finish").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"causeCode":"NOPE","solution":"换轴承"}""".formatted(back.get("version").asInt())))))
                .isEqualTo("equipment.repair.causeInvalid");
        JsonNode finished = act(id, "finish", """
                {"version":%d,"causeCode":"MECHANICAL","cause":"轴承磨损","solution":"换轴承"}"""
                .formatted(back.get("version").asInt()));
        assertThat(finished.get("status").asString()).isEqualTo("PENDING_CONFIRM");
        assertThat(finished.get("causeLabel").asString()).isNotBlank();
        assertThat(error(call(post(REPAIRS + "/" + id + "/confirm").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"approved":false}""".formatted(finished.get("version").asInt())))))
                .isEqualTo("equipment.repair.rejectReasonRequired");
        JsonNode rejected = act(id, "confirm", """
                {"version":%d,"approved":false,"note":"还有异响"}""".formatted(finished.get("version").asInt()));
        assertThat(rejected.get("status").asString()).isEqualTo("IN_REPAIR");
        JsonNode again = act(id, "finish", """
                {"version":%d,"causeCode":"MECHANICAL","solution":"重新调整"}""".formatted(rejected.get("version").asInt()));
        JsonNode closed = act(id, "confirm", """
                {"version":%d,"approved":true}""".formatted(again.get("version").asInt()));
        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        JsonNode detail = body(call(get(REPAIRS + "/" + id)), 200);
        List<String> actions = new ArrayList<>();
        detail.get("logs").forEach(l -> actions.add(l.get("action").asString()));
        assertThat(actions).containsExactly("REPORT", "ACCEPT", "OUTSOURCE", "RETURN", "FINISH", "REJECT", "FINISH",
                "CONFIRM");
        // 关闭的不能取消；只有待接单能取消
        assertThat(error(call(post(REPAIRS + "/" + id + "/cancel").contentType(MediaType.APPLICATION_JSON).content("""
                {"version":%d,"reason":"x"}""".formatted(closed.get("version").asInt())))))
                .isEqualTo("equipment.repair.wrongStatus");
        JsonNode other = body(call(post(REPAIRS).contentType(MediaType.APPLICATION_JSON).content("""
                {"assetType":"EQUIPMENT","assetId":"%d","title":"误报"}""".formatted(eq2))), 201).get("order");
        assertThat(act(other.get("id").asString(), "cancel", """
                {"version":%d,"reason":"误报"}""".formatted(other.get("version").asInt())).get("status").asString())
                .isEqualTo("CANCELLED");
        // 只能查看的人不能报修
        assertThat(mvc.perform(post(REPAIRS).with(VIEWER).with(xsrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assetType\":\"EQUIPMENT\",\"assetId\":\"%d\",\"title\":\"x\"}".formatted(eq1)))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    // ---------- 辅助 ----------

    private void closeRepair(String id) throws Exception {
        JsonNode o = body(call(get(REPAIRS + "/" + id)), 200).get("order");
        JsonNode a = act(id, "accept", "{\"version\":%d}".formatted(o.get("version").asInt()));
        JsonNode f = act(id, "finish", """
                {"version":%d,"causeCode":"MECHANICAL","solution":"研磨"}""".formatted(a.get("version").asInt()));
        act(id, "confirm", "{\"version\":%d,\"approved\":true}".formatted(f.get("version").asInt()));
    }

    private JsonNode act(String id, String action, String content) throws Exception {
        return body(call(post(REPAIRS + "/" + id + "/" + action).contentType(MediaType.APPLICATION_JSON)
                .content(content)), 200).get("order");
    }

    /** 一个计划：一个合格判断项 + 一个数值项（10～12） */
    private JsonNode plan(String kind, String level, int cycle, boolean confirm, Long excludedAsset) throws Exception {
        return body(call(post(PLANS).contentType(MediaType.APPLICATION_JSON).content(
                planBody(code("PL"), kind, level, cycle, confirm, model, excludedAsset, null))), 201);
    }

    private String planBody(String code, String kind, String level, int cycle, boolean confirm, long target,
                            Long excludedAsset, Integer version) {
        return """
                {"code":"%s","name":"%s 计划","kind":"%s","targetType":"EQUIPMENT","targetClassId":"%d",%s
                 "triggerType":"CALENDAR","cycleDays":%d,"requireConfirm":%s,"activate":true,
                 "items":[{"name":"清洁","valueType":"CHECK"},
                          {"name":"张力","valueType":"NUMBER","unit":"N","lowerLimit":10,"upperLimit":12}],
                 "overrides":[%s]%s}"""
                .formatted(code, kind, kind, target, level == null ? "" : "\"level\":\"" + level + "\",", cycle,
                        confirm, excludedAsset == null ? "" : "{\"assetId\":\"%d\",\"excluded\":true}".formatted(excludedAsset),
                        version == null ? "" : ",\"version\":" + version);
    }

    private String executeBody(JsonNode task, String number, boolean reportRepair) {
        List<String> lines = new ArrayList<>();
        task.get("lines").forEach(l -> lines.add("CHECK".equals(l.get("valueType").asString())
                ? "{\"lineId\":\"%s\",\"valueCheck\":true}".formatted(l.get("id").asString())
                : "{\"lineId\":\"%s\",\"valueNumber\":%s}".formatted(l.get("id").asString(), number)));
        return "{\"version\":%d,\"lines\":[%s],\"reportRepair\":%s}"
                .formatted(task.get("task").get("version").asInt(), String.join(",", lines), reportRepair);
    }

    private List<JsonNode> tasksOf(long asset, String kind) throws Exception {
        JsonNode page = body(call(get(TASKS + "?kind=" + kind + "&assetType=EQUIPMENT&size=200")), 200);
        List<JsonNode> result = new ArrayList<>();
        page.get("items").forEach(t -> {
            if (t.get("assetId").asLong() == asset && !"CANCELLED".equals(t.get("status").asString())) {
                result.add(t);
            }
        });
        return result;
    }

    private static JsonNode findSchedule(JsonNode planDetail, long asset) {
        for (JsonNode s : planDetail.get("schedules")) {
            if (s.get("assetId").asLong() == asset) {
                return s;
            }
        }
        throw new AssertionError("没有找到设备 " + asset + " 的进度");
    }

    private long model() {
        return jdbc.sql("""
                        insert into masterdata.equipment_model (code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '涂布机', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("MD")).query(Long.class).single();
    }

    private long equipment(String code, long model) {
        return jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, asset_status, status, created_by,
                            created_at, updated_by, updated_at)
                        values (:c, '涂布机', :m, 'IN_USE', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code).param("m", model).query(Long.class).single();
    }

    private String toolingType(String name) throws Exception {
        String groupId = jdbc.sql("""
                        select id from masterdata.material_group where code = 'TOOL' and parent_id is null and not deleted""")
                .query(String.class).single();
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"pcs","activate":true}"""
                .formatted(code("TT"), name, groupId))), 201).get("id").asString();
    }

    private JsonNode createTooling(String code) throws Exception {
        return body(call(post(TOOLING).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","materialId":"%s","serialNo":"SN-%s"}""".formatted(code, dieType, code))), 201);
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(OPERATOR).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        return content.isEmpty() ? json.readTree("null") : json.readTree(content);
    }
}
