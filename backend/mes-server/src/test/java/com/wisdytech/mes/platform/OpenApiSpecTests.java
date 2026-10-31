package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 把后端的接口定义写到前端目录（frontend/apps/admin/src/api/openapi.json）。
 * <p>
 * 门禁接着会用它重新生成前端的 TypeScript 类型再做类型检查：后端改了字段、前端没跟上，前端类型检查就会失败。
 */
@IntegrationTest
class OpenApiSpecTests {

    static final Path SPEC = Path.of("../../frontend/apps/admin/src/api/openapi.json");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Test
    void 导出接口定义给前端() throws Exception {
        String body = mvc.perform(get("/v3/api-docs").with(user("openapi")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        ObjectNode spec = (ObjectNode) json.readTree(body);
        // 服务器地址随运行环境变化，不放进定义文件
        spec.remove("servers");
        assertThat(spec.get("paths").has("/api/masterdata/materials")).isTrue();

        String pretty = json.writerWithDefaultPrettyPrinter().writeValueAsString(spec) + "\n";
        if (!Files.exists(SPEC) || !Files.readString(SPEC).equals(pretty)) {
            Files.createDirectories(SPEC.getParent());
            Files.writeString(SPEC, pretty);
        }
    }
}
