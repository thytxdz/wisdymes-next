package com.wisdytech.mes.masterdata;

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
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.wisdytech.mes.TestRequests.xsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 工厂结构的接口测试：树形主数据要测的那些，再加上工厂模型的层级规则（ISA-95：厂区 → 工段 → 产线 → 工位，
 * 车间是平行的物理位置）。
 */
@IntegrationTest
class PlantApiTests {

    private static final String URL = "/api/masterdata/plant-units";
    private static final RequestPostProcessor MANAGER = user("zhangsan").authorities(
            () -> "masterdata.plant.read", () -> "masterdata.plant.create", () -> "masterdata.plant.edit",
            () -> "masterdata.plant.delete");
    private static final RequestPostProcessor VIEWER = user("lisi").authorities(() -> "masterdata.plant.read");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    /** 一套完整的结构：厂区、正极工段、正极线、匀浆和涂布两个车间，以及跨车间的两个工位。 */
    private record Plant(long site, long area, long line, long mixingShop, long coatingShop, long mixing,
                         long coating) {
    }

    private Plant plant() throws Exception {
        long site = id(create("SITE", null, null, "{\"address\":\" 一号路 \"}"));
        long area = id(create("AREA", site, null, ""));
        long line = id(create("LINE", area, null, "{\"lineType\":\"PRODUCTION\"}"));
        long mixingShop = id(create("WORKSHOP", site, null, ""));
        long coatingShop = id(create("WORKSHOP", site, null, ""));
        long mixing = id(create("STATION", line, mixingShop, ""));
        long coating = id(create("STATION", line, coatingShop, ""));
        return new Plant(site, area, line, mixingShop, coatingShop, mixing, coating);
    }

    @Test
    void 建一套完整的工厂结构_产线可以跨车间_查询_修改_删除() throws Exception {
        Plant p = plant();
        JsonNode all = body(call(VIEWER, get(URL)), 200);
        JsonNode site = find(all, p.site());
        assertThat(site.get("kind").asString()).isEqualTo("SITE");
        assertThat(site.get("address").asString()).isEqualTo("一号路");
        assertThat(site.get("status").asString()).isEqualTo("DRAFT");
        assertThat(find(all, p.line()).get("lineType").asString()).isEqualTo("PRODUCTION");
        // 同一条产线的两个工位在两个车间里
        assertThat(find(all, p.mixing()).get("parentId").asLong()).isEqualTo(p.line());
        assertThat(find(all, p.mixing()).get("workshopId").asLong()).isEqualTo(p.mixingShop());
        assertThat(find(all, p.coating()).get("workshopId").asLong()).isEqualTo(p.coatingShop());
        // 只对某种节点有意义的字段，其他节点为空
        assertThat(find(all, p.area()).get("address").isNull()).isTrue();
        assertThat(find(all, p.area()).get("lineType").isNull()).isTrue();

        // 草稿的工位可以换到别的车间
        JsonNode moved = body(update(p.coating(), p.line(), p.mixingShop(), "新名字"), 200);
        assertThat(moved.get("workshopId").asLong()).isEqualTo(p.mixingShop());
        assertThat(moved.get("name").asString()).isEqualTo("新名字");

        assertThat(call(MANAGER, delete(URL + "/" + p.coating())).getStatus()).isEqualTo(204);
        assertThat(call(MANAGER, get(URL + "/" + p.coating())).getStatus()).isEqualTo(404);
        List<String> actions = jdbc.sql("""
                        select action from platform.audit_log
                        where entity_type = 'masterdata.plant_unit' and entity_id = :id order by id""")
                .param("id", String.valueOf(p.coating())).query(String.class).list();
        assertThat(actions).containsExactly("CREATE", "UPDATE", "DELETE");
    }

    @Test
    void 层级必须对_产线的上级必须是工段_工位必须有车间() throws Exception {
        Plant p = plant();
        assertThat(body(create("LINE", p.site(), null, "{\"lineType\":\"PRODUCTION\"}"), 400).get("message").asString())
                .isEqualTo("产线必须属于一个工段");
        assertThat(body(create("AREA", null, null, ""), 400).get("code").asString())
                .isEqualTo("masterdata.plant.parentRequired.AREA");
        assertThat(body(create("SITE", p.site(), null, ""), 400).get("code").asString())
                .isEqualTo("masterdata.plant.siteHasNoParent");
        // 工位的车间、产线的产线类型是"启用前必填"：草稿可以先不选，启用时必须选
        assertThat(create("STATION", p.line(), null, "").getStatus()).isEqualTo(201);
        assertThat(body(create("STATION", p.line(), null, "{\"activate\":true}"), 400).get("fieldErrors")
                .findValuesAsString("field")).containsExactly("workshopId");
        // 车间字段只能填车间
        assertThat(body(create("STATION", p.line(), p.area(), ""), 400).get("code").asString())
                .isEqualTo("masterdata.plant.workshopNotFound");
        JsonNode draftLine = body(create("LINE", p.area(), null, ""), 201);
        assertThat(draftLine.get("missing").valueStream().map(JsonNode::asString).toList()).containsExactly("lineType");
    }

