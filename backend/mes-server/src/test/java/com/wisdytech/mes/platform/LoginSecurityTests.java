package com.wisdytech.mes.platform;

import com.wisdytech.mes.Browser;
import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 登录与安全设置的规则：锁定、同时登录数、强制下线、权限立即生效、密码规则和有效期、登录日志、页面使用统计。
 */
@IntegrationTest
class LoginSecurityTests {

    private static final String PASSWORD = "Pass1234";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder encoder;

    @AfterEach
    void restoreSettings() {
        TestUsers.resetConfig(jdbc, "platform.security.");
    }

    @Test
    void 连续输错达到次数后锁定_到时间自动解锁() throws Exception {
        TestUsers.setConfig(jdbc, "platform.security.lockout.maxFailures", 3);
        String username = TestUsers.create(jdbc, encoder, PASSWORD);

        assertThat(code(new Browser(mvc).login(username, "wrong1"))).isEqualTo("platform.auth.badCredentials");
        assertThat(code(new Browser(mvc).login(username, "wrong2"))).isEqualTo("platform.auth.badCredentials");
        MockHttpServletResponse third = new Browser(mvc).login(username, "wrong3");
        assertThat(code(third)).isEqualTo("platform.auth.locked");
        assertThat(third.getContentAsString()).contains("15 分钟");

        // 锁定期间密码对了也不能登录
        assertThat(code(new Browser(mvc).login(username, PASSWORD))).isEqualTo("platform.auth.locked");
        assertThat(events(username)).contains("LOCKED");

        // 到时间以后自动解锁
        jdbc.sql("update platform.user_account set locked_until = now() - interval '1 minute' where username = :u")
                .param("u", username).update();
        assertThat(new Browser(mvc).login(username, PASSWORD).getStatus()).isEqualTo(200);
    }

    @Test
    void 超过同时登录数时挤掉最早的登录_被挤的人看到原因() throws Exception {
        TestUsers.setConfig(jdbc, "platform.security.session.maxConcurrent", 1);
        String username = TestUsers.create(jdbc, encoder, PASSWORD);
        Browser first = new Browser(mvc);
        first.login(username, PASSWORD);
        assertThat(first.perform(get("/api/auth/me")).getStatus()).isEqualTo(200);

        Browser second = new Browser(mvc);
        assertThat(second.login(username, PASSWORD).getStatus()).isEqualTo(200);

        MockHttpServletResponse kicked = first.perform(get("/api/auth/me"));
        assertThat(kicked.getStatus()).isEqualTo(401);
        assertThat(code(kicked)).isEqualTo("platform.auth.sessionReplaced");
        assertThat(second.perform(get("/api/auth/me")).getStatus()).isEqualTo(200);
        assertThat(events(username)).contains("REPLACED");
    }

    @Test
    void 管理员可以强制下线别人_不能踢自己() throws Exception {
        String admin = TestUsers.create(jdbc, encoder, PASSWORD);
        TestUsers.grant(jdbc, admin, TestUsers.role(jdbc, "platform.session.read", "platform.session.terminate"));
        Browser adminBrowser = new Browser(mvc);
        adminBrowser.login(admin, PASSWORD);

        String worker = TestUsers.create(jdbc, encoder, PASSWORD);
        Browser workerBrowser = new Browser(mvc);
        workerBrowser.login(worker, PASSWORD);
        workerBrowser.perform(get("/api/auth/me"));

        String list = adminBrowser.perform(get("/api/platform/sessions")).getContentAsString();
        assertThat(list).contains(worker);
        String workerSession = jdbc.sql("select session_id from platform.session_info where username = :u")
                .param("u", worker).query(String.class).single();
        String adminSession = jdbc.sql("select session_id from platform.session_info where username = :u")
                .param("u", admin).query(String.class).single();

        assertThat(code(adminBrowser.perform(delete("/api/platform/sessions/" + adminSession))))
                .isEqualTo("platform.session.cannotTerminateSelf");
        assertThat(adminBrowser.perform(delete("/api/platform/sessions/" + workerSession)).getStatus()).isEqualTo(204);
        assertThat(code(workerBrowser.perform(get("/api/auth/me")))).isEqualTo("platform.auth.sessionTerminated");
    }

    @Test
    void 改了角色的权限_不用重新登录立即生效_停用用户立即下线() throws Exception {
        String username = TestUsers.create(jdbc, encoder, PASSWORD);
        long role = TestUsers.role(jdbc, "masterdata.material.read");
        TestUsers.grant(jdbc, username, role);
        Browser browser = new Browser(mvc);
        browser.login(username, PASSWORD);
        assertThat(browser.perform(get("/api/masterdata/materials")).getStatus()).isEqualTo(200);

        jdbc.sql("delete from platform.role_permission where role_id = :r").param("r", role).update();
        assertThat(browser.perform(get("/api/masterdata/materials")).getStatus()).isEqualTo(403);

        jdbc.sql("insert into platform.role_permission (role_id, permission) values (:r, 'masterdata.material.read')")
                .param("r", role).update();
        assertThat(browser.perform(get("/api/masterdata/materials")).getStatus()).isEqualTo(200);

        // 停用角色，权限也跟着没了
        jdbc.sql("update platform.role set enabled = false where id = :r").param("r", role).update();
        assertThat(browser.perform(get("/api/masterdata/materials")).getStatus()).isEqualTo(403);

        jdbc.sql("update platform.user_account set enabled = false where username = :u").param("u", username).update();
        assertThat(browser.perform(get("/api/auth/me")).getStatus()).isEqualTo(401);
    }

