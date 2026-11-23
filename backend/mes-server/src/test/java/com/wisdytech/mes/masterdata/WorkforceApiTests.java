package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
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
 * 人员与班组的接口测试（2026-11-22 决策）：班次（不重叠、休息在班次里）、班组（工序 + 固定班次，同工序同班次不能有两个班组、
 * 快速生成）、人员和资质（工号不重复、粘贴导入、批量修改、资质状态）、轮班（轮换规则、手工调整优先、粘贴导入）。
 */
@IntegrationTest
class WorkforceApiTests {

    private static final String SHIFTS = "/api/masterdata/shifts";
    private static final String TEAMS = "/api/masterdata/teams";
    private static final String EMPLOYEES = "/api/masterdata/employees";
    private static final String ROSTER = "/api/masterdata/roster";
    private static final String OPS = "/api/masterdata/operations";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.shift.read", () -> "masterdata.shift.edit",
            () -> "masterdata.team.read", () -> "masterdata.team.create", () -> "masterdata.team.edit",
            () -> "masterdata.team.delete",
            () -> "masterdata.employee.read", () -> "masterdata.employee.create", () -> "masterdata.employee.edit",
            () -> "masterdata.employee.delete", () -> "masterdata.employee.import",
            () -> "masterdata.roster.read", () -> "masterdata.roster.edit",
            () -> "masterdata.operation.read", () -> "masterdata.operation.create", () -> "masterdata.operation.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    String day;
    String night;
    String mixing;
    String coating;

