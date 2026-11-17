package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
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
 * 角色管理和用户管理：增删改、复制、配置权限、关联用户，以及几条安全规则（不能提权、保留管理员、不能停用自己）。
 */
@IntegrationTest
class RoleUserApiTests {

    /** 拥有角色和用户管理的全部权限，再加物料的查看和编辑（用来测"只能授予自己有的权限"） */
    private static final RequestPostProcessor MANAGER = user("manager").authorities(
            () -> "platform.role.read", () -> "platform.role.create", () -> "platform.role.edit",
            () -> "platform.role.delete", () -> "platform.user.read", () -> "platform.user.create",
            () -> "platform.user.edit", () -> "platform.user.delete", () -> "platform.user.resetPassword",
            () -> "masterdata.material.read", () -> "masterdata.material.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Test
    void 角色_新建_改权限_复制_停用_删除() throws Exception {
        String code = code("R");
        JsonNode role = body(call(post("/api/platform/roles").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"仓库主管"}""".formatted(code))), 201);
        long id = role.get("id").asLong();
        assertThat(role.get("enabled").asBoolean()).isTrue();
        assertThat(role.get("builtIn").asBoolean()).isFalse();

        JsonNode permissions = body(call(put("/api/platform/roles/" + id + "/permissions")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"permissions":["masterdata.material.read","masterdata.material.edit"],"version":0}""")), 200);
        assertThat(permissions.get("permissions").valueStream().map(JsonNode::asString).toList())
                .containsExactly("masterdata.material.edit", "masterdata.material.read");
        // 用旧版本号再保存：已被修改
        assertThat(body(call(put("/api/platform/roles/" + id + "/permissions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"permissions\":[],\"version\":0}")), 409).get("code").asString())
                .isEqualTo("platform.data.staleVersion");

        JsonNode copy = body(call(post("/api/platform/roles/" + id + "/copy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"name\":\"仓库主管2\"}".formatted(code("R")))), 201);
        assertThat(body(call(get("/api/platform/roles/" + copy.get("id").asLong() + "/permissions")), 200)
                .get("permissions").size()).isEqualTo(2);

        JsonNode disabled = body(call(put("/api/platform/roles/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"仓库主管\",\"enabled\":false,\"version\":1}")), 200);
        assertThat(disabled.get("enabled").asBoolean()).isFalse();

