package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.IntegrationTest;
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
import java.util.UUID;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NG 代码（挂在工序下，各设备型号共用）和设备告警（挂在设备型号下）的接口测试（2026-11-21 决策）。
 */
@IntegrationTest
class NgAlarmApiTests {

    private static final String OPS = "/api/masterdata/operations";
    private static final String MODELS = "/api/masterdata/equipment-models";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.operation.read", () -> "masterdata.operation.create", () -> "masterdata.operation.edit",
            () -> "masterdata.equipmentModel.read", () -> "masterdata.equipmentModel.create",
            () -> "masterdata.equipmentModel.edit");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Test
    void NG代码随工序保存_启用后已有编码不能改_不传就不改() throws Exception {
        String code = code("OP");
        JsonNode op = body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"正极涂布"},"polarity":"CATHODE","activate":true,"ngCodes":[
                  {"code":"NG01","names":{"zh-CN":"漏箔","en-US":"Foil exposed"},"definition":"涂层边缘露出铝箔",
                   "handling":"停机检查刮刀","guideDocument":"WI-COAT-001"},
                  {"code":"NG02","names":{"zh-CN":"划痕"}}]}""".formatted(code))), 201);
        JsonNode ngs = op.get("ngCodes");
        assertThat(ngs.size()).isEqualTo(2);
        assertThat(ngs.get(0).get("guideDocument").asString()).isEqualTo("WI-COAT-001");
        assertThat(ngs.get(0).get("names").get("en-US").asString()).isEqualTo("Foil exposed");
        String id = op.get("id").asString();
        assertThat(find(body(call(get(OPS)), 200), id).get("ngCount").asInt()).isEqualTo(2);

        // 重复、没名称不行
        assertThat(error(update(op, """
                ,"ngCodes":[{"code":"NG01","names":{"zh-CN":"a"}},{"code":"NG01","names":{"zh-CN":"b"}}]""")))
                .isEqualTo("masterdata.operation.ngCodeDuplicated");
        assertThat(error(update(op, """
                ,"ngCodes":[{"code":"NG09","names":{"zh-CN":" "}}]"""))).isEqualTo("masterdata.operation.ngNameRequired");
        // 工序启用过：已有 NG 代码的编码不能改，名称可以改；去掉一个、加一个都可以
        String ng1 = ngs.get(0).get("id").asString();
        assertThat(error(update(op, """
                ,"ngCodes":[{"id":"%s","code":"NG01X","names":{"zh-CN":"漏箔"}}]""".formatted(ng1))))
                .isEqualTo("masterdata.operation.ngLocked");
        JsonNode updated = body(update(op, """
                ,"ngCodes":[{"id":"%s","code":"NG01","names":{"zh-CN":"漏箔（边缘）"}},{"code":"NG03","names":{"zh-CN":"气泡"}}]"""
                .formatted(ng1)), 200);
        assertThat(updated.get("ngCodes").findValuesAsString("code")).containsExactly("NG01", "NG03");
        assertThat(updated.get("ngCodes").get(0).get("id").asString()).as("改已有的，ID 不变").isEqualTo(ng1);
        // 不传 ngCodes：不改
        JsonNode kept = body(update(updated, ""), 200);
        assertThat(kept.get("ngCodes").size()).isEqualTo(2);
    }

    @Test
    void 告警代码随型号保存_级别默认告警_列表只带个数() throws Exception {
        String op = body(call(post(OPS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"OCV1"},"polarity":"NONE","activate":true}""".formatted(code("OP")))),
                201).get("id").asString();
        JsonNode model = body(call(post(MODELS).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"OCV 测试仪","operationIds":["%s"],"activate":true,"alarms":[
                  {"code":"A001","names":{"zh-CN":"探针接触不良","en-US":"Probe contact error"},"level":"FAULT","handling":"清洁探针"},
                  {"code":"A002","names":{"zh-CN":"温度偏高"}}]}""".formatted(code("EM"), op))), 201);
        JsonNode alarms = model.get("alarms");
        assertThat(alarms.size()).isEqualTo(2);
        assertThat(alarms.get(0).get("level").asString()).isEqualTo("FAULT");
        assertThat(alarms.get(1).get("level").asString()).isEqualTo("WARNING");
        JsonNode listed = find(body(call(get(MODELS)), 200), model.get("id").asString());
        assertThat(listed.get("alarmCount").asInt()).isEqualTo(2);
        assertThat(listed.get("alarms").isEmpty()).isTrue();

        assertThat(error(call(put(MODELS + "/" + model.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"%s","name":"OCV 测试仪","operationIds":["%s"],"version":%d,"alarms":[
                          {"code":"A001","names":{"zh-CN":"a"}},{"code":"A001","names":{"zh-CN":"b"}}]}"""
                        .formatted(model.get("code").asString(), op, model.get("version").asInt())))))
                .isEqualTo("masterdata.equipmentModel.alarmCodeDuplicated");
        // 不传 alarms：不改
        JsonNode kept = body(call(put(MODELS + "/" + model.get("id").asString()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"%s","name":"OCV 测试仪 2","operationIds":["%s"],"version":%d}"""
                        .formatted(model.get("code").asString(), op, model.get("version").asInt()))), 200);
        assertThat(kept.get("alarms").size()).isEqualTo(2);
    }

    // ---------- 工具 ----------

    private MockHttpServletResponse update(JsonNode op, String extra) throws Exception {
        return call(put(OPS + "/" + op.get("id").asString()).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","names":{"zh-CN":"正极涂布"},"polarity":"CATHODE","sortOrder":0%s,"version":%d}"""
                .formatted(op.get("code").asString(), extra, op.get("version").asInt())));
    }

    private static String code(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static JsonNode find(JsonNode all, String id) {
        for (JsonNode node : all) {
            if (node.get("id").asString().equals(id)) {
                return node;
            }
        }
        throw new AssertionError("没有找到 " + id);
    }

    private String error(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(400, 499);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).get("code").asString();
    }

    private MockHttpServletResponse call(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.with(MANAGER).with(xsrf())).andReturn().getResponse();
    }

    private JsonNode body(MockHttpServletResponse response, int expectedStatus) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
