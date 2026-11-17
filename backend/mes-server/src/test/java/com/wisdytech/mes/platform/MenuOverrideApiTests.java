package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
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
 * 菜单定制（行内编辑样板）：一次保存多行、逐行检查版本、改回默认就删除、恢复默认、导出导入。
 */
@IntegrationTest
class MenuOverrideApiTests {

    private static final String URL = "/api/platform/menu-overrides";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "platform.menu.read", () -> "platform.menu.edit", () -> "platform.menu.export",
            () -> "platform.menu.import");
    private static final RequestPostProcessor ANYONE = user("lisi").authorities(() -> "masterdata.material.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @AfterEach
    void clean() {
        jdbc.sql("delete from platform.menu_override").update();
    }

    @Test
    void 改名称_隐藏_排序_换分组_任何人都能读到() throws Exception {
        JsonNode saved = body(save("""
                [{"menuKey":"masterdata.material","titles":{"zh-CN":"物料主数据","en-US":" Items "},"hidden":false,
                  "sortOrder":5,"parentKey":"system","version":null},
                 {"menuKey":"platform.site","titles":{},"hidden":true,"version":null}]"""), 200);
        assertThat(saved.size()).isEqualTo(2);
        JsonNode material = find(body(call(ANYONE, get(URL)), 200), "masterdata.material");
        assertThat(material.get("titles").get("en-US").asString()).isEqualTo("Items");
        assertThat(material.get("parentKey").asString()).isEqualTo("system");
        assertThat(find(saved, "platform.site").get("hidden").asBoolean()).isTrue();
    }

    @Test
    void 逐行检查版本_有一行冲突整批不保存() throws Exception {
        body(save("[{\"menuKey\":\"masterdata.material\",\"titles\":{\"zh-CN\":\"A\"},\"hidden\":false,\"version\":null}]"), 200);
        MockHttpServletResponse stale = save("""
                [{"menuKey":"platform.org","titles":{"zh-CN":"部门"},"hidden":false,"version":null},
                 {"menuKey":"masterdata.material","titles":{"zh-CN":"B"},"hidden":false,"version":null}]""");
        assertThat(body(stale, 409).get("code").asString()).isEqualTo("platform.data.staleVersion");
        JsonNode all = body(call(ANYONE, get(URL)), 200);
        assertThat(all.size()).isEqualTo(1);
        assertThat(find(all, "masterdata.material").get("titles").get("zh-CN").asString()).isEqualTo("A");
    }

    @Test
    void 改回和默认一样就删除这一行_恢复默认() throws Exception {
        JsonNode saved = body(save("[{\"menuKey\":\"platform.org\",\"titles\":{\"zh-CN\":\"部门\"},\"hidden\":false,\"version\":null}]"), 200);
        int version = find(saved, "platform.org").get("version").asInt();
        assertThat(body(save("[{\"menuKey\":\"platform.org\",\"titles\":{\"zh-CN\":\" \"},\"hidden\":false,\"version\":"
                + version + "}]"), 200).size()).isZero();

        body(save("[{\"menuKey\":\"platform.org\",\"titles\":{},\"hidden\":true,\"version\":null}]"), 200);
        assertThat(body(call(MANAGER, post(URL + "/reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"keys\":[]}")), 200).size()).isZero();
    }

    @Test
    void 菜单定制页面本身不能隐藏_没有编辑权限不能保存() throws Exception {
        assertThat(body(save("[{\"menuKey\":\"platform.menu\",\"titles\":{},\"hidden\":true,\"version\":null}]"), 400)
                .get("code").asString()).isEqualTo("platform.menu.cannotHideSelf");
        assertThat(call(ANYONE, put(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rows\":[]}")).getStatus()).isEqualTo(403);
    }

    @Test
    void 导出后导入到另一套系统() throws Exception {
        body(save("[{\"menuKey\":\"masterdata.material\",\"titles\":{\"zh-CN\":\"物料主数据\"},\"hidden\":true,\"version\":null}]"), 200);
        String file = call(MANAGER, get(URL + "/export")).getContentAsString(StandardCharsets.UTF_8);
        jdbc.sql("delete from platform.menu_override").update();
        JsonNode imported = body(call(MANAGER, post(URL + "/import").contentType(MediaType.APPLICATION_JSON)
                .content(file)), 200);
        assertThat(find(imported, "masterdata.material").get("hidden").asBoolean()).isTrue();
    }

    private MockHttpServletResponse save(String rows) throws Exception {
        return call(MANAGER, put(URL).contentType(MediaType.APPLICATION_JSON).content("{\"rows\":" + rows + "}"));
    }

    private static JsonNode find(JsonNode list, String key) {
        for (JsonNode node : list) {
            if (node.get("menuKey").asString().equals(key)) {
                return node;
            }
        }
        throw new AssertionError("没有 " + key);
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
