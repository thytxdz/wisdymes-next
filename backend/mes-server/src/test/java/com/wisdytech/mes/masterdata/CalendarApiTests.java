package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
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
 * 生产日历的接口测试（2026-11-24 决策）：周模板只记不生产的格子；产线例外 &gt; 全厂例外 &gt; 周模板；
 * 计划生产时间 = 班次 − 休息 − 停线时段；停线时段可以全厂或指定产线。
 */
@IntegrationTest
class CalendarApiTests {

    private static final String URL = "/api/masterdata/calendar";
    private static final String SHIFTS = "/api/masterdata/shifts";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.calendar.read", () -> "masterdata.calendar.edit",
            () -> "masterdata.shift.read", () -> "masterdata.shift.edit");
    /** 2030-01-07 是周一，用将来的日期，不和别的测试冲突 */
    private static final String MONDAY = "2030-01-07";
    private static final String SUNDAY = "2030-01-13";

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    String day;
    String night;
    long line;

    @BeforeEach
    void setUp() throws Exception {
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
        long site = jdbc.sql("""
                        insert into masterdata.plant_unit (kind, code, name, status, created_by, created_at, updated_by,
                            updated_at)
                        values ('SITE', :c, '厂区', 'DRAFT', 'test', now(), 'test', now()) returning id""")
                .param("c", code("S")).query(Long.class).single();
        line = jdbc.sql("""
                        insert into masterdata.plant_unit (kind, code, name, parent_id, line_type, status, created_by,
                            created_at, updated_by, updated_at)
                        values ('LINE', :c, '产线', :p, 'PRODUCTION', 'DRAFT', 'test', now(), 'test', now()) returning id""")
                .param("c", code("L")).param("p", site).query(Long.class).single();
    }

    @AfterEach
    void tearDown() throws Exception {
        // 周模板是全厂的，恢复成每天都开
        body(call(put(URL + "/week-template").contentType(MediaType.APPLICATION_JSON).content("{\"offs\":[]}")), 200);
        jdbc.sql("delete from masterdata.calendar_exception where work_date between '2030-01-01' and '2030-01-31'")
                .update();
    }

    @Test
    void 周模板_全厂例外_产线例外_优先级和恢复默认() throws Exception {
        // 周日夜班不开
        JsonNode template = body(call(put(URL + "/week-template").contentType(MediaType.APPLICATION_JSON)
                .content("{\"offs\":[{\"weekday\":7,\"shiftId\":\"%s\"}]}".formatted(night))), 200);
        assertThat(template.get("offs").size()).isEqualTo(1);

        JsonNode week = body(call(get(URL + "?from=" + MONDAY + "&to=" + SUNDAY)), 200);
        assertThat(week.get("days").size()).isEqualTo(7);
        JsonNode sunday = week.get("days").get(6);
        assertThat(shift(sunday, night).get("working").asBoolean()).isFalse();
        assertThat(shift(sunday, night).get("source").asString()).isEqualTo("TEMPLATE");
        assertThat(shift(sunday, day).get("working").asBoolean()).isTrue();

        // 全厂：周一白班放假
        body(call(put(URL + "/days").contentType(MediaType.APPLICATION_JSON).content("""
                {"dates":["%s"],"shifts":[{"shiftId":"%s","working":false}],"remark":"元旦调休"}"""
                .formatted(MONDAY, day))), 200);
        // 这条线：周一白班加班
        body(call(put(URL + "/days").contentType(MediaType.APPLICATION_JSON).content("""
                {"lineId":"%d","dates":["%s"],"shifts":[{"shiftId":"%s","working":true}]}"""
                .formatted(line, MONDAY, day))), 200);

        JsonNode site = shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY)), 200).get("days").get(0), day);
        assertThat(site.get("working").asBoolean()).isFalse();
        assertThat(site.get("source").asString()).isEqualTo("SITE");
        assertThat(site.get("remark").asString()).isEqualTo("元旦调休");
        assertThat(site.get("plannedMinutes").asInt()).isZero();
        JsonNode lineView = shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY + "&lineId=" + line)), 200)
                .get("days").get(0), day);
        assertThat(lineView.get("working").asBoolean()).isTrue();
        assertThat(lineView.get("source").asString()).isEqualTo("LINE");

        // 恢复默认：删掉全厂例外
        body(call(put(URL + "/days").contentType(MediaType.APPLICATION_JSON).content("""
                {"dates":["%s"],"shifts":[{"shiftId":"%s","working":null}]}""".formatted(MONDAY, day))), 200);
        site = shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY)), 200).get("days").get(0), day);
        assertThat(site.get("working").asBoolean()).isTrue();
        assertThat(site.get("source").asString()).isEqualTo("TEMPLATE");

        // 一次最多查 62 天
        assertThat(error(call(get(URL + "?from=2030-01-01&to=2030-06-01")))).isEqualTo("masterdata.calendar.rangeInvalid");
    }

    @Test
    void 停线时段_扣掉计划时间_全厂或指定产线_原因要在字典里() throws Exception {
        int before = shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY)), 200).get("days").get(0), day)
                .get("plannedMinutes").asInt();
        // 停线时间按工厂时区的当地时间填：周一 08:00～12:00 全厂保养
        JsonNode downtime = body(call(post(URL + "/downtimes").contentType(MediaType.APPLICATION_JSON).content("""
                {"startAt":"%sT08:00:00","endAt":"%sT12:00:00","reason":"MAINTENANCE","remark":"半天保养"}"""
                .formatted(MONDAY, MONDAY))), 201);
        assertThat(downtime.get("allLines").asBoolean()).isTrue();
        assertThat(downtime.get("minutes").asInt()).isEqualTo(240);
        JsonNode dayShift = shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY)), 200).get("days").get(0), day);
        assertThat(dayShift.get("plannedMinutes").asInt()).isEqualTo(before - 240);
        assertThat(dayShift.get("downtimeMinutes").asInt()).isEqualTo(240);

        // 改成只停这条线：全厂视图不扣，这条线的视图扣
        JsonNode changed = body(call(put(URL + "/downtimes/" + downtime.get("id").asString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"startAt":"%sT08:00:00","endAt":"%sT12:00:00","allLines":false,"lineIds":["%d"],
                         "reason":"STOCKTAKE","version":%d}"""
                        .formatted(MONDAY, MONDAY, line, downtime.get("version").asInt()))), 200);
        assertThat(changed.get("lines").get(0).get("id").asLong()).isEqualTo(line);
        assertThat(shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY)), 200).get("days").get(0), day)
                .get("plannedMinutes").asInt()).isEqualTo(before);
        assertThat(shift(body(call(get(URL + "?from=" + MONDAY + "&to=" + MONDAY + "&lineId=" + line)), 200)
                .get("days").get(0), day).get("plannedMinutes").asInt()).isEqualTo(before - 240);

        // 旧版本号再改：已被他人修改
        assertThat(call(put(URL + "/downtimes/" + downtime.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"startAt":"%sT08:00:00","endAt":"%sT10:00:00","reason":"STOCKTAKE","version":%d}"""
                        .formatted(MONDAY, MONDAY, downtime.get("version").asInt()))).getStatus()).isEqualTo(409);
        // 原因不在字典里、结束早于开始、只停部分产线却没选产线
        assertThat(error(call(post(URL + "/downtimes").contentType(MediaType.APPLICATION_JSON).content("""
                {"startAt":"%sT08:00:00","endAt":"%sT09:00:00","reason":"NO_SUCH"}""".formatted(MONDAY, MONDAY)))))
                .isEqualTo("masterdata.calendar.reasonInvalid");
        assertThat(error(call(post(URL + "/downtimes").contentType(MediaType.APPLICATION_JSON).content("""
                {"startAt":"%sT09:00:00","endAt":"%sT08:00:00","reason":"TRAINING"}""".formatted(MONDAY, MONDAY)))))
                .isEqualTo("masterdata.calendar.downtimeTimeInvalid");
        assertThat(error(call(post(URL + "/downtimes").contentType(MediaType.APPLICATION_JSON).content("""
                {"startAt":"%sT08:00:00","endAt":"%sT09:00:00","allLines":false,"reason":"TRAINING"}"""
                .formatted(MONDAY, MONDAY))))).isEqualTo("masterdata.calendar.linesRequired");

        JsonNode list = body(call(get(URL + "/downtimes?from=" + MONDAY + "&to=" + MONDAY)), 200);
        assertThat(list.valueStream().map(d -> d.get("id").asString()).toList())
                .contains(downtime.get("id").asString());
        assertThat(call(delete(URL + "/downtimes/" + downtime.get("id").asString())).getStatus()).isEqualTo(204);
        assertThat(body(call(get(URL + "/downtimes?from=" + MONDAY + "&to=" + MONDAY)), 200)
                .valueStream().map(d -> d.get("id").asString()).toList()).doesNotContain(downtime.get("id").asString());
    }

    @Test
    void 只有查看权限不能改() throws Exception {
        MockHttpServletResponse response = mvc.perform(put(URL + "/week-template")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"offs\":[]}")
                        .with(user("lisi").authorities(() -> "masterdata.calendar.read")).with(xsrf()))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(403);
    }

    // ---------- 工具 ----------

    private static JsonNode shift(JsonNode day, String shiftId) {
        for (JsonNode s : day.get("shifts")) {
            if (s.get("shiftId").asString().equals(shiftId)) {
                return s;
            }
        }
        throw new AssertionError("没有找到班次 " + shiftId);
    }

    private static String idOf(JsonNode list, String code) {
        for (JsonNode n : list) {
            if (n.get("code").asString().equals(code) && n.get("enabled").asBoolean()) {
                return n.get("id").asString();
            }
        }
        return null;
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
