package com.wisdytech.mes.execution.engine;

import com.wisdytech.mes.execution.engine.EventModels.Rejected;
import com.wisdytech.mes.execution.engine.EventModels.Station;
import com.wisdytech.mes.execution.engine.EventModels.UnitCommand;
import com.wisdytech.mes.execution.engine.EventModels.UnitOutcome;
import com.wisdytech.mes.execution.UnitHolds;
import com.wisdytech.mes.execution.engine.ShopFloorSnapshot.Route;
import com.wisdytech.mes.masterdata.OperationCatalog.OperationRule;
import com.wisdytech.mes.planning.BatchDirectory.BatchState;
import com.wisdytech.mes.planning.BatchLifecycle;
import com.wisdytech.mes.planning.WorkOrderSpecs;
import com.wisdytech.mes.planning.WorkOrderRoutes.RouteStep;
import com.wisdytech.mes.production.EquipmentActivations;
import com.wisdytech.mes.production.EquipmentActivations.ActiveBatch;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 一个在制品的进站和出站规则（2026-11-25 第一版，架构文档决策记录"EIP 第一版"）。
 * <p>
 * 所有校验都在写数据之前做完，拒绝时直接抛 {@link Rejected}，不需要回滚；调用方保证在一个事务里。
 * <ul>
 *   <li>进站，条码不认识：只能在赋码工序或段的第一道工序诞生；批次 = 设备当前激活的批次（没有激活就拒绝）；
 *       批次必须是已下达或生产中；激活匹配上的工单里要有这道工序（产线对得上）。批次的第一个在制品诞生时，
 *       通知计划管理把批次改成"生产中"。</li>
 *   <li>进站，条码认识：在制品必须在"等下一道"；这台设备的工序必须是流程里的下一道（同一段里的下一步），产线对得上；
 *       批次不能是暂停、已完工。同一个工位重复进站算成功（设备重发）。在制品保持自己的批次。</li>
 *   <li>冻结（2026-11-26）：进站前问质量模块的 {@link UnitHolds}，被冻结单拦住就拒绝（新诞生的按批次、工单判断）；
 *       返工、复测指定了下一步（{@code next_step_id}）时按指定的步骤校验，进站后清空。已报废的不能进站。</li>
 *   <li>出站：在制品必须在这个工位进站了还没出站。OK → 下一道或本段做完（DONE）；NG 要带工序登记过的 NG 代码
 *       → 等处置（HOLD_NG）。结果参数原样保存。</li>
 * </ul>
 */
@Component
class StationEngine {

    static final String WAITING = "WAITING";
    static final String IN_PROCESS = "IN_PROCESS";
    static final String HOLD_NG = "HOLD_NG";
    static final String DONE = "DONE";
    static final String SCRAPPED = "SCRAPPED";

    private final JdbcClient jdbc;
    private final ShopFloorSnapshot snapshot;
    private final EquipmentActivations activations;
    private final BatchLifecycle lifecycle;
    private final UnitHolds holds;
    private final WorkOrderSpecs specs;
    /** 已经通知过开工的批次（本进程内），避免每颗电芯都去更新计划 */
    private final Set<Long> startedBatches = ConcurrentHashMap.newKeySet();

    StationEngine(JdbcClient jdbc, ShopFloorSnapshot snapshot, EquipmentActivations activations,
                  BatchLifecycle lifecycle, UnitHolds holds, WorkOrderSpecs specs) {
        this.jdbc = jdbc;
        this.specs = specs;
        this.holds = holds;
        this.snapshot = snapshot;
        this.activations = activations;
        this.lifecycle = lifecycle;
    }

    record UnitRow(long id, String code, long materialId, long batchId, long workOrderId, long stepId,
                   long operationId, String state, Long stationId, Long passId, OffsetDateTime passInTime,
                   Long nextStepId) {
    }

    private Optional<UnitRow> lock(String code) {
        return jdbc.sql("""
                        select id, code, material_id, batch_id, work_order_id, step_id, operation_id, state,
                               station_id, pass_id, pass_in_time, next_step_id
                        from execution.unit where code = :code for update""")
                .param("code", code)
                .query((rs, i) -> new UnitRow(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
                        rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getString(8), (Long) rs.getObject(9),
                        (Long) rs.getObject(10), rs.getObject(11, OffsetDateTime.class), (Long) rs.getObject(12)))
                .optional();
    }

    // ---------- 进站 ----------