        assertThat(call(delete("/api/platform/roles/" + id)).getStatus()).isEqualTo(204);
        List<String> actions = jdbc.sql("""
                        select action from platform.audit_log where entity_type = 'platform.role' and entity_id = :id
                        order by id""").param("id", String.valueOf(id)).query(String.class).list();
        assertThat(actions).containsExactly("CREATE", "PERMISSION", "UPDATE", "DELETE");
    }

    @Test
    void 不能授予自己没有的权限() throws Exception {
        long id = body(call(post("/api/platform/roles").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"name\":\"越权\"}".formatted(code("R")))), 201).get("id").asLong();
        MockHttpServletResponse response = call(put("/api/platform/roles/" + id + "/permissions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"permissions\":[\"masterdata.material.delete\"],\"version\":0}"));
        assertThat(body(response, 403).get("code").asString()).isEqualTo("platform.role.cannotGrant");

        // 也不能把管理员角色分给别人
        long admin = jdbc.sql("select id from platform.role where code = 'admin'").query(Long.class).single();
        String someone = TestUsers.create(jdbc, encoder, "Pass1234");
        MockHttpServletResponse grant = call(post("/api/platform/roles/" + admin + "/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userIds\":[" + TestUsers.idOf(jdbc, someone) + "]}"));
        assertThat(body(grant, 403).get("code").asString()).isEqualTo("platform.role.cannotGrant");
    }

    @Test
    void 内置管理员角色不能删除_不能停用_不能改权限() throws Exception {
        JsonNode admin = body(call(get("/api/platform/roles")), 200).valueStream()
                .filter(r -> r.get("code").asString().equals("admin")).findFirst().orElseThrow();
        long id = admin.get("id").asLong();
        assertThat(admin.get("builtIn").asBoolean()).isTrue();
        assertThat(body(call(delete("/api/platform/roles/" + id)), 409).get("code").asString())
                .isEqualTo("platform.role.builtIn");
        assertThat(body(call(put("/api/platform/roles/" + id).contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\":\"x\",\"enabled\":false,\"version\":" + admin.get("version").asInt() + "}")), 409)
                .get("code").asString()).isEqualTo("platform.role.builtIn");
        JsonNode permissions = body(call(get("/api/platform/roles/" + id + "/permissions")), 200);
        assertThat(permissions.get("all").asBoolean()).isTrue();
    }

    @Test
    void 还有用户的角色不能删除_移除用户后可以删() throws Exception {
        long role = TestUsers.role(jdbc, "masterdata.material.read");
        String username = TestUsers.create(jdbc, encoder, "Pass1234");
        long userId = TestUsers.idOf(jdbc, username);
        assertThat(call(post("/api/platform/roles/" + role + "/users").contentType(MediaType.APPLICATION_JSON)
                .content("{\"userIds\":[" + userId + "]}")).getStatus()).isEqualTo(204);
        assertThat(body(call(get("/api/platform/roles/" + role + "/users")), 200).findValuesAsString("username"))
                .containsExactly(username);
        assertThat(body(call(delete("/api/platform/roles/" + role)), 409).get("code").asString())
                .isEqualTo("platform.role.hasUsers");
        assertThat(call(delete("/api/platform/roles/" + role + "/users/" + userId)).getStatus()).isEqualTo(204);
        assertThat(call(delete("/api/platform/roles/" + role)).getStatus()).isEqualTo(204);
    }

    @Test
    void 权限树按模块_对象_动作组织() throws Exception {
        JsonNode tree = body(call(get("/api/platform/permissions").header("Accept-Language", "en-US")), 200);
        assertThat(tree.findValuesAsString("label")).contains("Master data", "Material", "Roles", "Reset password");
    }

    @Test
    void 用户_新建_查询_修改_重置密码_删除() throws Exception {
        long org = activeOrg(null);
        long role = TestUsers.role(jdbc, "masterdata.material.read");
        String username = "U" + UUID.randomUUID().toString().substring(0, 6);
        JsonNode created = body(call(post("/api/platform/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"username":"%s","displayName":"张三","password":"Init1234","orgUnitId":%d,"roleIds":[%d],
                 "email":"zhangsan@example.com"}""".formatted(username, org, role))), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("username").asString()).isEqualTo(username.toLowerCase());
        assertThat(created.get("mustChangePassword").asBoolean()).isTrue();
        assertThat(created.get("roles").findValuesAsString("id")).containsExactly(String.valueOf(role));
        assertThat(created.toString()).doesNotContain("passwordHash", "Init1234");

        // 同名（大小写不同）不能重复
        assertThat(call(post("/api/platform/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"username":"%s","displayName":"重复","password":"Init1234"}""".formatted(username.toUpperCase())))
                .getStatus()).isEqualTo(409);

        JsonNode updated = body(call(put("/api/platform/users/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"displayName":"张三丰","orgUnitId":null,"roleIds":[],"enabled":true,"version":%d}"""
                .formatted(created.get("version").asInt()))), 200);
        assertThat(updated.get("orgUnitId").isNull()).isTrue();
        assertThat(updated.get("roles").size()).isZero();

        jdbc.sql("update platform.user_account set locked_until = now() + interval '10 minutes' where id = :id")
                .param("id", id).update();
        assertThat(body(call(get("/api/platform/users/" + id)), 200).get("lockedUntil").isNull()).isFalse();
        assertThat(call(post("/api/platform/users/" + id + "/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"Reset5678\"}")).getStatus()).isEqualTo(204);
        JsonNode reset = body(call(get("/api/platform/users/" + id)), 200);
        assertThat(reset.get("lockedUntil").isNull()).isTrue();
        assertThat(reset.get("mustChangePassword").asBoolean()).isTrue();
        assertThat(body(call(post("/api/platform/users/" + id + "/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"short\"}")), 400).get("code").asString())
                .isEqualTo("platform.auth.passwordTooWeak");

        assertThat(call(delete("/api/platform/users/" + id)).getStatus()).isEqualTo(204);
        assertThat(call(get("/api/platform/users/" + id)).getStatus()).isEqualTo(404);
    }

    @Test
    void 所属组织可以不填_只能选启用的组织_按组织查询包含下级() throws Exception {
        long parent = activeOrg(null);
        long child = activeOrg(parent);
        long draft = jdbc.sql("""
                        insert into platform.org_unit (code, name, status, created_by, created_at, updated_by, updated_at)
                        values (:c, '草稿部门', 'DRAFT', 'test', now(), 'test', now()) returning id""")
                .param("c", code("O")).query(Long.class).single();
        assertThat(body(call(post("/api/platform/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"username":"%s","displayName":"x","password":"Init1234","orgUnitId":%d}"""
                .formatted(code("u").toLowerCase(), draft))), 400).get("code").asString())
                .isEqualTo("platform.user.orgNotActive");

        String inChild = createUser(child);
        String noOrg = createUser(null);
        JsonNode byParent = body(call(get("/api/platform/users").param("orgUnitId", String.valueOf(parent))), 200);
        assertThat(byParent.get("items").findValuesAsString("username")).containsExactly(inChild);
        JsonNode unassigned = body(call(get("/api/platform/users").param("unassigned", "true")
                .param("keyword", noOrg)), 200);
        assertThat(unassigned.get("items").findValuesAsString("username")).containsExactly(noOrg);
    }

    @Test
    void 不能停用或删除自己() throws Exception {
        String me = TestUsers.create(jdbc, encoder, "Pass1234");
        long id = TestUsers.idOf(jdbc, me);
        RequestPostProcessor self = user(me).authorities(() -> "platform.user.edit", () -> "platform.user.delete",
                () -> "platform.user.read");
        int version = body(call(self, get("/api/platform/users/" + id)), 200).get("version").asInt();
        assertThat(body(call(self, put("/api/platform/users/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"displayName":"我","roleIds":[],"enabled":false,"version":%d}""".formatted(version))), 400)
                .get("code").asString()).isEqualTo("platform.user.cannotDisableSelf");
        assertThat(body(call(self, delete("/api/platform/users/" + id)), 400).get("code").asString())
                .isEqualTo("platform.user.cannotDeleteSelf");
    }

    @Test
    void 至少保留一个启用的管理员() throws Exception {
        RequestPostProcessor root = user("root").authorities(() -> "platform.role.edit", () -> "platform.user.read");
        long adminRole = jdbc.sql("select id from platform.role where code = 'admin'").query(Long.class).single();
        // 暂时停用管理员角色里的其他用户，只留一个
        List<Long> others = jdbc.sql("select user_id from platform.user_role where role_id = :r")
                .param("r", adminRole).query(Long.class).list();
        String last = TestUsers.create(jdbc, encoder, "Pass1234");
        TestUsers.grant(jdbc, last, adminRole);
        jdbc.sql("update platform.user_account set enabled = false where id in (:ids)").param("ids", others).update();
        try {
            MockHttpServletResponse response = call(root,
                    delete("/api/platform/roles/" + adminRole + "/users/" + TestUsers.idOf(jdbc, last)));
            assertThat(body(response, 409).get("code").asString()).isEqualTo("platform.role.lastAdmin");
        } finally {
            jdbc.sql("update platform.user_account set enabled = true where id in (:ids)").param("ids", others).update();
        }
    }

    private String createUser(Long orgUnitId) throws Exception {
        String username = code("u").toLowerCase();
        body(call(post("/api/platform/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"username":"%s","displayName":"测试","password":"Init1234","orgUnitId":%s}"""
                .formatted(username, orgUnitId))), 201);
        return username;
    }

    private long activeOrg(Long parentId) {
        return jdbc.sql("""
                        insert into platform.org_unit (code, name, parent_id, status, created_by, created_at, updated_by, updated_at)
                        values (:c, '部门', :p, 'ACTIVE', 'test', now(), 'test', now()) returning id""")
                .param("c", code("O")).param("p", parentId).query(Long.class).single();
    }

    private static String code(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return call(MANAGER, request);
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