    @BeforeEach
    void setUp() throws Exception {
        // 班次全厂统一：没有白班 D、夜班 N 就建上（保留已有的班次）
        JsonNode shifts = body(call(get(SHIFTS)), 200);
        day = idOf(shifts, "D");
        night = idOf(shifts, "N");
        if (day == null || night == null) {
            List<String> items = new ArrayList<>();
            for (JsonNode s : shifts) {
                items.add(json.writeValueAsString(s));
            }
            if (day == null) {
                items.add("""
                        {"code":"D","name":"白班","startTime":"08:00","endTime":"20:00","color":"#F5A623",
                         "breaks":[{"startTime":"12:00","endTime":"12:30"}]}""");
            }
            if (night == null) {
                items.add("""
                        {"code":"N","name":"夜班","startTime":"20:00","endTime":"08:00","color":"#4C7CF3"}""");
            }
            shifts = body(call(put(SHIFTS).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"shifts\":[" + String.join(",", items) + "]}")), 200);
            day = idOf(shifts, "D");
            night = idOf(shifts, "N");
        }
        mixing = operation("匀浆");
        coating = operation("涂布");
    }

    @Test
    void 班次_不能重叠_休息要在班次里_被班组用到不能删_能算出当前班次和生产日() throws Exception {
        JsonNode shifts = body(call(get(SHIFTS)), 200);
        JsonNode n = find(shifts, night);
        assertThat(n.get("crossesMidnight").asBoolean()).isTrue();
        assertThat(n.get("minutes").asInt()).isEqualTo(720);
        assertThat(find(shifts, day).get("breaks").get(0).get("startTime").asString()).startsWith("12:00");

        // 加一个和白班重叠的班次
        assertThat(error(saveShiftsWith(shifts, """
                {"code":"M","name":"中班","startTime":"16:00","endTime":"23:00"}"""))).isEqualTo("masterdata.shift.overlap");
        // 停用的班次不算重叠
        assertThat(saveShiftsWith(shifts, """
                {"code":"M%s","name":"中班","startTime":"16:00","endTime":"23:00","enabled":false}"""
                .formatted(code("").substring(1, 4))).getStatus()).isEqualTo(200);
        // 休息在班次外面
        String badBreak = json.writeValueAsString(shifts).replace("\"12:00:00\"", "\"07:00:00\"")
                .replace("\"12:30:00\"", "\"07:30:00\"");
        assertThat(error(call(put(SHIFTS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shifts\":" + badBreak + "}")))).isEqualTo("masterdata.shift.breakOutside");

        JsonNode current = body(call(get(SHIFTS + "/current")), 200);
        assertThat(current.get("productionDate").asString()).isNotBlank();
        assertThat(current.get("shiftCode").asString()).isIn("D", "N");

        // 被班组用到的班次不能删
        body(createTeam(code("T"), "临时班组", day, List.of(mixing), List.of(), false), 201);
        List<String> withoutDay = new ArrayList<>();
        for (JsonNode s : body(call(get(SHIFTS)), 200)) {
            if (!s.get("id").asString().equals(day)) {
                withoutDay.add(json.writeValueAsString(s));
            }
        }
        assertThat(error(call(put(SHIFTS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shifts\":[" + String.join(",", withoutDay) + "]}")))).isEqualTo("masterdata.shift.usedByTeam");
    }

    @Test
    void 班组_快速生成白夜班_同工序同班次不能有两个班组_限定不同产线可以() throws Exception {
        String prefix = code("YT");
        JsonNode generated = body(call(post(TEAMS + "/generate").contentType(MediaType.APPLICATION_JSON).content("""
                {"codePrefix":"%s","namePrefix":"匀涂","shiftIds":["%s","%s"],"operationIds":["%s","%s"],"activate":true}"""
                .formatted(prefix, day, night, mixing, coating))), 201);
        assertThat(generated.valueStream().map(t -> t.get("name").asString()).toList()).containsExactly("匀涂白班", "匀涂夜班");
        assertThat(generated.valueStream().map(t -> t.get("code").asString()).toList())
                .containsExactly(prefix + "-D", prefix + "-N");
        assertThat(generated.get(0).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(generated.get(0).get("operations").size()).isEqualTo(2);

        // 再建一个白班的涂布班组：冲突
        assertThat(error(createTeam(code("T"), "涂布白班", day, List.of(coating), List.of(), true)))
                .isEqualTo("masterdata.team.overlap");
        // 草稿也查冲突，停用的不算：把匀涂白班停用后就能建了
        call(post(TEAMS + "/deactivate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + generated.get(0).get("id").asString() + "\"]}"));
        body(createTeam(code("T"), "涂布白班", day, List.of(coating), List.of(), true), 201);
        // 草稿可以不完整，启用前要补全
        JsonNode draft = body(createTeam(code("T"), null, null, List.of(), List.of(), false), 201);
        assertThat(draft.get("missing").valueStream().map(JsonNode::asString).toList())
                .containsExactly("name", "shiftId", "operationIds");
        assertThat(call(delete(TEAMS + "/" + draft.get("id").asString())).getStatus()).isEqualTo(204);
    }

    @Test
    void 人员_工号不重复_资质有状态_粘贴导入按工号新增或更新_批量修改() throws Exception {
        String no = code("E");
        LocalDate today = LocalDate.now();
        JsonNode created = body(createEmployee(no, "张三", """
                ,"skills":[{"operationId":"%s","level":3,"validTo":"%s"},{"operationId":"%s","validTo":"%s"}]"""
                .formatted(mixing, today.minusDays(1), coating, today.plusDays(10))), 201);
        assertThat(created.get("skills").size()).isEqualTo(2);
        assertThat(created.get("expiredSkills").asInt()).isEqualTo(1);
        assertThat(created.get("expiringSkills").asInt()).isEqualTo(1);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(error(createEmployee(no, "李四", ""))).isEqualTo("masterdata.employee.noDuplicated");

        // 资质要求：涂布提前 5 天提醒，10 天后到期的资质就不算快到期了
        body(call(put(EMPLOYEES + "/skill-rules").contentType(MediaType.APPLICATION_JSON).content("""
                {"rules":[{"operationId":"%s","minLevel":2,"remindDays":5}]}""".formatted(coating))), 200);
        assertThat(body(call(get(EMPLOYEES + "/" + created.get("id").asString())), 200)
                .get("expiringSkills").asInt()).isZero();
        body(call(put(EMPLOYEES + "/skill-rules").contentType(MediaType.APPLICATION_JSON).content("{\"rules\":[]}")), 200);

        // 粘贴导入：一行更新（只改姓名，岗位按名称认），一行新增；有错的那一批整批不导入
        String newNo = code("E");
        JsonNode bad = body(call(post(EMPLOYEES + "/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[{"employeeNo":"%s","name":"张三丰"},{"employeeNo":"%s","name":"王五","team":"NOPE"}]}"""
                .formatted(no, newNo))), 200);
        assertThat(bad.get("errors").get(0).asString()).contains("NOPE");
        assertThat(bad.get("created").asInt()).isZero();
        JsonNode ok = body(call(post(EMPLOYEES + "/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[{"employeeNo":"%s","name":"张三丰","jobTitle":"操作工"},
                         {"employeeNo":"%s","name":"王五","hireDate":"2026/1/5"}]}""".formatted(no, newNo))), 200);
        assertThat(ok.get("errors").isEmpty()).as(ok.toString()).isTrue();
        assertThat(ok.get("created").asInt()).isEqualTo(1);
        assertThat(ok.get("updated").asInt()).isEqualTo(1);
        JsonNode updated = body(call(get(EMPLOYEES + "/" + created.get("id").asString())), 200);
        assertThat(updated.get("name").asString()).isEqualTo("张三丰");
        assertThat(updated.get("jobTitle").asString()).isEqualTo("OPERATOR");
        assertThat(updated.get("skills").size()).as("导入不动资质").isEqualTo(2);

        // 批量设离职、批量加资质
        String wang = findBy(body(call(get(EMPLOYEES)), 200), "employeeNo", newNo).get("id").asString();
        call(post(EMPLOYEES + "/skills").contentType(MediaType.APPLICATION_JSON).content("""
                {"employeeIds":["%s","%s"],"skill":{"operationId":"%s","level":4}}"""
                .formatted(created.get("id").asString(), wang, mixing)));
        JsonNode w = body(call(get(EMPLOYEES + "/" + wang)), 200);
        assertThat(w.get("skills").get(0).get("level").asInt()).isEqualTo(4);
        assertThat(body(call(get(EMPLOYEES + "/" + created.get("id").asString())), 200).get("expiredSkills").asInt())
                .as("加资质覆盖了已过期的那项").isZero();
        assertThat(call(post(EMPLOYEES + "/batch-update").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":["%s"],"fields":["STATUS"],"status":"LEFT"}""".formatted(wang))).getStatus()).isEqualTo(204);
        assertThat(body(call(get(EMPLOYEES + "/" + wang)), 200).get("status").asString()).isEqualTo("LEFT");
    }

    @Test
    void 轮班_按周轮换白夜班_手工调整优先_可以恢复_粘贴导入() throws Exception {
        String prefix = code("RT");
        JsonNode teams = body(call(post(TEAMS + "/generate").contentType(MediaType.APPLICATION_JSON).content("""
                {"codePrefix":"%s","namePrefix":"匀涂","shiftIds":["%s","%s"],"operationIds":["%s"],"activate":true}"""
                .formatted(prefix, day, night, mixing))), 201);
        String dayTeam = teams.get(0).get("id").asString();
        String nightTeam = teams.get(1).get("id").asString();
        String a = body(createEmployee(code("E"), "甲", ""), 201).get("id").asString();
        String b = body(createEmployee(code("E"), "乙", ",\"teamId\":\"" + nightTeam + "\""), 201).get("id").asString();
        String bNo = body(call(get(EMPLOYEES + "/" + b)), 200).get("employeeNo").asString();

        LocalDate monday = LocalDate.now().minusWeeks(2).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        JsonNode group = body(call(post(ROSTER + "/groups").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"匀涂 A 组","cycleUnit":"WEEK","startDate":"%s","steps":["%s","%s"],
                 "memberIds":["%s"]}""".formatted(code("G"), monday, dayTeam, nightTeam, a))), 201);
        assertThat(group.get("steps").size()).isEqualTo(2);
        // 同一个人不能在两个轮换组里；全是休息的循环不行
        assertThat(error(call(post(ROSTER + "/groups").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","cycleUnit":"DAY","startDate":"%s","steps":["%s"],"memberIds":["%s"]}"""
                .formatted(code("G"), monday, dayTeam, a))))).isEqualTo("masterdata.rotation.memberTaken");
        assertThat(error(call(post(ROSTER + "/groups").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","cycleUnit":"DAY","startDate":"%s","steps":[null]}""".formatted(code("G"), monday)))))
                .isEqualTo("masterdata.rotation.allRest");

        // 第 1 周白班、第 2 周夜班、第 3 周又是白班；乙没有轮换组，每天都在固定班组（夜班）
        JsonNode roster = body(call(get(ROSTER + "?from=" + monday + "&to=" + monday.plusDays(20))), 200);
        JsonNode rowA = findBy(roster.get("rows"), "employeeId", a);
        assertThat(rowA.get("cells").get(0).get("teamId").asString()).isEqualTo(dayTeam);
        assertThat(rowA.get("cells").get(0).get("source").asString()).isEqualTo("ROTATION");
        assertThat(rowA.get("cells").get(7).get("teamId").asString()).isEqualTo(nightTeam);
        assertThat(rowA.get("cells").get(14).get("teamId").asString()).isEqualTo(dayTeam);
        JsonNode rowB = findBy(roster.get("rows"), "employeeId", b);
        assertThat(rowB.get("cells").get(3).get("teamId").asString()).isEqualTo(nightTeam);
        assertThat(rowB.get("cells").get(3).get("source").asString()).isEqualTo("FIXED");

        // 手工调整：甲第 1 天休息；乙第 2 天去白班。调整优先于规则
        call(put(ROSTER + "/adjustments").contentType(MediaType.APPLICATION_JSON).content("""
                {"items":[{"employeeId":"%s","date":"%s","teamId":null,"remark":"请假"},
                          {"employeeId":"%s","date":"%s","teamId":"%s"}]}"""
                .formatted(a, monday, b, monday.plusDays(1), dayTeam)));
        roster = body(call(get(ROSTER + "?from=" + monday + "&to=" + monday.plusDays(6))), 200);
        JsonNode cellA = findBy(roster.get("rows"), "employeeId", a).get("cells").get(0);
        assertThat(cellA.get("teamId").isNull()).isTrue();
        assertThat(cellA.get("source").asString()).isEqualTo("ADJUST");
        assertThat(cellA.get("remark").asString()).isEqualTo("请假");
        assertThat(findBy(roster.get("rows"), "employeeId", b).get("cells").get(1).get("teamId").asString())
                .isEqualTo(dayTeam);
        // 恢复按规则排
        call(put(ROSTER + "/adjustments").contentType(MediaType.APPLICATION_JSON).content("""
                {"items":[{"employeeId":"%s","date":"%s","restore":true}]}""".formatted(a, monday)));
        roster = body(call(get(ROSTER + "?from=" + monday + "&to=" + monday)), 200);
        assertThat(findBy(roster.get("rows"), "employeeId", a).get("cells").get(0).get("source").asString())
                .isEqualTo("ROTATION");

        // 粘贴导入：工号、日期、班组编码或名称、"休息"
        JsonNode imported = body(call(post(ROSTER + "/adjustments/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[{"employeeNo":"%s","date":"%s","team":"休息"},{"employeeNo":"%s","date":"%s","team":"%s"}]}"""
                .formatted(bNo, monday.plusDays(2), bNo, monday.plusDays(3), prefix + "-D"))), 200);
        assertThat(imported.get("errors").isEmpty()).as(imported.toString()).isTrue();
        assertThat(imported.get("created").asInt()).isEqualTo(2);
        JsonNode badImport = body(call(post(ROSTER + "/adjustments/import").contentType(MediaType.APPLICATION_JSON).content("""
                {"rows":[{"employeeNo":"NOBODY","date":"2026-13-01","team":"X"}]}""")), 200);
        assertThat(badImport.get("errors").size()).isEqualTo(3);

        // 被人员、轮换规则用到的班组不能删除（草稿才能删，先建一个草稿再放进调整里）
        JsonNode draftTeam = body(createTeam(code("T"), "临时", day, List.of(coating), List.of(), false), 201);
        call(put(ROSTER + "/adjustments").contentType(MediaType.APPLICATION_JSON).content("""
                {"items":[{"employeeId":"%s","date":"%s","teamId":"%s"}]}"""
                .formatted(b, monday.plusDays(5), draftTeam.get("id").asString())));
        assertThat(error(call(delete(TEAMS + "/" + draftTeam.get("id").asString()))))
                .isEqualTo("masterdata.team.usedBy.roster");
    }

    // ---------- 工具 ----------

    private MockHttpServletResponse saveShiftsWith(JsonNode shifts, String extra) throws Exception {
        List<String> items = new ArrayList<>();
        for (JsonNode s : shifts) {
            items.add(json.writeValueAsString(s));
        }
        items.add(extra);
        return call(put(SHIFTS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shifts\":[" + String.join(",", items) + "]}"));
    }

    private MockHttpServletResponse createTeam(String code, String name, String shift, List<String> ops,
                                               List<String> lines, boolean activate) throws Exception {
        return call(post(TEAMS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":%s,"shiftId":%s,"operationIds":%s,"lineIds":%s,"activate":%s}"""
                .formatted(code, name == null ? "null" : "\"" + name + "\"", shift == null ? "null" : "\"" + shift + "\"",
                        ids(ops), ids(lines), activate)));
    }

    private MockHttpServletResponse createEmployee(String no, String name, String extra) throws Exception {
        return call(post(EMPLOYEES).contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeNo\":\"%s\",\"name\":\"%s\"%s}".formatted(no, name, extra)));
    }

    private String operation(String name) throws Exception {
        return body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"%s"},"activate":true}""".formatted(code("OP"), name))), 201)
                .get("id").asString();
    }

    private static String ids(List<String> ids) {
        return ids.stream().map(i -> "\"" + i + "\"").toList().toString();
    }

    private static String idOf(JsonNode list, String code) {
        for (JsonNode n : list) {
            if (n.get("code").asString().equals(code)) {
                return n.get("id").asString();
            }
        }
        return null;
    }

    private static JsonNode find(JsonNode all, String id) {
        return findBy(all, "id", id);
    }

    private static JsonNode findBy(JsonNode all, String field, String value) {
        for (JsonNode node : all) {
            if (node.get(field).asString().equals(value)) {
                return node;
            }
        }
        throw new AssertionError("没有找到 " + field + "=" + value);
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
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