    @Test
    void 工位所在的车间必须和工位在同一个厂区() throws Exception {
        Plant p = plant();
        long otherSite = id(create("SITE", null, null, ""));
        String otherShopCode = newCode();
        id(createWithCode(otherShopCode, "WORKSHOP", otherSite, null, ""));
        long otherShop = jdbc.sql("select id from masterdata.plant_unit where code = :c").param("c", otherShopCode)
                .query(Long.class).single();
        assertThat(body(create("STATION", p.line(), otherShop, ""), 400).get("message").asString())
                .isEqualTo("车间 " + otherShopCode + " 和工位不在同一个厂区");
        // 把带着工位的草稿工段搬到别的厂区也不行：工位所在的车间还在原厂区
        assertThat(body(update(p.area(), otherSite, null, "正极"), 400).get("code").asString())
                .isEqualTo("masterdata.plant.workshopOtherSite");
    }

    @Test
    void 上级和车间启用后下级才能启用_有启用的下级时不能停用() throws Exception {
        Plant p = plant();
        assertThat(body(status("activate", p.area()), 400).get("code").asString())
                .isEqualTo("masterdata.plant.parentNotActive");
        // 同一批里有上级、车间和工位：先启用浅的，所以能成功
        assertThat(status("activate", p.mixing(), p.line(), p.area(), p.mixingShop(), p.site()).getStatus())
                .isEqualTo(204);
        // 工位所在的车间没启用，不能启用工位
        assertThat(body(status("activate", p.coating()), 400).get("message").asString())
                .startsWith("车间 ").endsWith(" 还没有启用，请先启用车间");

        assertThat(body(status("deactivate", p.line()), 409).get("code").asString())
                .isEqualTo("masterdata.plant.hasActiveChildren");
        // 车间里还有启用的工位，也不能停用
        assertThat(body(status("deactivate", p.mixingShop()), 409).get("code").asString())
                .isEqualTo("masterdata.plant.hasActiveChildren");
        assertThat(status("deactivate", p.line(), p.mixing()).getStatus()).isEqualTo(204);
        assertThat(body(call(VIEWER, get(URL + "/" + p.line())), 200).get("status").asString()).isEqualTo("INACTIVE");
    }

