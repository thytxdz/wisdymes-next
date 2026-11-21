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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 主键是 TSID（2026-11-17 决策）：数据库生成，高位是时间、中间是节点号；接口里按字符串传，前端传字符串也能识别。
 */
@IntegrationTest
class PrimaryKeyTests {

    private static final long EPOCH_MS = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.uom.read", () -> "masterdata.uom.create", () -> "masterdata.uom.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Test
    void 新数据的主键是TSID_接口里是字符串_传字符串也能识别() throws Exception {
        JsonNode created = body(call(post("/api/masterdata/uoms").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\",\"names\":{}}".formatted(newCode()))), 201);
        JsonNode id = created.get("id");
        assertThat(id.isString()).as("主键要按字符串传，否则前端会丢精度").isTrue();
        long value = Long.parseLong(id.asString());
        assertThat(value).isGreaterThan(1L << 53);
        // 高 42 位是生成时间（误差一分钟内），节点号默认是 0（中心库）
        long createdAt = (value >>> 22) + EPOCH_MS;
        assertThat(Math.abs(createdAt - System.currentTimeMillis())).isLessThan(60_000);
        assertThat((value >>> 12) & 1023).isZero();
        // 计数类字段仍然是数字
        assertThat(created.get("version").isNumber()).isTrue();

        // 前端把 ID 按字符串传回来：能找到这条草稿（报的是"没填完不能启用"，不是格式错误）
        JsonNode activated = body(call(post("/api/masterdata/uoms/activate")
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + value + "\"]}")), 400);
        assertThat(activated.get("code").asString()).isEqualTo("platform.data.incompleteBatch");
    }

    @Test
    void 主键按时间递增_不重复_节点号来自数据库设置() {
        long first = jdbc.sql("select platform.next_id()").query(Long.class).single();
        long second = jdbc.sql("select platform.next_id()").query(Long.class).single();
        assertThat(second).isGreaterThan(first);

        long edge = tx.execute(s -> {
            jdbc.sql("select set_config('mes.node_id', '37', true)").query(String.class).single();
            return jdbc.sql("select platform.next_id()").query(Long.class).single();
        });
        assertThat((edge >>> 12) & 1023).isEqualTo(37);
        assertThat(Instant.ofEpochMilli((edge >>> 22) + EPOCH_MS))
                .isCloseTo(Instant.now(), org.assertj.core.api.Assertions.within(1, ChronoUnit.MINUTES));
    }

    private static String newCode() {
        return "K" + UUID.randomUUID().toString().substring(0, 7).toUpperCase();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
