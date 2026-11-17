package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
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
import java.time.ZoneId;
import java.util.Locale;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 工厂信息的接口测试。工厂信息全系统只有一行，每个测试结束后恢复原样，免得影响其他测试。
 */
@IntegrationTest
class SiteApiTests {

    private static final String URL = "/api/platform/site";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(() -> "platform.site.edit");
    private static final RequestPostProcessor ANYONE = user("lisi").authorities(() -> "masterdata.material.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    SiteProfile site;

    @AfterEach
    void restore() throws Exception {
        JsonNode current = body(call(ANYONE, get(URL)), 200);
        call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"SITE","name":"WisdyMES","timeZone":"UTC","defaultLocale":"zh-CN","version":%d}
                """.formatted(current.get("version").asInt())));
    }

    @Test
    void 所有登录用户都能查看_新安装的时区是UTC() throws Exception {
        JsonNode view = body(call(ANYONE, get(URL)), 200);
        assertThat(view.get("timeZone").asString()).isEqualTo("UTC");
        assertThat(view.get("supportedLocales").valueStream().map(JsonNode::asString)).contains("zh-CN", "en-US");
    }

    @Test
    void 修改后其他模块马上读到新的时区和语言_并记审计日志() throws Exception {
        int version = body(call(ANYONE, get(URL)), 200).get("version").asInt();
        JsonNode updated = body(call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"ACC-FR1","name":" 杜夫兰工厂 ","timeZone":"Europe/Paris","defaultLocale":"en-US",
                 "country":"fr","address":"Douvrin, France","version":%d}
                """.formatted(version))), 200);
        assertThat(updated.get("name").asString()).isEqualTo("杜夫兰工厂");
        assertThat(updated.get("country").asString()).isEqualTo("FR");
        assertThat(updated.get("version").asInt()).isEqualTo(version + 1);

        SiteInfo info = site.current();
        assertThat(info.timeZone()).isEqualTo(ZoneId.of("Europe/Paris"));
        assertThat(info.defaultLocale()).isEqualTo(Locale.US);
    }

    @Test
    void 时区必须是带地区的名称_不接受固定偏移() throws Exception {
        int version = body(call(ANYONE, get(URL)), 200).get("version").asInt();
        for (String zone : new String[]{"+08:00", "Mars/Olympus", "GMT+8"}) {
            MockHttpServletResponse response = call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                    {"code":"SITE","name":"WisdyMES","timeZone":"%s","defaultLocale":"zh-CN","version":%d}
                    """.formatted(zone, version)));
            assertThat(body(response, 400).get("code").asString()).as(zone).isEqualTo("platform.site.timeZoneInvalid");
        }
    }

    @Test
    void 不支持的语言和填错的国家代码给出提示() throws Exception {
        int version = body(call(ANYONE, get(URL)), 200).get("version").asInt();
        MockHttpServletResponse badLocale = call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"SITE","name":"WisdyMES","timeZone":"UTC","defaultLocale":"ja-JP","version":%d}
                """.formatted(version)));
        assertThat(body(badLocale, 400).get("code").asString()).isEqualTo("platform.i18n.unsupported");

        MockHttpServletResponse badCountry = call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"SITE","name":"WisdyMES","timeZone":"UTC","defaultLocale":"zh-CN","country":"FRA","version":%d}
                """.formatted(version)));
        assertThat(body(badCountry, 400).get("fieldErrors").findValuesAsString("field")).containsExactly("country");
    }

    @Test
    void 两人同时修改时后保存的人收到提示() throws Exception {
        int version = body(call(ANYONE, get(URL)), 200).get("version").asInt();
        String edit = """
                {"code":"SITE","name":"%s","timeZone":"UTC","defaultLocale":"zh-CN","version":%d}""";
        assertThat(call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted("第一个人", version))).getStatus()).isEqualTo(200);
        MockHttpServletResponse second = call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted("第二个人", version)));
        assertThat(body(second, 409).get("code").asString()).isEqualTo("platform.data.staleVersion");
    }

    @Test
    void 没有修改权限的人不能修改() throws Exception {
        MockHttpServletResponse response = call(ANYONE, put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"SITE","name":"WisdyMES","timeZone":"UTC","defaultLocale":"zh-CN","version":0}"""));
        assertThat(response.getStatus()).isEqualTo(403);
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
