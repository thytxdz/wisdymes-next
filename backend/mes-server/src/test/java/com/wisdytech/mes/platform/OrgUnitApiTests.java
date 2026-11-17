package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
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
 * 组织架构的接口测试：物料样板要测的那些，再加上树形数据特有的规则。
 */
@IntegrationTest
class OrgUnitApiTests {

    private static final String URL = "/api/platform/org-units";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "platform.org.read", () -> "platform.org.create", () -> "platform.org.edit",
            () -> "platform.org.delete");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(() -> "platform.org.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Test
    void 新建_查询_修改_删除() throws Exception {
        String code = newCode();
        JsonNode created = body(create(code, null, " 制造部 "), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("name").asString()).isEqualTo("制造部");
        assertThat(created.get("parentId").isNull()).isTrue();
        assertThat(created.get("status").asString()).isEqualTo("DRAFT");

        JsonNode all = body(call(VIEWER, get(URL)), 200);
        assertThat(all.findValuesAsString("code")).contains(code);

        JsonNode updated = body(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"生产部","sortOrder":5,"remark":"改名","version":0}""".formatted(code))), 200);
        assertThat(updated.get("name").asString()).isEqualTo("生产部");
        assertThat(updated.get("sortOrder").asInt()).isEqualTo(5);
        assertThat(updated.get("version").asInt()).isEqualTo(1);

        assertThat(call(MANAGER, delete(URL + "/" + id)).getStatus()).isEqualTo(204);
        assertThat(call(MANAGER, get(URL + "/" + id)).getStatus()).isEqualTo(404);

        List<String> actions = jdbc.sql("""
                        select action from platform.audit_log
                        where entity_type = 'platform.org_unit' and entity_id = :id order by id""")
                .param("id", String.valueOf(id)).query(String.class).list();
        assertThat(actions).containsExactly("CREATE", "UPDATE", "DELETE");
    }

    @Test
    void 可以建下级_也可以把整个分支移到别的上级下面() throws Exception {
        long factory = id(create(newCode(), null, "工厂"));
        long production = id(create(newCode(), factory, "制造部"));
        long line = id(create(newCode(), production, "装配一组"));
        long quality = id(create(newCode(), factory, "质量部"));

        // 把"装配一组"移到"质量部"下面
        JsonNode moved = body(update(line, quality, 0), 200);
        assertThat(moved.get("parentId").asLong()).isEqualTo(quality);

        // 再移到最顶层
        JsonNode top = body(update(line, null, 1), 200);
        assertThat(top.get("parentId").isNull()).isTrue();
        assertThat(production).isPositive();
    }

    @Test
    void 不能把组织移到自己或自己的下级下面() throws Exception {
        long a = id(create(newCode(), null, "A"));
        long b = id(create(newCode(), a, "B"));
        long c = id(create(newCode(), b, "C"));

        MockHttpServletResponse toChild = update(a, c, 0);
        assertThat(body(toChild, 400).get("code").asString()).isEqualTo("platform.org.parentCycle");
        assertThat(body(toChild, 400).get("message").asString()).isEqualTo("不能把组织移到它自己或它的下级下面");

        MockHttpServletResponse toSelf = update(b, b, 0);
        assertThat(body(toSelf, 400).get("code").asString()).isEqualTo("platform.org.parentCycle");
    }

    @Test
    void 有下级的组织不能删除_上级不存在时不能新建() throws Exception {
        String parentCode = newCode();
        long parent = id(create(parentCode, null, "上级"));
        long child = id(create(newCode(), parent, "下级"));

        MockHttpServletResponse blocked = call(MANAGER, delete(URL + "/" + parent));
        assertThat(body(blocked, 409).get("message").asString())
                .isEqualTo("组织 " + parentCode + " 下面还有下级组织，请先删除或移走下级组织");

        call(MANAGER, delete(URL + "/" + child));
        assertThat(call(MANAGER, delete(URL + "/" + parent)).getStatus()).isEqualTo(204);

        // 已删除的组织不能再当上级
        MockHttpServletResponse orphan = create(newCode(), parent, "孤儿");
        assertThat(body(orphan, 400).get("code").asString()).isEqualTo("platform.org.parentNotFound");
    }

    @Test
    void 上级没启用时下级不能启用_有启用的下级时上级不能停用() throws Exception {
        String parentCode = newCode();
        long parent = id(create(parentCode, null, "上级"));
        long child = id(create(newCode(), parent, "下级"));

        assertThat(body(status("activate", child), 400).get("message").asString())
                .isEqualTo("上级组织 " + parentCode + " 还没有启用，请先启用上级");

        // 同一批里有上级和下级：先启用上级，所以能成功
        assertThat(status("activate", child, parent).getStatus()).isEqualTo(204);

        assertThat(body(status("deactivate", parent), 409).get("code").asString())
                .isEqualTo("platform.org.hasActiveChildren");
        // 同一批里有上级和下级：先停用下级
        assertThat(status("deactivate", parent, child).getStatus()).isEqualTo(204);
        assertThat(body(call(VIEWER, get(URL + "/" + parent)), 200).get("status").asString()).isEqualTo("INACTIVE");
    }

    @Test
    void 启用后不能删除也不能改编码() throws Exception {
        long id = id(create(newCode(), null, "部门"));
        status("activate", id);
        assertThat(body(call(MANAGER, delete(URL + "/" + id)), 409).get("code").asString())
                .isEqualTo("platform.status.deleteNotDraft");
        MockHttpServletResponse renaming = call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"%s","name":"部门","sortOrder":0,"version":1}""".formatted(newCode())));
        assertThat(body(renaming, 400).get("code").asString()).isEqualTo("platform.status.codeLocked");
    }

    @Test
    void 编码重复时按用户语言提示_删除后编码可以重新使用() throws Exception {
        String code = newCode();
        long id = id(create(code, null, "部门"));

        assertThat(body(create(code, null, "重复"), 409).get("message").asString())
                .isEqualTo("组织编码 " + code + " 已存在");
        MockHttpServletResponse en = call(MANAGER, post(URL).header("Accept-Language", "en-US")
                .contentType(MediaType.APPLICATION_JSON).content(createBody(code, null, "dup")));
        assertThat(body(en, 409).get("message").asString()).isEqualTo("Organization code " + code + " already exists.");

        call(MANAGER, delete(URL + "/" + id));
        assertThat(create(code, null, "重新建").getStatus()).isEqualTo(201);
    }

    @Test
    void 两人同时修改时后保存的人收到提示() throws Exception {
        String code = newCode();
        long id = id(create(code, null, "部门"));
        String edit = """
                {"code":"%s","name":"%s","sortOrder":0,"version":0}""";
        assertThat(call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted(code, "第一个人"))).getStatus()).isEqualTo(200);
        MockHttpServletResponse second = call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted(code, "第二个人")));
        assertThat(body(second, 409).get("code").asString()).isEqualTo("platform.data.staleVersion");
    }

    @Test
    void 填写有误时逐个字段提示_只有查看权限的人不能新建() throws Exception {
        MockHttpServletResponse invalid = call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"含 空格","name":"","sortOrder":-1}"""));
        assertThat(body(invalid, 400).get("fieldErrors").findValuesAsString("field"))
                .containsExactlyInAnyOrder("code", "name", "sortOrder");

        MockHttpServletResponse forbidden = call(VIEWER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(createBody(newCode(), null, "部门")));
        assertThat(forbidden.getStatus()).isEqualTo(403);
    }

    private static String newCode() {
        return "ORG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String createBody(String code, Long parentId, String name) {
        return """
                {"code":"%s","name":"%s","parentId":%s}""".formatted(code, name, parentId);
    }

    private MockHttpServletResponse create(String code, Long parentId, String name) throws Exception {
        return call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content(createBody(code, parentId, name)));
    }

    /** 先读最新的版本号，只改上级和顺序。 */
    private MockHttpServletResponse update(long id, Long parentId, int sortOrder) throws Exception {
        JsonNode current = body(call(VIEWER, get(URL + "/" + id)), 200);
        int version = current.get("version").asInt();
        return call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","parentId":%s,"sortOrder":%d,"version":%d}"""
                .formatted(current.get("code").asString(), current.get("name").asString(), parentId, sortOrder,
                        version)));
    }

    private MockHttpServletResponse status(String action, long... ids) throws Exception {
        String list = java.util.Arrays.stream(ids).mapToObj(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
        return call(MANAGER, post(URL + "/" + action).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + list + "]}"));
    }

    private long id(MockHttpServletResponse response) throws Exception {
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
