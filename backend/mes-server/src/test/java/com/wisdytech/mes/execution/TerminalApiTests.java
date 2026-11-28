package com.wisdytech.mes.execution;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.execution.engine.EventService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 工位终端的接口测试（2026-11-25）：人员登录的资质校验、当班班组、后登录的顶替、退出；终端发的事件必须有人登录；
 * 一步过站；操作人和班组记到过站记录上（设备发的事件也记）；工位上的在制品、最近记录、本班计数；没有权限拒绝。
 */
@IntegrationTest
class TerminalApiTests {

    private static final String TERMINAL = "/api/execution/terminal/stations/";
    private static final String EVENTS = "/eip/v1/events";
    private static final String ORDERS = "/api/planning/orders";
    private static final String ACTIVATIONS = "/api/production/activations";
    private static final String MATERIALS = "/api/masterdata/materials";
    private static final String SHIFTS = "/api/masterdata/shifts";
    private static final RequestPostProcessor PLANNER = user("planner").authorities(
            () -> "production.activation.read", () -> "production.activation.activate",
            () -> "planning.order.read", () -> "planning.order.create", () -> "planning.order.release",
            () -> "planning.batch.read", () -> "masterdata.material.create",
            () -> "masterdata.shift.read", () -> "masterdata.shift.edit");
    private static final RequestPostProcessor STATION = user("station01").authorities(() -> "execution.terminal.use");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventService events;

    String cell;
    long opWind;
    long opXray;
    String winder;
    String xray;
    String windStation;
    String xrayStation;
    long dayTeam;
    long nightTeam;

