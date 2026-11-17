package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.TestUsers;
import org.junit.jupiter.api.AfterEach;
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

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 系统配置框架（以"登录与安全设置"为例）：只存改过的值、按类型和范围检查、跨配置项的规则、恢复默认、
 * 按组授权、名称都有中英文。
 */
@IntegrationTest
class ConfigApiTests {

    private static final String URL = "/api/platform/config/platform.security";
    private static final String MIN_LENGTH = "platform.security.password.minLength";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "platform.security.read", () -> "platform.security.edit");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(() -> "platform.security.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    SystemConfig config;

    @AfterEach
    void restore() {
        TestUsers.resetConfig(jdbc, "platform.security.");
    }

    @Test
    void 没改过时是默认值_改了以后立即生效_恢复默认就删掉改过的值() throws Exception {
        JsonNode group = body(call(VIEWER, get(URL)), 200);
        JsonNode minLength = item(group, MIN_LENGTH);
        assertThat(minLength.get("value").asInt()).isEqualTo(8);
        assertThat(minLength.get("overridden").asBoolean()).isFalse();
        assertThat(group.get("canEdit").asBoolean()).isFalse();
        assertThat(config.integer(MIN_LENGTH)).isEqualTo(8);

        JsonNode saved = body(save(MIN_LENGTH, "10", null), 200);
        assertThat(item(saved, MIN_LENGTH).get("value").asInt()).isEqualTo(10);
        assertThat(item(saved, MIN_LENGTH).get("overridden").asBoolean()).isTrue();
        assertThat(config.integer(MIN_LENGTH)).isEqualTo(10);

        // 带着旧的版本号再保存：已被别人修改
        assertThat(body(save(MIN_LENGTH, "12", null), 409).get("code").asString())
                .isEqualTo("platform.data.staleVersion");

        JsonNode reset = body(call(MANAGER, post(URL + "/reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"keys\":[\"" + MIN_LENGTH + "\"]}")), 200);
        assertThat(item(reset, MIN_LENGTH).get("overridden").asBoolean()).isFalse();
        assertThat(config.integer(MIN_LENGTH)).isEqualTo(8);
        Integer audits = jdbc.sql("select count(*) from platform.audit_log where entity_type = 'platform.config' and entity_id = :k")
                .param("k", MIN_LENGTH).query(Integer.class).single();
        assertThat(audits).isGreaterThanOrEqualTo(2);
    }

    @Test
    void 超出范围_类型不对_跨配置项规则不满足时都不保存() throws Exception {
        assertThat(body(save(MIN_LENGTH, "0", null), 400).get("message").asString()).isEqualTo("请填写 1 到 64 之间的整数");
        assertThat(body(save(MIN_LENGTH, "\"abc\"", null), 400).get("code").asString())
                .isEqualTo("platform.config.badValue");
        assertThat(body(save("platform.security.password.enforcement", "\"SOMETIMES\"", null), 400)
                .get("code").asString()).isEqualTo("platform.config.badValue");

        MockHttpServletResponse rule = call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"items":[{"key":"platform.security.password.expiryDays","value":30},
                          {"key":"platform.security.password.expiryWarningDays","value":40}]}"""));
        assertThat(body(rule, 400).get("code").asString()).isEqualTo("platform.security.warningExceedsExpiry");
        assertThat(config.integer("platform.security.password.expiryDays")).isZero();
    }

    @Test
    void 只有查看权限不能修改_没有查看权限看不到这组配置() throws Exception {
        assertThat(save(MIN_LENGTH, "10", null, VIEWER).getStatus()).isEqualTo(403);
        RequestPostProcessor nobody = user("wangwu").authorities(() -> "masterdata.material.read");
        assertThat(call(nobody, get(URL)).getStatus()).isEqualTo(403);
        assertThat(body(call(nobody, get("/api/platform/config").param("standalone", "true")), 200).size()).isZero();
    }

    @Test
    void 每个配置项都有中英文名称和说明() throws Exception {
        for (String locale : new String[] {"zh-CN", "en-US"}) {
            for (String standalone : new String[] {"true", "false"}) {
                JsonNode groups = body(call(user("admin").authorities(() -> "platform.security.read"),
                        get("/api/platform/config").param("standalone", standalone)
                                .header("Accept-Language", locale)), 200);
                for (JsonNode group : groups) {
                    assertThat(group.get("label").asString()).doesNotStartWith("config.");
                    for (JsonNode section : group.get("sections")) {
                        assertThat(section.get("label").asString()).doesNotStartWith("config.");
                        for (JsonNode item : section.get("items")) {
                            assertThat(item.get("label").asString()).as(item.get("key").asString())
                                    .doesNotStartWith("config.");
                            assertThat(item.get("hint").asString()).as(item.get("key").asString())
                                    .doesNotStartWith("config.");
                            for (JsonNode option : item.get("options")) {
                                assertThat(option.get("label").asString()).doesNotStartWith("config.");
                            }
                        }
                    }
                }
            }
        }
    }

    private MockHttpServletResponse save(String key, String value, Integer version) throws Exception {
        return save(key, value, version, MANAGER);
    }

    private MockHttpServletResponse save(String key, String value, Integer version, RequestPostProcessor who)
            throws Exception {
        return call(who, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"items":[{"key":"%s","value":%s,"version":%s}]}""".formatted(key, value, version)));
    }

    private static JsonNode item(JsonNode group, String key) {
        for (JsonNode section : group.get("sections")) {
            for (JsonNode item : section.get("items")) {
                if (item.get("key").asString().equals(key)) {
                    return item;
                }
            }
        }
        throw new AssertionError("没有配置项 " + key);
    }

    private MockHttpServletResponse call(RequestPostProcessor who, AbstractMockHttpServletRequestBuilder<?> request)
            throws Exception {
        return mvc.perform(request.with(who).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
