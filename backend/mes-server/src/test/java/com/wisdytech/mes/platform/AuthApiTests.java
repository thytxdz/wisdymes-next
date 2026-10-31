package com.wisdytech.mes.platform;

import com.wisdytech.mes.Browser;
import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@IntegrationTest
class AuthApiTests {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void 未登录访问接口返回401和翻译好的提示() throws Exception {
        Browser browser = new Browser(mvc);
        MockHttpServletResponse zh = browser.perform(get("/api/masterdata/materials"));
        assertThat(zh.getStatus()).isEqualTo(401);
        assertThat(zh.getContentAsString()).contains("platform.auth.unauthenticated").contains("请先登录");

        MockHttpServletResponse en = browser.perform(get("/api/masterdata/materials").header("Accept-Language", "en-US"));
        assertThat(en.getContentAsString()).contains("Please sign in.");
    }

    @Test
    void 管理员登录后拿到全部权限_会话存在数据库里() throws Exception {
        Browser browser = new Browser(mvc);
        MockHttpServletResponse login = browser.login("ADMIN", IntegrationTest.ADMIN_PASSWORD);
        assertThat(login.getStatus()).isEqualTo(200);
        assertThat(login.getContentAsString())
                .contains("\"username\":\"admin\"")
                .contains("masterdata.material.read", "masterdata.material.import");

        assertThat(browser.perform(get("/api/auth/me")).getStatus()).isEqualTo(200);
        Integer sessions = jdbc.sql("select count(*) from platform.spring_session where principal_name = 'admin'")
                .query(Integer.class).single();
        assertThat(sessions).isPositive();
        Integer logins = jdbc.sql("select count(*) from platform.audit_log where action = 'LOGIN' and username = 'admin'")
                .query(Integer.class).single();
        assertThat(logins).isPositive();
    }

    @Test
    void 密码错误返回401并记录失败日志() throws Exception {
        MockHttpServletResponse login = new Browser(mvc).login("admin", "wrong-password");
        assertThat(login.getStatus()).isEqualTo(401);
        assertThat(login.getContentAsString()).contains("platform.auth.badCredentials");
        Integer failures = jdbc.sql("select count(*) from platform.audit_log where action = 'LOGIN_FAILED'")
                .query(Integer.class).single();
        assertThat(failures).isPositive();
    }

    @Test
    void 修改类请求没有防伪令牌会被拒绝() throws Exception {
        Browser browser = new Browser(mvc);
        browser.login("admin", IntegrationTest.ADMIN_PASSWORD);
        String session = browser.cookie("SESSION");
        assertThat(session).isNotNull();

        MockHttpServletResponse response = mvc.perform(post("/api/masterdata/materials")
                        .cookie(new jakarta.servlet.http.Cookie("SESSION", session))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("platform.auth.csrfInvalid");
    }

    @Test
    void 切换语言后me返回新的语言_退出后会话失效() throws Exception {
        Browser browser = new Browser(mvc);
        browser.login("admin", IntegrationTest.ADMIN_PASSWORD);

        MockHttpServletResponse change = browser.perform(put("/api/auth/me/locale")
                .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"en-US\"}"));
        assertThat(change.getStatus()).isEqualTo(204);
        assertThat(browser.perform(get("/api/auth/me")).getContentAsString()).contains("\"locale\":\"en-US\"");

        MockHttpServletResponse unsupported = browser.perform(put("/api/auth/me/locale")
                .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr-FR\"}"));
        assertThat(unsupported.getStatus()).isEqualTo(400);

        browser.perform(put("/api/auth/me/locale")
                .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"zh-CN\"}"));
        assertThat(browser.perform(post("/api/auth/logout")).getStatus()).isEqualTo(204);
        assertThat(browser.perform(get("/api/auth/me")).getStatus()).isEqualTo(401);
    }

    @Test
    void 审计日志不能修改也不能删除() {
        jdbc.sql("insert into platform.audit_log (username, action, entity_type) values ('t', 'CREATE', 'test')")
                .update();
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbc.sql("update platform.audit_log set username = 'x' where entity_type = 'test'").update())
                .hasMessageContaining("只允许新增");
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbc.sql("delete from platform.audit_log where entity_type = 'test'").update())
                .hasMessageContaining("只允许新增");
    }
}
