package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static com.wisdytech.mes.TestRequests.xsrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@IntegrationTest
class ViewSettingApiTests {

    private static final RequestPostProcessor ZHANGSAN = user("zhangsan");
    private static final RequestPostProcessor LISI = user("lisi");

    @Autowired
    MockMvc mvc;

    @Test
    void 个人设置只影响自己() throws Exception {
        String url = newUrl();
        assertThat(call(ZHANGSAN, put(url).contentType(MediaType.APPLICATION_JSON)
                .content("{\"search\":{\"defaults\":{\"type\":\"RAW\"}}}")).getStatus()).isEqualTo(204);

        assertThat(call(ZHANGSAN, get(url)).getContentAsString())
                .isEqualTo("{\"search\":{\"defaults\":{\"type\":\"RAW\"}}}");
        assertThat(call(LISI, get(url)).getContentAsString()).isEqualTo("{}");

        // 再保存一次是覆盖，不是新增
        call(ZHANGSAN, put(url).contentType(MediaType.APPLICATION_JSON).content("{\"columns\":[]}"));
        assertThat(call(ZHANGSAN, get(url)).getContentAsString()).isEqualTo("{\"columns\":[]}");

        assertThat(call(ZHANGSAN, delete(url)).getStatus()).isEqualTo(204);
        assertThat(call(ZHANGSAN, get(url)).getContentAsString()).isEqualTo("{}");
    }

    @Test
    void 页面标识格式不对时拒绝() throws Exception {
        assertThat(call(ZHANGSAN, get("/api/platform/view-settings/Bad Key!")).getStatus()).isEqualTo(400);
    }

    private static String newUrl() {
        return "/api/platform/view-settings/test." + UUID.randomUUID().toString().substring(0, 8);
    }

    private MockHttpServletResponse call(RequestPostProcessor user, AbstractMockHttpServletRequestBuilder<?> request)
            throws Exception {
        return mvc.perform(request.with(user).with(xsrf())).andReturn().getResponse();
    }
}