    UnitOutcome in(Station st, UnitCommand cmd) {
        String code = requireCode(cmd);
        Optional<UnitRow> found = lock(code);
        if (found.isEmpty()) {
            return birth(st, code);
        }
        UnitRow u = found.get();
        switch (u.state()) {
            case HOLD_NG -> throw new Rejected("execution.unitOnHold", code);
            case DONE -> throw new Rejected("execution.unitDone", code);
            case SCRAPPED -> throw new Rejected("execution.unitScrapped", code);
            case IN_PROCESS -> {
                if (u.stationId() != null && u.stationId() == st.stationId()) {
                    return UnitOutcome.ok(code, IN_PROCESS, st.operationCode());
                }
                throw new Rejected("execution.unitInProcessElsewhere", code);
            }
            default -> {
            }
        }
        Route route = snapshot.route(u.workOrderId());
        RouteStep current = route.step(u.stepId())
                .orElseThrow(() -> new Rejected("execution.routeMissing", code));
        // 返工、复测指定了下一步时按指定的走，否则按流程的下一步
        RouteStep expected = (u.nextStepId() != null ? route.step(u.nextStepId()) : route.next(current))
                .orElseThrow(() -> new Rejected("execution.unitDone", code));
        if (expected.operationId() != st.operationId()) {
            throw new Rejected("execution.wrongOperation", code, st.operationCode(), expected.operationCode());
        }
        if (!expected.lineIds().isEmpty() && !expected.lineIds().contains(st.lineId())) {
            throw new Rejected("execution.wrongLine", code, expected.operationCode());
        }
        requireNotHeld(u.id(), u.batchId(), u.workOrderId(), expected, code);
        requireOpen(u.batchId(), code);

        long passId = insertPass(st, u.id(), code, u.workOrderId(), u.batchId(), expected);
        jdbc.sql("""
                        update execution.unit set state = 'IN_PROCESS', step_id = :step, operation_id = :op,
                            line_id = :line, station_id = :station, equipment_id = :eq, pass_id = :pass,
                            pass_in_time = :t, next_step_id = null, updated_at = now(), version = version + 1
                        where id = :id""")
                .param("step", expected.id()).param("op", expected.operationId()).param("line", st.lineId())
                .param("station", st.stationId()).param("eq", st.equipmentId()).param("pass", passId)
                .param("t", st.time()).param("id", u.id())
                .update();
        return UnitOutcome.ok(code, IN_PROCESS, st.operationCode());
    }

    /** 不认识的条码：在这里诞生 */
    private UnitOutcome birth(Station st, String code) {
        OperationRule op = snapshot.operation(st.operationId());
        ActiveBatch active = activations.current(st.equipmentId())
                .orElseThrow(() -> new Rejected("execution.noActiveBatch", code, st.equipmentCode()));
        requireOpen(active.batchId(), code);
        Route route = snapshot.route(active.workOrderId());
        RouteStep step = route.find(st.operationId(), st.lineId())
                .orElseThrow(() -> new Rejected("execution.notInRoute", code, st.operationCode()));
        if (!(op != null && op.codingPoint()) && !route.isFirstOfSegment(step)) {
            throw new Rejected("execution.unknownUnit", code, st.operationCode());
        }
        requireNotHeld(null, active.batchId(), active.workOrderId(), step, code);
        long materialId = route.materialId();
        Long unitId = jdbc.sql("""
                        insert into execution.unit (code, material_id, batch_id, work_order_id, step_id, operation_id,
                            state, line_id, station_id, equipment_id, created_event, created_at, updated_at)
                        values (:code, :material, :batch, :wo, :step, :op, 'IN_PROCESS', :line, :station, :eq, :event,
                            now(), now())
                        on conflict (code) do nothing returning id""")
                .param("code", code).param("material", materialId).param("batch", active.batchId())
                .param("wo", active.workOrderId()).param("step", step.id()).param("op", step.operationId())
                .param("line", st.lineId()).param("station", st.stationId()).param("eq", st.equipmentId())
                .param("event", st.eventId())
                .query(Long.class).optional().orElse(null);
        if (unitId == null) {
            // 别的实例刚刚用同一个条码建了在制品（两台设备同时上报同一个码）
            throw new Rejected("execution.codeTaken", code);
        }
        long passId = insertPass(st, unitId, code, active.workOrderId(), active.batchId(), step);
        jdbc.sql("update execution.unit set pass_id = :pass, pass_in_time = :t where id = :id")
                .param("pass", passId).param("t", st.time()).param("id", unitId).update();
        if (startedBatches.add(active.batchId())) {
            lifecycle.markStarted(active.batchId(), active.workOrderId());
        }
        return UnitOutcome.ok(code, IN_PROCESS, st.operationCode());
    }

    private long insertPass(Station st, long unitId, String code, long workOrderId, long batchId, RouteStep step) {
        return jdbc.sql("""
                        insert into execution.pass_record (in_time, unit_id, unit_code, work_order_id, batch_id, step_id,
                            operation_id, line_id, station_id, equipment_id, production_day, shift_id, in_event, offline,
                            operator_id, team_id, spec_revision)
                        values (:t, :unit, :code, :wo, :batch, :step, :op, :line, :station, :eq, :day, :shift, :event,
                            :offline, :operator, :team, :spec)
                        returning id""")
                .param("t", st.time()).param("unit", unitId).param("code", code).param("wo", workOrderId)
                .param("batch", batchId).param("step", step.id()).param("op", step.operationId())
                .param("line", st.lineId()).param("station", st.stationId()).param("eq", st.equipmentId())
                .param("day", st.productionDay()).param("shift", st.shiftId()).param("event", st.eventId())
                .param("offline", st.offline()).param("operator", st.operatorId()).param("team", st.teamId())
                // 进站时工单工艺快照的版本号（2026-11-29）：快照升版后，追溯仍能还原当时的工艺
                .param("spec", specs.currentRevision(workOrderId))
                .query(Long.class).single();
    }

