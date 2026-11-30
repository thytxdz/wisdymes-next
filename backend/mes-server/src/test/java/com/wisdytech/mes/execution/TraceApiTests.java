package com.wisdytech.mes.execution;

import com.wisdytech.mes.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 产品全流程追溯（2026-11-29，验证版）：沿谱系边找来源和去向、确定程度取路径上最弱的一环（多条路径取最确定的）、
 * 最下游的影响范围统计、从原材料批次出发按上料时间窗正查、没有权限不能查。
 * <p>
 * 这里直接往表里写在制品、过站记录、谱系边（不经过进出站），只测查询规则。
 */
@IntegrationTest
class TraceApiTests {

    private static final RequestPostProcessor QA = user("qa").authorities(() -> "execution.trace.read");
    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-11-27T08:00:00+01:00");
    private static final AtomicLong IDS = new AtomicLong(910_000_000_000_000_000L);

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    final Map<String, Long> units = new HashMap<>();
    String prefix;
    long equipment;

    /**
     * 浆料 SL1、SL2 → 涂布卷 R1（SL1 确定）、R2（SL2 确定，SL1 过渡）→ 卷芯 J1（R1 确定）、J2（R1、R2 都"可能"）
     * → 配对 J2+J1→J1 → 电芯 C1（J1 换码）。涂布机在 R1 生产快结束时上了铝箔批次 AL。
     */
    @BeforeEach
    void setUp() {
        prefix = "T" + UUID.randomUUID().toString().substring(0, 6) + "-";
        equipment = IDS.incrementAndGet();
        for (String c : new String[]{"SL1", "SL2", "R1", "R2", "J1", "J2", "C1"}) {
            units.put(c, unit(c));
        }
        pass("SL1", 0, 60, "OK");
        pass("SL2", 60, 120, "OK");
        pass("R1", 70, 130, "OK");
        pass("R2", 140, 200, "OK");
        pass("J1", 300, 305, "OK");
        pass("J2", 310, 315, "OK");
        pass("C1", 400, 405, "OK");
        edge("SL1", "R1", "CONSUME", "CONFIRMED");
        edge("SL2", "R2", "CONSUME", "CONFIRMED");
        edge("SL1", "R2", "CONSUME", "TRANSITION");
        edge("R1", "J1", "CONSUME", "CONFIRMED");
        edge("R1", "J2", "CONSUME", "POSSIBLE");
        edge("R2", "J2", "CONSUME", "POSSIBLE");
        edge("J2", "J1", "MERGE", "CONFIRMED");
        edge("J1", "C1", "RENAME", "CONFIRMED");
        jdbc.sql("""
                        insert into production.material_load (feeding_point_id, point_code, location_id, equipment_ids,
                            warehouse_id, lot_id, lot_no, material_id, loaded_qty, current_qty, status, loaded_by,
                            loaded_at, unloaded_by, unloaded_at)
                        values (1, 'P1', 1, cast(:eq as jsonb), 1, 1, :lot, 1, 100, 0, 'UNLOADED', 'qa', :from, 'qa', :to)""")
                .param("eq", "[\"" + equipment + "\"]").param("lot", prefix + "AL")
                .param("from", T0.plusMinutes(125)).param("to", T0.plusMinutes(135)).update();
    }

    @Test
    void backwardFromCellFindsAllSourcesWithCertainty() throws Exception {
        JsonNode r = trace(prefix + "C1");
        assertThat(r.get("found").asBoolean()).isTrue();
        assertThat(r.get("queryKind").asString()).isEqualTo("UNIT");
        assertThat(r.get("upCount").asInt()).isEqualTo(6);
        assertThat(r.get("downCount").asInt()).isZero();
        Map<String, String> c = certainties(r);
        assertThat(c).containsEntry("C1", "CONFIRMED").containsEntry("J1", "CONFIRMED")
                // J2 合并进了 J1（确定）；R2 只能经过 J2 → R2 这条"可能"的边到达
                .containsEntry("J2", "CONFIRMED")
                .containsEntry("R2", "POSSIBLE")
                .containsEntry("SL2", "POSSIBLE")
                // R1 有确定的路径（R1 → J1 → C1），取最确定的
                .containsEntry("R1", "CONFIRMED")
                .containsEntry("SL1", "CONFIRMED");
        assertThat(r.get("recall").isNull()).isTrue();
    }