    @Test
    void 密码规则按设置检查_不能和最近几次相同() throws Exception {
        TestUsers.setConfig(jdbc, "platform.security.password.minLength", 10);
        TestUsers.setConfig(jdbc, "platform.security.password.minCharClasses", 3);
        TestUsers.setConfig(jdbc, "platform.security.password.historyCount", 2);
        TestUsers.setConfig(jdbc, "platform.security.password.enforcement", "REMIND");
        String username = TestUsers.create(jdbc, encoder, PASSWORD);
        Browser browser = new Browser(mvc);
        // 旧密码不符合新规则，设置为"只提醒"：可以登录，前端会提示
        MockHttpServletResponse login = browser.login(username, PASSWORD);
        assertThat(login.getContentAsString()).contains("\"passwordNotice\":\"WEAK\"", "\"mustChangePassword\":false");

        MockHttpServletResponse weak = change(browser, PASSWORD, "abcdefghij1");
        assertThat(code(weak)).isEqualTo("platform.auth.passwordTooWeak");
        assertThat(weak.getContentAsString()).contains("10 位", "3 类");

        assertThat(change(browser, PASSWORD, "Abcdefghij1").getStatus()).isEqualTo(204);
        assertThat(change(browser, "Abcdefghij1", "Bbcdefghij2").getStatus()).isEqualTo(204);
        assertThat(code(change(browser, "Bbcdefghij2", "Abcdefghij1"))).isEqualTo("platform.auth.passwordReused");
    }

    @Test
    void 密码过期后登录必须先修改_旧密码不符合规则时按设置强制修改() throws Exception {
        TestUsers.setConfig(jdbc, "platform.security.password.expiryDays", 90);
        String username = TestUsers.create(jdbc, encoder, PASSWORD);
        jdbc.sql("update platform.user_account set password_changed_at = now() - interval '100 days' where username = :u")
                .param("u", username).update();
        MockHttpServletResponse expired = new Browser(mvc).login(username, PASSWORD);
        assertThat(expired.getContentAsString()).contains("\"mustChangePassword\":true", "\"passwordNotice\":\"EXPIRED\"");

        // 快到期时提醒
        String soon = TestUsers.create(jdbc, encoder, PASSWORD);
        jdbc.sql("update platform.user_account set password_changed_at = now() - interval '85 days' where username = :u")
                .param("u", soon).update();
        assertThat(new Browser(mvc).login(soon, PASSWORD).getContentAsString()).contains("\"passwordExpiresInDays\":4");

        TestUsers.setConfig(jdbc, "platform.security.password.minLength", 12);
        String weak = TestUsers.create(jdbc, encoder, PASSWORD);
        assertThat(new Browser(mvc).login(weak, PASSWORD).getContentAsString())
                .contains("\"mustChangePassword\":true", "\"passwordNotice\":\"WEAK\"");
    }

    @Test
    void 登录日志可以按用户和事件查询() throws Exception {
        String admin = TestUsers.create(jdbc, encoder, PASSWORD);
        TestUsers.grant(jdbc, admin, TestUsers.role(jdbc, "platform.loginLog.read"));
        String someone = TestUsers.create(jdbc, encoder, PASSWORD);
        new Browser(mvc).login(someone, "wrong");
        Browser browser = new Browser(mvc);
        browser.login(admin, PASSWORD);
        String page = browser.perform(get("/api/platform/login-logs").param("username", someone)
                .param("event", "LOGIN_FAILED")).getContentAsString();
        assertThat(page).contains(someone, "\"total\":1");
    }

    @Test
    void 页面使用统计只记次数不记人() throws Exception {
        String username = TestUsers.create(jdbc, encoder, PASSWORD);
        TestUsers.grant(jdbc, username, TestUsers.role(jdbc, "platform.pageUsage.read"));
        Browser browser = new Browser(mvc);
        browser.login(username, PASSWORD);
        for (int i = 0; i < 3; i++) {
            assertThat(browser.perform(post("/api/platform/page-usage/views").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"pageKey\":\"test.usagePage\"}")).getStatus()).isEqualTo(204);
        }
        assertThat(browser.perform(get("/api/platform/page-usage").param("days", "1")).getContentAsString())
                .contains("\"pageKey\":\"test.usagePage\"").contains("\"views\":3");
        List<String> columns = jdbc.sql("""
                        select column_name from information_schema.columns
                        where table_schema = 'platform' and table_name = 'page_view_daily'""")
                .query(String.class).list();
        assertThat(columns).containsExactlyInAnyOrder("day", "page_key", "views");
    }

    private MockHttpServletResponse change(Browser browser, String current, String next) throws Exception {
        return browser.perform(put("/api/auth/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}"));
    }

    private List<String> events(String username) {
        return jdbc.sql("select event from platform.login_log where username = :u order by id")
                .param("u", username).query(String.class).list();
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        int start = body.indexOf("\"code\":\"");
        return start < 0 ? body : body.substring(start + 8, body.indexOf('"', start + 8));
    }
}
