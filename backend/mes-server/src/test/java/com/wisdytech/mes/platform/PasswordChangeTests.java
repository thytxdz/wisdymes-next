package com.wisdytech.mes.platform;

import com.wisdytech.mes.Browser;
import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@IntegrationTest
class PasswordChangeTests {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void 数据库初始化后有默认管理员_首次登录必须改密码() throws Exception {
        Browser browser = new Browser(mvc);
        MockHttpServletResponse login = browser.login("admin", IntegrationTest.ADMIN_PASSWORD);
        assertThat(login.getStatus()).as(login.getContentAsString()).isEqualTo(200);
        assertThat(login.getContentAsString()).contains("\"mustChangePassword\":true");
    }

    @Test
    void 改密码之前不能用其他功能_改完之后立即可以用() throws Exception {
        String username = newUserMustChangePassword("Init1234");
        Browser browser = new Browser(mvc);
        browser.login(username, "Init1234");

        MockHttpServletResponse blocked = browser.perform(get("/api/masterdata/materials"));
        assertThat(blocked.getStatus()).isEqualTo(403);
        assertThat(blocked.getContentAsString()).contains("platform.auth.mustChangePassword");

        assertThat(changePassword(browser, "wrong-old", "NewPass123").getContentAsString())
                .contains("platform.auth.currentPasswordWrong");
        assertThat(changePassword(browser, "Init1234", "short1").getContentAsString())
                .contains("platform.auth.passwordTooWeak");
        assertThat(changePassword(browser, "Init1234", "Init1234").getContentAsString())
                .contains("platform.auth.passwordUnchanged");

        assertThat(changePassword(browser, "Init1234", "NewPass123").getStatus()).isEqualTo(204);
        assertThat(browser.perform(get("/api/masterdata/materials")).getStatus()).isEqualTo(200);
        assertThat(browser.perform(get("/api/auth/me")).getContentAsString())
                .contains("\"mustChangePassword\":false");

        Browser again = new Browser(mvc);
        assertThat(again.login(username, "Init1234").getStatus()).isEqualTo(401);
        assertThat(again.login(username, "NewPass123").getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse changePassword(Browser browser, String current, String next) throws Exception {
        return browser.perform(put("/api/auth/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}"));
    }

    /** 建一个拥有管理员角色、但必须先改密码的用户。 */
    private String newUserMustChangePassword(String password) {
        String username = "u" + UUID.randomUUID().toString().substring(0, 8);
        OffsetDateTime now = OffsetDateTime.now();
        long id = jdbc.sql("""
                        insert into platform.user_account (username, display_name, password_hash, must_change_password,
                            created_by, created_at, updated_by, updated_at)
                        values (:u, :u, :hash, true, 'test', :now, 'test', :now) returning id""")
                .param("u", username).param("hash", passwordEncoder.encode(password)).param("now", now)
                .query(Long.class).single();
        jdbc.sql("insert into platform.user_role (user_id, role_id) select :id, id from platform.role where code = 'admin'")
                .param("id", id).update();
        return username;
    }
}