    @Test
    void forwardFromSlurryTakesTheWeakestLinkAndCountsLeaves() throws Exception {
        JsonNode r = trace(prefix + "SL2");
        Map<String, String> c = certainties(r);
        assertThat(c).containsEntry("R2", "CONFIRMED")
                .containsEntry("J2", "POSSIBLE")
                .containsEntry("J1", "POSSIBLE")
                .containsEntry("C1", "POSSIBLE");
        assertThat(c).doesNotContainKeys("R1", "SL1");
        JsonNode recall = r.get("recall");
        assertThat(recall.get("possible").asInt()).isEqualTo(1);
        assertThat(recall.get("confirmed").asInt()).isZero();

        JsonNode s1 = trace(prefix + "SL1");
        Map<String, String> c1 = certainties(s1);
        assertThat(c1).containsEntry("R2", "TRANSITION").containsEntry("C1", "CONFIRMED");
    }

    @Test
    void forwardFromMaterialLotUsesLoadingWindow() throws Exception {
        JsonNode r = trace(prefix + "AL");
        assertThat(r.get("queryKind").asString()).isEqualTo("LOT");
        Map<String, String> c = certainties(r);
        // 铝箔在 R1 的加工时段上着（R1 70～130 分钟，上料 125～135）；SL2 到 120 分钟结束、R2 从 140 分钟开始，都不算
        assertThat(c).containsKeys("R1", "J1", "C1").doesNotContainKey("R2");
        assertThat(r.get("lotUses").size()).isEqualTo(1);
    }

    @Test
    void passDetailShowsInputsAndOutputs() throws Exception {
        JsonNode r = trace(prefix + "R2");
        JsonNode self = null;
        for (JsonNode w : r.get("wips")) {
            if ("self".equals(w.get("relation").asString())) {
                self = w;
            }
        }
        assertThat(self).isNotNull();
        String body = mvc.perform(get("/api/execution/trace/passes/" + self.get("passId").asString())
                        .param("inTime", self.get("inTime").asString()).with(QA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode d = json.readTree(body);
        assertThat(d.get("inputs").size()).isEqualTo(2);
        assertThat(d.get("outputs").size()).isEqualTo(1);
    }

    @Test
    void unknownCodeIsNotFoundAndPermissionIsRequired() throws Exception {
        assertThat(trace(prefix + "NOPE").get("found").asBoolean()).isFalse();
        mvc.perform(get("/api/execution/trace").param("code", prefix + "C1").with(user("nobody")))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------

    private JsonNode trace(String code) throws Exception {
        String body = mvc.perform(get("/api/execution/trace").param("code", code).with(QA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body);
    }

    private Map<String, String> certainties(JsonNode r) {
        Map<String, String> map = new HashMap<>();
        for (JsonNode w : r.get("wips")) {
            map.put(w.get("code").asString().substring(prefix.length()), w.get("certainty").asString());
        }
        return map;
    }

    private long unit(String code) {
        long id = IDS.incrementAndGet();
        jdbc.sql("""
                        insert into execution.unit (id, code, material_id, batch_id, work_order_id, step_id, operation_id,
                            state, created_event, created_at, updated_at)
                        values (:id, :code, 1, 1, 1, 1, 1, 'DONE', :ev, :t, :t)""")
                .param("id", id).param("code", prefix + code).param("ev", UUID.randomUUID()).param("t", T0).update();
        return id;
    }

    private void pass(String code, int fromMin, int toMin, String result) {
        jdbc.sql("""
                        insert into execution.pass_record (id, in_time, unit_id, unit_code, work_order_id, batch_id,
                            step_id, operation_id, station_id, equipment_id, production_day, out_time, result, in_event)
                        values (:id, :in, :u, :code, 1, 1, 1, 1, 1, :eq, date '2026-11-27', :out, :r, :ev)""")
                .param("id", IDS.incrementAndGet()).param("in", T0.plusMinutes(fromMin)).param("u", units.get(code))
                .param("code", prefix + code).param("eq", equipment).param("out", T0.plusMinutes(toMin))
                .param("r", result).param("ev", UUID.randomUUID()).update();
    }

    private void edge(String parent, String child, String relation, String certainty) {
        jdbc.sql("""
                        insert into execution.genealogy_edge (parent_unit_id, parent_code, child_unit_id, child_code,
                            relation, certainty, operation_id, occurred_at, created_event)
                        values (:p, :pc, :c, :cc, :rel, :cert, 1, :t, :ev)""")
                .param("p", units.get(parent)).param("pc", prefix + parent).param("c", units.get(child))
                .param("cc", prefix + child).param("rel", relation).param("cert", certainty).param("t", T0)
                .param("ev", UUID.randomUUID()).update();
    }
}
