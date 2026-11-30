package com.wisdytech.mes.equipment;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.equipment.downtime.DowntimeService;
import com.wisdytech.mes.masterdata.ProductionCalendar;
import com.wisdytech.mes.platform.SiteProfile;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 设备运行状态与停机的接口测试（2026-11-29）：设备上报状态生成停机、待机→停机算同一次、短停自动归类、
 * 乱序上报只当心跳、心跳超时改通讯中断、选原因、人工补录（时间不能重叠、只有人工的能改删）、转维修、
 * 停机原因（系统原因锁定、停用后不能选）、统计、权限。
 */
@IntegrationTest
class DowntimeApiTests {

    private static final String STATES = "/eip/v1/equipment-states";
    private static final String DOWNTIMES = "/api/equipment/downtimes";
    private static final String REASONS = "/api/equipment/downtime-reasons";
    private static final String BOARD = "/api/equipment/run-states";
    private static final RequestPostProcessor LEADER = user("dtlead").authorities(
            () -> "equipment.downtime.read", () -> "equipment.downtime.create", () -> "equipment.downtime.edit",
            () -> "equipment.downtime.delete", () -> "equipment.downtime.classify",
            () -> "equipment.downtimeReason.read", () -> "equipment.downtimeReason.create",
            () -> "equipment.downtimeReason.edit", () -> "equipment.runState.read",
            () -> "equipment.repair.read", () -> "equipment.repair.create");
    private static final RequestPostProcessor VIEWER = user("dtview").authorities(() -> "equipment.downtime.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DowntimeService service;

    @Autowired
    ProductionCalendar calendar;

    @Autowired
    SiteProfile site;

    long model;
    long eq;
    String eqCode;

    @BeforeEach
    void setUp() {
        model = jdbc.sql("""
                        insert into masterdata.equipment_model (code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values (:c, '卷绕机', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("MD")).query(Long.class).single();
        eqCode = code("EQ");
        eq = jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, asset_status, status, created_by,
                            created_at, updated_by, updated_at)
                        values (:c, '卷绕机', :m, 'IN_USE', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", eqCode).param("m", model).query(Long.class).single();
    }

    @Test
    void 状态上报_待机转停机算一次_恢复运行结束_短停自动归类_乱序只当心跳() throws Exception {
        OffsetDateTime t0 = OffsetDateTime.now().minusHours(2).truncatedTo(ChronoUnit.SECONDS);
        assertThat(report(eqCode, "RUN", null, t0).get("ok").asBoolean()).isTrue();
        // 第一次停：待机 → 停机（带报警）→ 运行，30 分钟，同一条停机
        report(eqCode, "IDLE", null, t0.plusMinutes(10));
        report(eqCode, "DOWN", "E102", t0.plusMinutes(15));
        JsonNode open = only(search("?equipmentId=" + eq + "&open=true"));
        assertThat(open.get("deviceState").asString()).isEqualTo("DOWN");
        assertThat(open.get("alarmCode").asString()).isEqualTo("E102");
        report(eqCode, "RUN", null, t0.plusMinutes(40));
        JsonNode first = body(call(get(DOWNTIMES + "/" + open.get("id").asString())), 200);
        assertThat(first.get("durationSeconds").asLong()).isEqualTo(30 * 60);
        assertThat(first.get("source").asString()).isEqualTo("AUTO");
        // 30 分钟不是短停：开始时刻是计划生产时间就等人选原因，否则自动归为计划停机
        boolean planned = calendar.isPlannedProduction(null,
                t0.plusMinutes(10).atZoneSameInstant(site.current().timeZone()).toLocalDateTime());
        if (planned) {
            assertThat(first.get("reasonId").isNull()).isTrue();
        } else {
            assertThat(first.get("category").asString()).isEqualTo("PLANNED");
            assertThat(first.get("autoClassified").asBoolean()).isTrue();
        }

        // 第二次停：2 分钟，自动归为短停
        report(eqCode, "IDLE", null, t0.plusMinutes(50));
        report(eqCode, "RUN", null, t0.plusMinutes(52));
        JsonNode minor = search("?equipmentId=" + eq + "&category=MINOR_STOP").get("items").get(0);
        assertThat(minor.get("durationSeconds").asLong()).isEqualTo(120);
        assertThat(minor.get("autoClassified").asBoolean()).isTrue();

        // 比当前状态还早的上报：只当心跳
        JsonNode stale = report(eqCode, "DOWN", null, t0.plusMinutes(30));
        assertThat(stale.get("stale").asBoolean()).isTrue();
        assertThat(search("?equipmentId=" + eq).get("total").asInt()).isEqualTo(2);

        // 不认识的设备、错误的状态
        assertThat(report("NO-SUCH-" + eqCode, "RUN", null, t0).get("error_code").asString())
                .isEqualTo("equipment.eip.unknownEquipment");
        MockHttpServletResponse bad = mvc.perform(post(STATES).header("X-EIP-Token", IntegrationTest.EIP_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"equipment_code":"%s","state":"OFFLINE"}""".formatted(eqCode))).andReturn().getResponse();
        assertThat(json.readTree(bad.getContentAsString(StandardCharsets.UTF_8)).get("error_code").asString())
                .isEqualTo("equipment.eip.invalid");
        // 没有令牌
        assertThat(mvc.perform(post(STATES).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getStatus()).isEqualTo(401);

        // 看板和时间线
        JsonNode board = body(call(get(BOARD + "?keyword=" + eqCode)), 200);
        assertThat(board.get(0).get("state").asString()).isEqualTo("RUN");
        JsonNode timeline = body(call(get(BOARD + "/" + eq + "/timeline?day="
                + t0.atZoneSameInstant(site.current().timeZone()).toLocalDate())), 200);
        assertThat(timeline.size()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void 心跳超时改通讯中断_恢复后结束停机() throws Exception {
        OffsetDateTime t0 = OffsetDateTime.now().minusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
        report(eqCode, "RUN", null, t0);
        // 模拟 10 分钟没收到心跳
        OffsetDateTime lastSeen = OffsetDateTime.now().minusMinutes(10).truncatedTo(ChronoUnit.SECONDS);
        jdbc.sql("update equipment.equipment_state set last_seen_at = :t where equipment_id = :id")
                .param("t", lastSeen).param("id", eq).update();
        assertThat(service.markOffline()).isGreaterThanOrEqualTo(1);
        JsonNode board = body(call(get(BOARD + "?keyword=" + eqCode)), 200);
        assertThat(board.get(0).get("state").asString()).isEqualTo("OFFLINE");
        JsonNode open = only(search("?equipmentId=" + eq + "&open=true"));
        assertThat(open.get("deviceState").asString()).isEqualTo("OFFLINE");
        assertThat(OffsetDateTime.parse(open.get("startAt").asString()).isEqual(lastSeen)).isTrue();
        // 再跑一次不会重复
        service.markOffline();
        assertThat(search("?equipmentId=" + eq).get("total").asInt()).isEqualTo(1);
        // 恢复运行
        report(eqCode, "RUN", null, OffsetDateTime.now());
        assertThat(search("?equipmentId=" + eq + "&open=true").get("total").asInt()).isZero();
    }

    @Test
    void 选原因_人工补录_转维修_原因维护_权限() throws Exception {
        long fault = reasonId("FAULT");
        // 还没结束的不能选原因
        OffsetDateTime t0 = OffsetDateTime.now().minusHours(1).truncatedTo(ChronoUnit.SECONDS);
        report(eqCode, "DOWN", "E7", t0);
        JsonNode open = only(search("?equipmentId=" + eq + "&open=true"));
        assertThat(error(call(post(DOWNTIMES + "/classify").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":["%s"],"reasonId":"%d"}""".formatted(open.get("id").asString(), fault)))))
                .isEqualTo("equipment.downtime.stillOpen");
        // 停着就可以转维修，只能转一次
        JsonNode repaired = body(call(post(DOWNTIMES + "/" + open.get("id").asString() + "/repair")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"title":"卷针卡死"}""")), 200);
        assertThat(repaired.get("repairOrderCode").asString()).startsWith("RO");
        JsonNode order = body(call(get("/api/equipment/repairs/" + repaired.get("repairOrderId").asString())), 200);
        assertThat(order.get("order").get("source").asString()).isEqualTo("DOWNTIME");
        assertThat(order.get("order").get("stopped").asBoolean()).isTrue();
        assertThat(order.get("order").get("description").asString()).contains("E7");
        assertThat(error(call(post(DOWNTIMES + "/" + open.get("id").asString() + "/repair")
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}"))))
                .isEqualTo("equipment.downtime.alreadyRepaired");
        report(eqCode, "RUN", null, t0.plusMinutes(20));
        JsonNode classified = body(call(post(DOWNTIMES + "/classify").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":["%s"],"reasonId":"%d","remark":"卷针更换"}""".formatted(open.get("id").asString(), fault))), 200);
        assertThat(classified.get(0).get("category").asString()).isEqualTo("FAULT");
        assertThat(classified.get(0).get("autoClassified").asBoolean()).isFalse();
        // 自动的不能改时间、不能删
        assertThat(error(call(delete(DOWNTIMES + "/" + open.get("id").asString()))))
                .isEqualTo("equipment.downtime.notManual");

        // 人工补录：另一台没接采集的设备
        long other = jdbc.sql("""
                        insert into masterdata.equipment (code, name, model_id, asset_status, status, created_by,
                            created_at, updated_by, updated_at)
                        values (:c, '除湿机', :m, 'IN_USE', 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("EQ")).param("m", model).query(Long.class).single();
        OffsetDateTime s = OffsetDateTime.now(ZoneOffset.UTC).minusHours(5).truncatedTo(ChronoUnit.MINUTES);
        JsonNode manual = body(call(post(DOWNTIMES).contentType(MediaType.APPLICATION_JSON).content(manualBody(
                other, s, s.plusMinutes(45), fault, null))), 201);
        assertThat(manual.get("source").asString()).isEqualTo("MANUAL");
        assertThat(manual.get("durationSeconds").asLong()).isEqualTo(45 * 60);
        // 时间重叠
        assertThat(error(call(post(DOWNTIMES).contentType(MediaType.APPLICATION_JSON).content(manualBody(
                other, s.plusMinutes(30), s.plusMinutes(60), fault, null)))))
                .isEqualTo("equipment.downtime.overlap");
        // 结束不晚于开始
        assertThat(error(call(post(DOWNTIMES).contentType(MediaType.APPLICATION_JSON).content(manualBody(
                other, s.plusHours(2), s.plusHours(2), fault, null))))).isEqualTo("equipment.downtime.timeInvalid");
        // 修改、版本冲突、删除
        JsonNode updated = body(call(put(DOWNTIMES + "/" + manual.get("id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(manualBody(other, s, s.plusMinutes(60), fault,
                        manual.get("version").asInt()))), 200);
        assertThat(updated.get("durationSeconds").asLong()).isEqualTo(3600);
        assertThat(call(put(DOWNTIMES + "/" + manual.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content(manualBody(other, s, s.plusMinutes(50), fault, manual.get("version").asInt())))
                .getStatus()).isEqualTo(409);
        assertThat(call(delete(DOWNTIMES + "/" + manual.get("id").asString())).getStatus()).isEqualTo(204);
        assertThat(search("?equipmentId=" + other).get("total").asInt()).isZero();

        // 原因维护：系统原因锁定；新原因停用后不能选
        long minor = reasonId("MINOR_STOP");
        assertThat(error(call(post(REASONS + "/" + minor + "/deactivate")))).isEqualTo("equipment.downtimeReason.systemLocked");
        String rc = code("R");
        JsonNode created = body(call(post(REASONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"缺人","en-US":"No operator"},"category":"OTHER","sortOrder":95}"""
                .formatted(rc))), 201);
        assertThat(error(call(post(REASONS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"重复"},"category":"OTHER"}""".formatted(rc.toLowerCase())))))
                .isEqualTo("equipment.downtimeReason.codeExists");
        body(call(post(REASONS + "/" + created.get("id").asString() + "/deactivate")), 200);
        assertThat(error(call(post(DOWNTIMES).contentType(MediaType.APPLICATION_JSON).content(manualBody(
                other, s, s.plusMinutes(10), created.get("id").asLong(), null)))))
                .isEqualTo("equipment.downtime.reasonInactive");

        // 只读的人不能选原因
        assertThat(mvc.perform(post(DOWNTIMES + "/classify").with(VIEWER).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"ids":["%s"],"reasonId":"%d"}""".formatted(open.get("id").asString(), fault)))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void 统计_按大类汇总_故障次数_MTTR() throws Exception {
        OffsetDateTime t0 = OffsetDateTime.now().minusHours(3).truncatedTo(ChronoUnit.SECONDS);
        report(eqCode, "RUN", null, t0);
        report(eqCode, "DOWN", null, t0.plusMinutes(10));
        report(eqCode, "RUN", null, t0.plusMinutes(40));
        report(eqCode, "DOWN", null, t0.plusMinutes(60));
        report(eqCode, "RUN", null, t0.plusMinutes(80));
        long fault = reasonId("FAULT");
        JsonNode items = search("?equipmentId=" + eq).get("items");
        StringBuilder ids = new StringBuilder();
        items.forEach(i -> ids.append(ids.isEmpty() ? "" : ",").append('"').append(i.get("id").asString()).append('"'));
        body(call(post(DOWNTIMES + "/classify").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids":[%s],"reasonId":"%d"}""".formatted(ids, fault))), 200);
        LocalDate day = LocalDate.now(site.current().timeZone());
        JsonNode stats = body(call(get(DOWNTIMES + "/stats?from=" + day.minusDays(1) + "&to=" + day)), 200);
        JsonNode row = null;
        for (JsonNode r : stats) {
            if (r.get("equipmentCode").asString().equals(eqCode)) {
                row = r;
            }
        }
        assertThat(row).isNotNull();
        assertThat(row.get("faultCount").asLong()).isEqualTo(2);
        assertThat(row.get("minutesByCategory").get("FAULT").asLong()).isEqualTo(50);
        assertThat(row.get("mttrMinutes").asDouble()).isEqualTo(25.0);
        assertThat(row.get("lossMinutes").asLong()).isEqualTo(50);
        // 范围太长
        assertThat(error(call(get(DOWNTIMES + "/stats?from=" + day.minusDays(100) + "&to=" + day))))
                .isEqualTo("equipment.downtime.rangeInvalid");
    }

    // ---------- 工具 ----------

    private JsonNode report(String code, String state, String alarm, OffsetDateTime time) throws Exception {
        String body = """
                {"equipment_code":"%s","state":"%s"%s,"device_time":"%s"}""".formatted(code, state,
                alarm == null ? "" : ",\"alarm_code\":\"" + alarm + "\"", time);
        MockHttpServletResponse r = mvc.perform(post(STATES).header("X-EIP-Token", IntegrationTest.EIP_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return json.readTree(r.getContentAsString(StandardCharsets.UTF_8));
    }

    private static String manualBody(long equipmentId, OffsetDateTime start, OffsetDateTime end, long reason,
                                     Integer version) {
        return """
                {"equipmentId":"%d","startAt":"%s","endAt":"%s","reasonId":"%d","remark":"补录"%s}"""
                .formatted(equipmentId, start, end, reason, version == null ? "" : ",\"version\":" + version);
    }

    private long reasonId(String code) {
        return jdbc.sql("select id from equipment.downtime_reason where code = :c").param("c", code)
                .query(Long.class).single();
    }

    private JsonNode search(String query) throws Exception {
        return body(call(get(DOWNTIMES + query)), 200);
    }

    private static JsonNode only(JsonNode page) {
        assertThat(page.get("total").asInt()).isEqualTo(1);
        return page.get("items").get(0);
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8)).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(LEADER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(expectedStatus);
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        return content.isEmpty() ? json.readTree("null") : json.readTree(content);
    }
}