    @Test
    void 启用后不能删除_不能改编码_不能换上级或车间() throws Exception {
        Plant p = plant();
        status("activate", p.site(), p.area(), p.line(), p.mixingShop(), p.coatingShop(), p.mixing());
        assertThat(body(call(MANAGER, delete(URL + "/" + p.mixing())), 409).get("code").asString())
                .isEqualTo("platform.status.deleteNotDraft");
        assertThat(body(update(p.mixing(), p.line(), p.coatingShop(), "匀浆"), 400).get("code").asString())
                .isEqualTo("masterdata.plant.structureLocked");
        JsonNode current = body(call(VIEWER, get(URL + "/" + p.mixing())), 200);
        MockHttpServletResponse renaming = call(MANAGER, put(URL + "/" + p.mixing())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"code":"%s","name":"x","parentId":%d,"workshopId":%d,"sortOrder":0,"version":%d}"""
                        .formatted(newCode(), p.line(), p.mixingShop(), current.get("version").asInt())));
        assertThat(body(renaming, 400).get("code").asString()).isEqualTo("platform.status.codeLocked");
        // 改名字、顺序照常可以
        assertThat(update(p.mixing(), p.line(), p.mixingShop(), "匀浆一号").getStatus()).isEqualTo(200);
    }

    @Test
    void 有下级不能删除_车间里有工位不能删除() throws Exception {
        Plant p = plant();
        assertThat(body(call(MANAGER, delete(URL + "/" + p.line())), 409).get("code").asString())
                .isEqualTo("masterdata.plant.hasChildren");
        call(MANAGER, delete(URL + "/" + p.coating()));
        assertThat(body(call(MANAGER, delete(URL + "/" + p.mixingShop())), 409).get("code").asString())
                .isEqualTo("masterdata.plant.workshopHasStations");
        call(MANAGER, delete(URL + "/" + p.mixing()));
        assertThat(call(MANAGER, delete(URL + "/" + p.mixingShop())).getStatus()).isEqualTo(204);
        assertThat(call(MANAGER, delete(URL + "/" + p.line())).getStatus()).isEqualTo(204);
    }

    @Test
    void 编码在整个工厂结构里唯一_按用户语言提示_删除后可以重新使用() throws Exception {
        Plant p = plant();
        String code = newCode();
        long station = id(createWithCode(code, "STATION", p.line(), p.mixingShop(), ""));
        // 工位编码和车间编码也不能重复
        assertThat(body(createWithCode(code, "WORKSHOP", p.site(), null, ""), 409).get("message").asString())
                .isEqualTo("编码 " + code + " 已存在（厂区、工段、产线、工位、车间的编码不能重复）");
        MockHttpServletResponse en = call(MANAGER, post(URL).header("Accept-Language", "en-US")
                .contentType(MediaType.APPLICATION_JSON).content(body(code, "WORKSHOP", p.site(), null, "")));
        assertThat(body(en, 409).get("message").asString()).startsWith("Code " + code + " already exists");
        call(MANAGER, delete(URL + "/" + station));
        assertThat(createWithCode(code, "STATION", p.line(), p.mixingShop(), "").getStatus()).isEqualTo(201);
    }

    @Test
    void 两人同时修改时后保存的人收到提示_填写有误逐个字段提示_只有查看权限不能新建() throws Exception {
        long site = id(create("SITE", null, null, ""));
        String edit = """
                {"code":"%s","name":"%s","sortOrder":0,"version":0}""";
        String code = body(call(VIEWER, get(URL + "/" + site)), 200).get("code").asString();
        assertThat(call(MANAGER, put(URL + "/" + site).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted(code, "第一个人"))).getStatus()).isEqualTo(200);
        assertThat(body(call(MANAGER, put(URL + "/" + site).contentType(MediaType.APPLICATION_JSON)
                .content(edit.formatted(code, "第二个人"))), 409).get("code").asString())
                .isEqualTo("platform.data.staleVersion");

        MockHttpServletResponse invalid = call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"含 空格","name":"","sortOrder":-1}"""));
        assertThat(body(invalid, 400).get("fieldErrors").findValuesAsString("field"))
                .containsExactlyInAnyOrder("kind", "code", "sortOrder");

        assertThat(call(VIEWER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(body(newCode(), "SITE", null, null, ""))).getStatus()).isEqualTo(403);
    }

    // ---------- 工具 ----------

    private static String newCode() {
        return "PL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    /** extra 是额外字段的 JSON（例如 {"lineType":"PRODUCTION"}），为空字符串表示没有。 */
    private static String body(String code, String kind, Long parentId, Long workshopId, String extra) {
        String fields = """
                "kind":"%s","code":"%s","name":"%s","parentId":%s,"workshopId":%s"""
                .formatted(kind, code, kind + "-" + code, parentId, workshopId);
        String more = extra.isEmpty() ? "" : "," + extra.substring(1, extra.length() - 1);
        return "{" + fields + more + "}";
    }

    private MockHttpServletResponse create(String kind, Long parentId, Long workshopId, String extra) throws Exception {
        return createWithCode(newCode(), kind, parentId, workshopId, extra);
    }

    private MockHttpServletResponse createWithCode(String code, String kind, Long parentId, Long workshopId,
                                                   String extra) throws Exception {
        return call(MANAGER, post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(body(code, kind, parentId, workshopId, extra)));
    }

    /** 先读最新的版本号和编码，改上级、车间和名称（产线保留原来的产线类型）。 */
    private MockHttpServletResponse update(long id, Long parentId, Long workshopId, String name) throws Exception {
        JsonNode current = body(call(VIEWER, get(URL + "/" + id)), 200);
        String lineType = current.get("lineType").isNull() ? "null" : "\"" + current.get("lineType").asString() + "\"";
        return call(MANAGER, put(URL + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"%s","name":"%s","parentId":%s,"workshopId":%s,"lineType":%s,"sortOrder":0,"version":%d}"""
                .formatted(current.get("code").asString(), name, parentId, workshopId, lineType,
                        current.get("version").asInt())));
    }

    private MockHttpServletResponse status(String action, long... ids) throws Exception {
        String list = Arrays.stream(ids).mapToObj(String::valueOf).collect(Collectors.joining(","));
        return call(MANAGER, post(URL + "/" + action).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[" + list + "]}"));
    }

    private static JsonNode find(JsonNode all, long id) {
        for (JsonNode node : all) {
            if (node.get("id").asLong() == id) {
                return node;
            }
        }
        throw new AssertionError("没有找到 " + id);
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