    // ---------- 出站 ----------

    UnitOutcome out(Station st, UnitCommand cmd) {
        String code = requireCode(cmd);
        UnitRow u = lock(code).orElseThrow(() -> new Rejected("execution.unitUnknown", code));
        if (!IN_PROCESS.equals(u.state()) || u.stationId() == null || u.stationId() != st.stationId()) {
            throw new Rejected("execution.unitNotInStation", code, st.stationCode());
        }
        String result = checkResult(code, cmd, u.operationId());
        String ngCode = StringUtils.hasText(cmd.ngCode()) ? cmd.ngCode().strip() : null;
        Route route = snapshot.route(u.workOrderId());
        RouteStep current = route.step(u.stepId()).orElseThrow(() -> new Rejected("execution.routeMissing", code));
        String next = "NG".equals(result) ? HOLD_NG : route.next(current).isPresent() ? WAITING : DONE;

        jdbc.sql("""
                        update execution.pass_record set out_time = :t, result = :r, ng_code = :ng,
                            params = cast(:params as jsonb), out_event = :event,
                            operator_id = coalesce(operator_id, :operator), team_id = coalesce(team_id, :team)
                        where id = :id and in_time = :inTime""")
                .param("t", st.time()).param("r", result).param("ng", "NG".equals(result) ? ngCode : null)
                .param("params", cmd.params()).param("event", st.eventId())
                .param("operator", st.operatorId()).param("team", st.teamId())
                .param("id", u.passId()).param("inTime", u.passInTime())
                .update();
        jdbc.sql("""
                        update execution.unit set state = :state, updated_at = now(), version = version + 1
                        where id = :id""")
                .param("state", next).param("id", u.id()).update();
        return UnitOutcome.ok(code, next, current.operationCode());
    }

    // ---------- 一步过站 ----------

    /**
     * 进站后马上出站（工位终端的"一步过站"、不分进出站的设备）。结果不填按 OK。
     * 出站结果、NG 代码先校验（按这个工位的工序），通过了才进站，所以不会出现"进站成功、出站被拒绝"的半截状态。
     */
    UnitOutcome pass(Station st, UnitCommand cmd) {
        String code = requireCode(cmd);
        UnitCommand c = StringUtils.hasText(cmd.result()) ? cmd
                : new UnitCommand(cmd.code(), "OK", cmd.ngCode(), cmd.params());
        checkResult(code, c, st.operationId());
        in(st, c);
        return out(st, c);
    }

    /** 出站结果只能是 OK / NG；NG 要带这道工序登记过的 NG 代码。返回大写的结果 */
    private String checkResult(String code, UnitCommand cmd, long operationId) {
        String result = cmd.result() == null ? "" : cmd.result().strip().toUpperCase();
        if (!"OK".equals(result) && !"NG".equals(result)) {
            throw new Rejected("execution.resultInvalid", code);
        }
        if ("NG".equals(result)) {
            String ngCode = StringUtils.hasText(cmd.ngCode()) ? cmd.ngCode().strip() : null;
            if (ngCode == null) {
                throw new Rejected("execution.ngCodeRequired", code);
            }
            OperationRule op = snapshot.operation(operationId);
            if (op != null && !op.ngCodes().isEmpty() && !op.ngCodes().contains(ngCode)) {
                throw new Rejected("execution.ngCodeUnknown", code, ngCode, op.code());
            }
        }
        return result;
    }

    // ---------- 公共 ----------

    private void requireNotHeld(Long unitId, long batchId, long workOrderId, RouteStep step, String code) {
        holds.blocking(unitId, batchId, workOrderId, step.operationId()).ifPresent(hold -> {
            throw new Rejected("execution.unitHeld", code, hold);
        });
    }

    private void requireOpen(long batchId, String code) {
        BatchState state = snapshot.batchState(batchId).orElse(null);
        if (state != BatchState.RELEASED && state != BatchState.IN_PROGRESS) {
            throw new Rejected("execution.batchNotOpen", code, state == null ? "-" : state.name());
        }
    }

    private static String requireCode(UnitCommand cmd) {
        if (cmd == null || !StringUtils.hasText(cmd.code())) {
            throw new Rejected("execution.codeRequired");
        }
        String code = cmd.code().strip();
        if (code.length() > 128) {
            throw new Rejected("execution.codeTooLong", code.substring(0, 32));
        }
        return code;
    }
}
