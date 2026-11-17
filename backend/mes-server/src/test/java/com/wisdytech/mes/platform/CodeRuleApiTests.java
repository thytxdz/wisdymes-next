package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.TestDeclarations;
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
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 编码规则框架：同时取号不重号、按工厂时区和换日时间算生产日、用完报错、改格式、预览、恢复默认。
 */
@IntegrationTest
class CodeRuleApiTests {

    private static final String RULE = TestDeclarations.INSPECTION_RULE;
    private static final String URL = "/api/platform/code-rules/" + RULE;
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "test.codeRule.read", () -> "test.codeRule.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    CodeGenerator generator;

    @Autowired
    SiteProfile site;

    @AfterEach
    void clean() {
        jdbc.sql("delete from platform.code_rule_format where rule_code = :r").param("r", RULE).update();
        jdbc.sql("delete from platform.code_sequence where rule_code = :r").param("r", RULE).update();
    }

    @Test
    void 按默认格式取号_日期按工厂时区和换日时间() {
        ZonedDateTime now = ZonedDateTime.now(site.current().timeZone());
        // 早上 7 点以前算前一天（夜班跨零点）
        String day = (now.toLocalTime().isBefore(LocalTime.of(7, 0)) ? now.minusDays(1) : now).toLocalDate()
                .format(DateTimeFormatter.BASIC_ISO_DATE);
        assertThat(generator.next(RULE)).isEqualTo("QMS-" + day + "-0001");
        assertThat(generator.next(RULE)).isEqualTo("QMS-" + day + "-0002");
    }

    @Test
    void 多个线程同时取号也不会重号() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<String>> tasks = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                tasks.add(() -> generator.next(RULE));
            }
            Set<String> codes = new HashSet<>();
            for (Future<String> f : pool.invokeAll(tasks)) {
                codes.add(f.get());
            }
            assertThat(codes).hasSize(200);
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void 改格式后按新格式取号_流水号不重新开始_预览不占号_恢复默认() throws Exception {
        generator.next(RULE);
        JsonNode rule = body(call(get(URL)), 200);
        assertThat(rule.get("overridden").asBoolean()).isFalse();
        assertThat(rule.get("preview").asString()).endsWith("-0002");

        String format = """
                {"dayStart":null,"segments":[{"type":"TEXT","text":"IQC","separator":""},
                  {"type":"SERIAL","length":6,"start":1,"reset":"DAILY","separator":""}]}""";
        JsonNode preview = body(call(post(URL + "/preview").contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":" + format + "}")), 200);
        assertThat(preview.get("following").size()).isEqualTo(2);

        JsonNode saved = body(call(put(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":" + format + ",\"version\":null}")), 200);
        assertThat(saved.get("overridden").asBoolean()).isTrue();
        // 预览不占号，所以取到的还是第 2 个
        assertThat(generator.next(RULE)).startsWith("IQC").hasSize(9);

        assertThat(body(call(put(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":" + format + ",\"version\":null}")), 409).get("code").asString())
                .isEqualTo("platform.data.staleVersion");
        assertThat(body(call(post(URL + "/reset")), 200).get("overridden").asBoolean()).isFalse();
        assertThat(generator.next(RULE)).startsWith("QMS-");
    }

    @Test
    void 格式不合法时不保存() throws Exception {
        String twoSerials = """
                {"format":{"segments":[{"type":"SERIAL","length":3,"start":1,"reset":"NEVER"},
                  {"type":"SERIAL","length":3,"start":1,"reset":"NEVER"}]},"version":null}""";
        assertThat(body(call(put(URL).contentType(MediaType.APPLICATION_JSON).content(twoSerials)), 400)
                .get("code").asString()).isEqualTo("platform.codeRule.oneSerial");
        String badDate = """
                {"format":{"segments":[{"type":"DATE","pattern":"dd/MM"},
                  {"type":"SERIAL","length":3,"start":1,"reset":"NEVER"}]},"version":null}""";
        assertThat(body(call(put(URL).contentType(MediaType.APPLICATION_JSON).content(badDate)), 400)
                .get("code").asString()).isEqualTo("platform.codeRule.badDatePattern");
    }

    @Test
    void 流水号用完时报错_不会悄悄变长() throws Exception {
        body(call(put(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"format":{"segments":[{"type":"TEXT","text":"T","separator":""},
                  {"type":"SERIAL","length":1,"start":8,"reset":"NEVER","separator":""}]},"version":null}""")), 200);
        assertThat(generator.next(RULE)).isEqualTo("T8");
        assertThat(generator.next(RULE)).isEqualTo("T9");
        assertThatThrownBy(() -> generator.next(RULE)).isInstanceOf(BusinessException.class)
                .hasMessage("platform.codeRule.exhausted");
    }

    @Test
    void 没有查看权限看不到规则() throws Exception {
        RequestPostProcessor nobody = user("lisi").authorities(() -> "masterdata.material.read");
        assertThat(mvc.perform(get(URL).with(nobody)).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(body(mvc.perform(get("/api/platform/code-rules").with(nobody)).andReturn().getResponse(), 200)
                .size()).isZero();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
