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
 * 区域（环境区）的接口测试：主数据的标准规则，加上环境标准和"工位按有效期属于区域"的规则。
 */
@IntegrationTest
class EnvZoneApiTests {

    private static final String URL = "/api/masterdata/env-zones";
    private static final String PLANT = "/api/masterdata/plant-units";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.envZone.read", () -> "masterdata.envZone.create", () -> "masterdata.envZone.edit",
            () -> "masterdata.envZone.delete", () -> "masterdata.plant.read", () -> "masterdata.plant.create",
            () -> "masterdata.plant.edit");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(() -> "masterdata.envZone.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    private long site;
    private long line;
    private long shop;

    /** 准备一个启用的厂区、工段、产线、车间。 */
    @BeforeEach
    void prepare() throws Exception {
        site = plant("SITE", null, null, ",\"activate\":true");
        long area = plant("AREA", site, null, ",\"activate\":true");
        line = plant("LINE", area, null, ",\"lineType\":\"PRODUCTION\",\"activate\":true");
        shop = plant("WORKSHOP", site, null, ",\"activate\":true");
    }

    @Test
    void 新建_查询_修改_删除_环境标准可以只填一部分() throws Exception {
        String code = newCode();
        JsonNode created = body(create(code, site, """
                {"dewPointMax":-40,"temperatureMin":20,"temperatureMax":26,"particleMax":3520000}"""), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("status").asString()).isEqualTo("DRAFT");
        assertThat(created.get("limits").get("dewPointMax").asDouble()).isEqualTo(-40);
        assertThat(created.get("limits").get("dewPointMin").isNull()).isTrue();
        assertThat(created.get("limits").get("particleMax").asLong()).as("粉尘颗粒度上限").isEqualTo(3520000);
        assertThat(body(call(VIEWER, get(URL)), 200).findValuesAsString("code")).contains(code);

        JsonNode updated = body(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"一号干燥房","siteId":%d,"limits":{"dewPointMax":-45},"version":0}"""
                .formatted(code, site))), 200);
        assertThat(updated.get("name").asString()).isEqualTo("一号干燥房");
        // 清空的上下限保存为空
        assertThat(updated.get("limits").get("temperatureMin").isNull()).isTrue();

        assertThat(call(MANAGER, delete(URL + "/" + id)).getStatus()).isEqualTo(204);
        List<String> actions = jdbc.sql("""
                        select action from platform.audit_log
                        where entity_type = 'masterdata.env_zone' and entity_id = :id order by id""")
                .param("id", String.valueOf(id)).query(String.class).list();
        assertThat(actions).containsExactly("CREATE", "UPDATE", "DELETE");
    }

    @Test
    void 下限不能大于上限_厂区必须启用() throws Exception {
        assertThat(body(create(newCode(), site, "{\"humidityMin\":10,\"humidityMax\":5}"), 400)
                .get("message").asString()).isEqualTo("环境标准的下限不能大于上限");
        long draftSite = plant("SITE", null, null, "");
        assertThat(body(create(newCode(), draftSite, "{}"), 400).get("code").asString())
                .isEqualTo("masterdata.envZone.siteNotActive");
        assertThat(body(create("含 空格", site, "{\"humidityMax\":101,\"particleMax\":-1}"), 400).get("fieldErrors")
                .findValuesAsString("field")).containsExactlyInAnyOrder("code", "limits.humidityMax", "limits.particleMax");
        assertThat(call(VIEWER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(createBody(newCode(), site, "{}"))).getStatus()).isEqualTo(403);
    }

    @Test
    void 工位按有效期移入移出_同一时间只能在一个区域里() throws Exception {
        long zoneA = body(create(newCode(), site, "{}"), 201).get("id").asLong();
        long zoneB = body(create(newCode(), site, "{}"), 201).get("id").asLong();
        long station = plant("STATION", line, shop, ",\"activate\":true");
        long draftStation = plant("STATION", line, shop, "");
        // 只有区域权限也能取到选项：启用的厂区、同一厂区里启用的工位
        assertThat(body(call(VIEWER, get(URL + "/sites")), 200).findValues("id").stream().map(JsonNode::asLong))
                .contains(site);
        List<Long> options = body(call(VIEWER, get(URL + "/" + zoneA + "/station-options")), 200).findValues("id")
                .stream().map(JsonNode::asLong).toList();
        assertThat(options).contains(station).doesNotContain(draftStation);

        JsonNode inA = body(add(zoneA, station, "2026-01-01T00:00:00Z"), 200);
        assertThat(inA).hasSize(1);
        assertThat(inA.get(0).get("validTo").isNull()).isTrue();
        assertThat(body(call(VIEWER, get(URL + "/" + zoneA)), 200).get("stationCount").asInt()).isEqualTo(1);

        // 还在 A 里，不能再移入 B
        assertThat(body(add(zoneB, station, "2026-03-01T00:00:00Z"), 409).get("code").asString())
                .isEqualTo("masterdata.envZone.stationInOtherZone");

        // 从 A 移出（3 月 1 日），再移入 B
        long coverage = inA.get(0).get("id").asLong();
        assertThat(body(call(MANAGER, post(URL + "/" + zoneA + "/stations/" + coverage + "/end")
                .contentType(MediaType.APPLICATION_JSON).content("{\"validTo\":\"2025-12-01T00:00:00Z\"}")), 400)
                .get("code").asString()).isEqualTo("masterdata.envZone.endBeforeStart");
        JsonNode ended = body(call(MANAGER, post(URL + "/" + zoneA + "/stations/" + coverage + "/end")
                .contentType(MediaType.APPLICATION_JSON).content("{\"validTo\":\"2026-03-01T00:00:00Z\"}")), 200);
        assertThat(ended.get(0).get("validTo").isNull()).isFalse();
        // 和 A 的记录时间段重叠（2 月）不行，从 3 月 1 日开始可以
        assertThat(add(zoneB, station, "2026-02-01T00:00:00Z").getStatus()).isEqualTo(409);
        assertThat(add(zoneB, station, "2026-03-01T00:00:00Z").getStatus()).isEqualTo(200);
        assertThat(body(call(VIEWER, get(URL + "/" + zoneA)), 200).get("stationCount").asInt()).isZero();

        // 录错的记录可以删掉
        JsonNode inB = body(call(VIEWER, get(URL + "/" + zoneB + "/stations")), 200);
        assertThat(body(call(MANAGER, delete(URL + "/" + zoneB + "/stations/" + inB.get(0).get("id").asLong())), 200))
                .isEmpty();
    }

    @Test
    void 只能移入启用的同一厂区的工位() throws Exception {
        long zone = body(create(newCode(), site, "{}"), 201).get("id").asLong();
        long draft = plant("STATION", line, shop, "");
        assertThat(body(add(zone, draft, "2026-01-01T00:00:00Z"), 400).get("code").asString())
                .isEqualTo("masterdata.envZone.stationNotActive");

        long otherSite = plant("SITE", null, null, ",\"activate\":true");
        long otherZone = body(create(newCode(), otherSite, "{}"), 201).get("id").asLong();
        long station = plant("STATION", line, shop, ",\"activate\":true");
        assertThat(body(add(otherZone, station, "2026-01-01T00:00:00Z"), 400).get("code").asString())
                .isEqualTo("masterdata.envZone.stationOtherSite");
    }

    @Test
    void 启用后不能删除_不能换厂区() throws Exception {
        String code = newCode();
        long zone = body(create(code, site, "{}"), 201).get("id").asLong();
        assertThat(call(MANAGER, post(URL + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + zone + "]}")).getStatus()).isEqualTo(204);
        assertThat(body(call(MANAGER, delete(URL + "/" + zone)), 409).get("code").asString())
                .isEqualTo("platform.status.deleteNotDraft");
        long otherSite = plant("SITE", null, null, ",\"activate\":true");
        assertThat(body(call(MANAGER, put(URL + "/" + zone).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"x","siteId":%d,"limits":{},"version":1}"""
                .formatted(code, otherSite))), 400).get("code").asString())
                .isEqualTo("masterdata.envZone.siteLocked");
    }

    // ---------- 工具 ----------

    private static String newCode() {
        return "EZ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String createBody(String code, long siteId, String limits) {
        return """
                {"code":"%s","name":"区域","siteId":%d,"limits":%s}"""
                .formatted(code, siteId, limits);
    }

    private MockHttpServletResponse create(String code, long siteId, String limits) throws Exception {
        return call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(createBody(code, siteId, limits)));
    }

    private MockHttpServletResponse add(long zone, long station, String from) throws Exception {
        return call(MANAGER, post(URL + "/" + zone + "/stations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"stationIds\":[" + station + "],\"validFrom\":\"" + from + "\"}"));
    }

    /** 建一个工厂结构节点，返回 ID。extra 以逗号开头，例如 ,"activate":true */
    private long plant(String kind, Long parentId, Long workshopId, String extra) throws Exception {
        String code = "PZ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MockHttpServletResponse response = call(MANAGER, post(PLANT).contentType(MediaType.APPLICATION_JSON).content("""
                {"kind":"%s","code":"%s","name":"%s","parentId":%s,"workshopId":%s%s}"""
                .formatted(kind, code, code, parentId, workshopId, extra)));
        return body(response, 201).get("id").asLong();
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