    /** 电芯流程 卷绕 → X 光 → 包装；卷绕要求技能等级 2；卷绕的白班、夜班各有一个班组 */
    @BeforeEach
    void setUp() throws Exception {
        ensureDayAndNightShifts();
        cell = material("电芯", "pcs", "FG");
        opWind = operation("卷绕");
        opXray = operation("X光");
        long opPack = operation("包装");
        jdbc.sql("insert into masterdata.operation_ng (operation_id, code, names) values (:o, 'X01', '{}')")
                .param("o", opXray).update();
        jdbc.sql("insert into masterdata.operation_skill_rule (operation_id, min_level) values (:o, 2)")
                .param("o", opWind).update();

        long site = plant("SITE", null, null, null, null);
        long workshop = plant("WORKSHOP", site, null, null, null);
        long line = plant("LINE", site, null, "PRODUCTION", null);
        long windSt = plant("STATION", line, workshop, null, opWind);
        long xraySt = plant("STATION", line, workshop, null, opXray);
        long packSt = plant("STATION", line, workshop, null, opPack);
        windStation = stationCode(windSt);
        xrayStation = stationCode(xraySt);
        long model = jdbc.sql("""
                        insert into masterdata.equipment_model (code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '型号', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("EM")).query(Long.class).single();
        winder = equipment(model, windSt);
        xray = equipment(model, xraySt);
        equipment(model, packSt);

        long bom = jdbc.sql("""
                        insert into masterdata.bom (material_id, usage, revision, base_quantity, base_unit, effective_date,
                            status, created_by, created_at, updated_by, updated_at)
                        values (:m, 'STANDARD', 'A', 1000, 'pcs', :d, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("m", Long.parseLong(cell)).param("d", LocalDate.now().minusDays(1)).query(Long.class).single();
        String foil = material("箔", "m", "RAW");
        jdbc.sql("""
                        insert into masterdata.bom_item (bom_id, line_no, operation_id, material_id, quantity, unit)
                        values (:b, 1, :o, :m, 1, 'm')""")
                .param("b", bom).param("o", opWind).param("m", Long.parseLong(foil)).update();
        route(cell, new long[] {opWind, opXray, opPack}, line);

        dayTeam = team("D", opWind);
        nightTeam = team("N", opWind);
        events.refreshSnapshot();
    }

    @Test
    void 登录要在职_资质合格_算出当班班组_后登录的顶替_可以退出() throws Exception {
        String noSkill = employee(null, null);
        String low = employee(1, null);
        String expired = employee(3, LocalDate.now().minusDays(2));
        String left = employee(3, null);
        jdbc.sql("update masterdata.employee set status = 'LEFT' where badge_no = :b").param("b", left).update();
        String ok = employee(3, LocalDate.now().plusDays(30));
        String other = employee(2, null);

        assertThat(errorCode(signOn(windStation, noSkill), 409)).isEqualTo("execution.terminal.notQualified.NO_SKILL");
        assertThat(errorCode(signOn(windStation, low), 409)).isEqualTo("execution.terminal.notQualified.LEVEL_LOW");
        assertThat(errorCode(signOn(windStation, expired), 409)).isEqualTo("execution.terminal.notQualified.EXPIRED");
        assertThat(errorCode(signOn(windStation, left), 409)).isEqualTo("execution.terminal.employeeLeft");
        assertThat(errorCode(signOn(windStation, "NO-SUCH-BADGE"), 404)).isEqualTo("execution.terminal.employeeUnknown");

        JsonNode context = body(signOn(windStation, ok), 200);
        assertThat(context.get("operator").get("name").asString()).isEqualTo("员工" + ok);
        long expectedTeam = "D".equals(context.get("shiftCode").asString()) ? dayTeam : nightTeam;
        assertThat(context.get("operator").get("teamCode").asString()).isEqualTo(teamCode(expectedTeam));
        assertThat(context.get("operation").get("code").isNull()).isFalse();
        assertThat(context.get("equipment").get(0).get("code").asString()).isEqualTo(winder);

        // 工号也能登录；后登录的顶替前一个
        String otherNo = jdbc.sql("select employee_no from masterdata.employee where badge_no = :b").param("b", other)
                .query(String.class).single();
        assertThat(body(signOn(windStation, otherNo), 200).get("operator").get("name").asString())
                .isEqualTo("员工" + other);
        assertThat(jdbc.sql("""
                        select end_reason from execution.station_session s join masterdata.employee e on e.id = s.employee_id
                        where e.badge_no = :b""").param("b", ok).query(String.class).single()).isEqualTo("REPLACED");

        JsonNode off = body(terminal(post(TERMINAL + windStation + "/sign-off")), 200);
        assertThat(off.get("operator").isNull()).isTrue();
    }

    @Test
    void 终端事件要有人登录_一步过站_操作人和班组记到过站记录_设备事件也记() throws Exception {
        activate(winder);
        String c = code("C");

        JsonNode noOperator = body(terminalEvent(windStation, winder, "PASS", c, null, null), 200);
        assertThat(noOperator.get("status").asString()).isEqualTo("REJECTED");
        assertThat(noOperator.get("errorCode").asString()).isEqualTo("execution.noOperator");

        String badge = employee(2, null);
        JsonNode context = body(signOn(windStation, badge), 200);
        long employeeId = context.get("operator").get("employeeId").asLong();
        long team = "D".equals(context.get("shiftCode").asString()) ? dayTeam : nightTeam;

        JsonNode pass = body(terminalEvent(windStation, winder, "PASS", c, null, null), 200);
        assertThat(pass.get("status").asString()).as(pass.toString()).isEqualTo("OK");
        assertThat(pass.get("results").get(0).get("state").asString()).isEqualTo("WAITING");
        assertThat(jdbc.sql("""
                        select result || ':' || operator_id || ':' || team_id || ':' || (out_time is not null)
                        from execution.pass_record where unit_code = :c""")
                .param("c", c).query(String.class).single())
                .isEqualTo("OK:" + employeeId + ":" + team + ":true");
        JsonNode after = body(terminal(get(TERMINAL + windStation)), 200);
        assertThat(after.get("counters").get("in").asLong()).isEqualTo(1);
        assertThat(after.get("counters").get("ok").asLong()).isEqualTo(1);
        assertThat(after.get("equipment").get(0).get("batch").get("code").isNull()).isFalse();

        // X 光工位没人：设备进站可以，操作人为空；有人登录后设备出站，补上操作人
        JsonNode in = deviceEvent("IN", xray, null, c);
        assertThat(in.get("status").asString()).isEqualTo("OK");
        JsonNode wip = body(terminal(get(TERMINAL + xrayStation + "/wip")), 200);
        assertThat(wip.size()).isEqualTo(1);
        assertThat(wip.get(0).get("code").asString()).isEqualTo(c);
        String xrayBadge = employee(null, null);
        body(signOn(xrayStation, xrayBadge), 200);
        // NG 代码没登记：一步过站在进站之前就拒绝（这里在制品已经进站，换成出站校验）
        JsonNode badNg = body(terminalEvent(xrayStation, xray, "OUT", c, "NG", "ZZZ"), 200);
        assertThat(badNg.get("results").get(0).get("errorCode").asString()).isEqualTo("execution.ngCodeUnknown");
        assertThat(deviceEvent("OUT", xray, "OK", c).get("status").asString()).isEqualTo("OK");
        assertThat(jdbc.sql("""
                        select r.operator_id = e.id from execution.pass_record r, masterdata.employee e
                        where r.unit_code = :c and r.operation_id = :op and e.badge_no = :b""")
                .param("c", c).param("op", opXray).param("b", xrayBadge).query(Boolean.class).single()).isTrue();

        JsonNode passes = body(terminal(get(TERMINAL + xrayStation + "/passes")), 200);
        assertThat(passes.get(0).get("unitCode").asString()).isEqualTo(c);
        assertThat(passes.get(0).get("result").asString()).isEqualTo("OK");
        assertThat(passes.get(0).get("operatorName").asString()).isEqualTo("员工" + xrayBadge);
    }

    @Test
    void 一步过站NG代码不对时不进站_同一个事件只处理一次_没有权限拒绝_工位列表() throws Exception {
        activate(winder);
        String badge = employee(2, null);
        body(signOn(windStation, badge), 200);
        String c = code("C");
        assertThat(body(terminalEvent(windStation, winder, "PASS", c, null, null), 200).get("status").asString())
                .isEqualTo("OK");
        body(signOn(xrayStation, employee(null, null)), 200);
        // NG 代码不对：一步过站整个拒绝，在制品还在等 X 光
        JsonNode bad = body(terminalEvent(xrayStation, xray, "PASS", c, "NG", "ZZZ"), 200);
        assertThat(bad.get("status").asString()).isEqualTo("REJECTED");
        assertThat(jdbc.sql("select state from execution.unit where code = :c").param("c", c)
                .query(String.class).single()).isEqualTo("WAITING");
        // NG 一步过站：等处置
        String id = UUID.randomUUID().toString();
        String ng = terminalBody(id, xray, "PASS", c, "NG", "X01");
        JsonNode first = body(terminal(post(TERMINAL + xrayStation + "/events").contentType(MediaType.APPLICATION_JSON)
                .content(ng)), 200);
        assertThat(first.get("results").get(0).get("state").asString()).isEqualTo("HOLD_NG");
        JsonNode again = body(terminal(post(TERMINAL + xrayStation + "/events").contentType(MediaType.APPLICATION_JSON)
                .content(ng)), 200);
        assertThat(again.get("duplicate").asBoolean()).isTrue();

        // 设备不在这个工位上
        assertThat(errorCode(terminal(post(TERMINAL + xrayStation + "/events").contentType(MediaType.APPLICATION_JSON)
                .content(terminalBody(UUID.randomUUID().toString(), winder, "IN", code("C"), null, null))), 409))
                .isEqualTo("execution.stationNotOnEquipment");

        // 没有工位终端权限
        MockHttpServletResponse forbidden = mvc.perform(get(TERMINAL + windStation)
                .with(user("nobody").authorities(() -> "planning.order.read"))).andReturn().getResponse();
        assertThat(forbidden.getStatus()).isEqualTo(403);

        JsonNode stations = body(terminal(get("/api/execution/terminal/stations").param("keyword", windStation)), 200);
        assertThat(stations.size()).isEqualTo(1);
        assertThat(stations.get(0).get("code").asString()).isEqualTo(windStation);
        assertThat(errorCode(terminal(get(TERMINAL + "NO-SUCH-STATION")), 404))
                .isEqualTo("execution.terminal.stationUnknown");
    }

    // ---------- 工位终端 ----------

    private MockHttpServletResponse signOn(String station, String badge) throws Exception {
        return terminal(post(TERMINAL + station + "/sign-on").contentType(MediaType.APPLICATION_JSON)
                .content("{\"badge\":\"%s\"}".formatted(badge)));
    }

    private MockHttpServletResponse terminalEvent(String station, String equipment, String type, String unit,
                                                  String result, String ngCode) throws Exception {
        return terminal(post(TERMINAL + station + "/events").contentType(MediaType.APPLICATION_JSON)
                .content(terminalBody(UUID.randomUUID().toString(), equipment, type, unit, result, ngCode)));
    }

    private static String terminalBody(String id, String equipment, String type, String unit, String result,
                                       String ngCode) {
        return """
                {"eventId":"%s","equipmentCode":"%s","type":"%s","units":[{"code":"%s"%s%s}]}"""
                .formatted(id, equipment, type, unit, result == null ? "" : ",\"result\":\"" + result + "\"",
                        ngCode == null ? "" : ",\"ngCode\":\"" + ngCode + "\"");
    }

    private MockHttpServletResponse terminal(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(STATION).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode deviceEvent(String type, String equipment, String result, String unitCode) throws Exception {
        String unit = result == null ? "\"" + unitCode + "\""
                : "{\"code\":\"%s\",\"result\":\"%s\"}".formatted(unitCode, result);
        MockHttpServletResponse response = mvc.perform(post(EVENTS).contentType(MediaType.APPLICATION_JSON)
                .header("X-EIP-Token", IntegrationTest.EIP_TOKEN).content("""
                        {"event_id":"%s","event_type":"%s","equipment_code":"%s","payload":{"units":[%s]}}"""
                        .formatted(UUID.randomUUID(), type, equipment, unit))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    // ---------- 准备数据 ----------

    private void ensureDayAndNightShifts() throws Exception {
        JsonNode shifts = body(call(get(SHIFTS)), 200);
        if (shiftId(shifts, "D") != null && shiftId(shifts, "N") != null) {
            return;
        }
        List<String> items = new ArrayList<>();
        for (JsonNode s : shifts) {
            items.add(json.writeValueAsString(s));
        }
        if (shiftId(shifts, "D") == null) {
            items.add("""
                    {"code":"D","name":"白班","startTime":"08:00","endTime":"20:00","color":"#F5A623",
                     "breaks":[{"startTime":"12:00","endTime":"12:30"}]}""");
        }
        if (shiftId(shifts, "N") == null) {
            items.add("""
                    {"code":"N","name":"夜班","startTime":"20:00","endTime":"08:00","color":"#4C7CF3"}""");
        }
        body(call(put(SHIFTS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shifts\":[" + String.join(",", items) + "]}")), 200);
    }

    private static String shiftId(JsonNode shifts, String code) {
        for (JsonNode s : shifts) {
            if (code.equals(s.get("code").asString())) {
                return s.get("id").asString();
            }
        }
        return null;
    }

    private long team(String shiftCode, long operation) {
        long shift = jdbc.sql("select id from masterdata.work_shift where code = :c and not deleted")
                .param("c", shiftCode).query(Long.class).single();
        long id = jdbc.sql("""
                        insert into masterdata.team (code, name, shift_id, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, :n, :s, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("T")).param("n", "卷绕" + shiftCode).param("s", shift).query(Long.class).single();
        jdbc.sql("insert into masterdata.team_operation (team_id, operation_id) values (:t, :o)")
                .param("t", id).param("o", operation).update();
        return id;
    }

    private String teamCode(long team) {
        return jdbc.sql("select code from masterdata.team where id = :id").param("id", team).query(String.class).single();
    }

    /** 新建一个人员，工牌号随机；level 不为空时给卷绕技能（validTo 为空表示长期有效）。返回工牌号 */
    private String employee(Integer level, LocalDate validTo) {
        String badge = code("B");
        long id = jdbc.sql("""
                        insert into masterdata.employee (employee_no, name, badge_no, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:no, :name, :badge, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("no", code("E")).param("name", "员工" + badge).param("badge", badge)
                .query(Long.class).single();
        if (level != null) {
            jdbc.sql("""
                            insert into masterdata.employee_skill (employee_id, operation_id, level, valid_to)
                            values (:e, :o, :l, :to)""")
                    .param("e", id).param("o", opWind).param("l", level).param("to", validTo).update();
        }
        return badge;
    }

    private void activate(String equipmentCode) throws Exception {
        JsonNode order = body(call(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":"%s","quantity":1000}""".formatted(cell))), 201);
        JsonNode detail = body(call(post(ORDERS + "/" + order.get("id").asString() + "/release")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"routes":{},"excluded":[],"version":%d}""".formatted(order.get("version").asInt()))), 200);
        JsonNode batch = detail.get("batches").get(0);
        long eq = jdbc.sql("select id from masterdata.equipment where code = :c").param("c", equipmentCode)
                .query(Long.class).single();
        body(call(post(ACTIVATIONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"equipmentIds":["%d"],"batchId":"%s"}""".formatted(eq, batch.get("id").asString()))), 200);
    }

    private String material(String name, String unit, String group) throws Exception {
        String groupId = jdbc.sql("""
                        select id from masterdata.material_group where code = :code and parent_id is null and not deleted""")
                .param("code", group).query(String.class).single();
        return body(call(post(MATERIALS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","groupId":"%s","unit":"%s","activate":true}"""
                .formatted(code("M"), name, groupId, unit))), 201).get("id").asString();
    }

    private long operation(String name) {
        return jdbc.sql("""
                        insert into masterdata.operation (code, names, status, created_by, created_at, updated_by, updated_at)
                        values (:c, cast(:n as jsonb), 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("OP")).param("n", "{\"zh-CN\":\"" + name + "\"}").query(Long.class).single();
    }

    private long plant(String kind, Long parent, Long workshop, String lineType, Long operation) {
        return jdbc.sql("""
                        insert into masterdata.plant_unit (kind, code, name, parent_id, workshop_id, line_type,
                            operation_id, status, created_by, created_at, updated_by, updated_at)
                        values (:k, :c, :n, :p, :w, :lt, :op, 'DRAFT', 'test', now(), 'test', now()) returning id""")
                .param("k", kind).param("c", code(kind.substring(0, 2))).param("n", kind).param("p", parent)
                .param("w", workshop).param("lt", lineType).param("op", operation).query(Long.class).single();
    }

    private String stationCode(long id) {
        return jdbc.sql("select code from masterdata.plant_unit where id = :id").param("id", id)
                .query(String.class).single();
    }

    private String equipment(long model, long station) {
        String c = code("EQ");
        long id = jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:c, '设备', :m, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", c).param("m", model).query(Long.class).single();
        jdbc.sql("insert into masterdata.equipment_station (equipment_id, station_id) values (:e, :s)")
                .param("e", id).param("s", station).update();
        return c;
    }

    private void route(String product, long[] operations, long line) {
        long route = jdbc.sql("""
                        insert into masterdata.route (product_id, revision, names, status, created_by, created_at,
                            updated_by, updated_at)
                        values (:p, 'A', '{"zh-CN":"流程"}', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("p", Long.parseLong(product)).query(Long.class).single();
        long branch = jdbc.sql("""
                        insert into masterdata.route_branch (route_id, kind, sort_order) values (:r, 'SEGMENT', 0)
                        returning id""")
                .param("r", route).query(Long.class).single();
        jdbc.sql("insert into masterdata.route_line (branch_id, line_id, route_id) values (:b, :l, :r)")
                .param("b", branch).param("l", line).param("r", route).update();
        for (int i = 0; i < operations.length; i++) {
            jdbc.sql("""
                            insert into masterdata.route_step (route_id, branch_id, operation_id, seq, yield_percent, wip_unit)
                            values (:r, :b, :o, :s, 99, 'pcs')""")
                    .param("r", route).param("b", branch).param("o", operations[i]).param("s", i + 1).update();
        }
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(PLANNER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private String errorCode(MockHttpServletResponse response, int expectedStatus) throws Exception {
        return body(response, expectedStatus).get("code").asString();
    }
}
