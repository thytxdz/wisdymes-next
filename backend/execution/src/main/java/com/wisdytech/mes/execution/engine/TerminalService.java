package com.wisdytech.mes.execution.engine;

import com.wisdytech.mes.execution.engine.EventModels.DeviceEvent;
import com.wisdytech.mes.execution.engine.EventModels.EventOutcome;
import com.wisdytech.mes.execution.engine.EventModels.EventType;
import com.wisdytech.mes.execution.engine.EventModels.UnitCommand;
import com.wisdytech.mes.execution.engine.StationSessions.OpenSession;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalBatch;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalContext;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalCounters;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalEquipment;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalEventRequest;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalNgCode;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalOperation;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalOperator;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalParam;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalPass;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalStationOption;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalUnit;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalWip;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.EquipmentDirectory.Placement;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.OperationCatalog.OperationRule;
import com.wisdytech.mes.masterdata.OperationCatalog.OperationSheet;
import com.wisdytech.mes.masterdata.ShiftCatalog;
import com.wisdytech.mes.masterdata.WorkforceDirectory;
import com.wisdytech.mes.masterdata.WorkforceDirectory.EmployeeRef;
import com.wisdytech.mes.masterdata.WorkforceDirectory.Qualification;
import com.wisdytech.mes.masterdata.WorkforceDirectory.TeamRef;
import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.BatchDirectory.BatchSummary;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.production.EquipmentActivations;
import com.wisdytech.mes.production.EquipmentActivations.ActiveBatch;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 工位终端（2026-11-25，架构文档决策记录"工位终端"）：工位终端是一个"手动的上位机"。
 * <ul>
 *   <li>进站、出站、一步过站都包装成来源为 TERMINAL 的设备事件，交给 {@link EventService}——规则和设备完全一样；</li>
 *   <li>人员登录：刷工牌或输入工号，在职，工序设了资质要求时资质要合格；一个工位同一时间只有一个人，后登录的顶替；
 *       登录只在登录时的班次和生产日内有效，换班要重新登录；当班班组按班组配置算出；</li>
 *   <li>工位终端发的事件必须有人登录；设备发的事件不要求，但工位上有人时过站记录带上这个人和班组。</li>
 * </ul>
 */
@Service
public class TerminalService {

    private static final int MAX_STATION_OPTIONS = 50;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    private final ShopFloorSnapshot snapshot;
    private final StationSessions sessions;
    private final EventService events;
    private final OperationCatalog operations;
    private final WorkforceDirectory workforce;
    private final EquipmentActivations activations;
    private final BatchDirectory batches;

    TerminalService(JdbcClient jdbc, JsonMapper json, TransactionTemplate tx, ShopFloorSnapshot snapshot,
                    StationSessions sessions, EventService events, OperationCatalog operations,
                    WorkforceDirectory workforce, EquipmentActivations activations, BatchDirectory batches) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = tx;
        this.snapshot = snapshot;
        this.sessions = sessions;
        this.events = events;
        this.operations = operations;
        this.workforce = workforce;
        this.activations = activations;
        this.batches = batches;
    }

    /** 一个工位：挂在上面的启用设备和工位本身（产线、工序） */
    private record StationAt(Placement placement, List<EquipmentPlacement> equipment) {
    }

    private StationAt station(String stationCode) {
        String code = stationCode == null ? "" : stationCode.strip();
        List<EquipmentPlacement> equipment = snapshot.equipmentAtStation(code);
        if (equipment.isEmpty()) {
            // 新挂上去的设备：强制重新加载一次再找
            snapshot.invalidateAll();
            equipment = snapshot.equipmentAtStation(code);
        }
        if (equipment.isEmpty()) {
            throw BusinessException.notFound("execution.terminal.stationUnknown", code);
        }
        Placement p = equipment.getFirst().placements().stream().filter(x -> x.stationCode().equals(code))
                .findFirst().orElseThrow();
        if (p.operationId() == null) {
            throw BusinessException.conflict("execution.stationWithoutOperation", code);
        }
        return new StationAt(p, equipment);
    }

    /** 现在的班次和生产日（工厂时区） */
    private ShiftCatalog.ShiftAt now() {
        return ShiftCatalog.locate(snapshot.shifts(), OffsetDateTime.now().atZoneSameInstant(snapshot.zone())
                .toLocalDateTime());
    }

    private static Long shiftId(ShiftCatalog.ShiftAt at) {
        return at.shift() == null ? null : at.shift().id();
    }

    // ---------- 选工位 ----------

    public List<TerminalStationOption> stations(String keyword) {
        String kw = StringUtils.hasText(keyword) ? keyword.strip().toLowerCase(Locale.ROOT) : null;
        Map<String, TerminalStationOption> byCode = new LinkedHashMap<>();
        snapshot.allEquipment().stream()
                .flatMap(e -> e.placements().stream())
                .filter(p -> p.operationId() != null)
                .filter(p -> kw == null || p.stationCode().toLowerCase(Locale.ROOT).contains(kw)
                        || p.lineCode().toLowerCase(Locale.ROOT).contains(kw)
                        || (p.operationCode() != null && p.operationCode().toLowerCase(Locale.ROOT).contains(kw)))
                .sorted((a, b) -> a.stationCode().compareTo(b.stationCode()))
                .forEach(p -> byCode.putIfAbsent(p.stationCode(), new TerminalStationOption(p.stationCode(),
                        p.lineCode(), p.lineName(), p.operationCode(), p.operationNames())));
        return byCode.values().stream().limit(MAX_STATION_OPTIONS).toList();
    }

    // ---------- 工位的现场情况 ----------

    public TerminalContext context(String stationCode) {
        StationAt st = station(stationCode);
        Placement p = st.placement();
        ShiftCatalog.ShiftAt at = now();
        OperationSheet sheet = operations.sheet(p.operationId())
                .orElseThrow(() -> BusinessException.conflict("execution.stationWithoutOperation", p.stationCode()));
        OperationRule rule = snapshot.operation(p.operationId());
        TerminalOperation operation = new TerminalOperation(String.valueOf(sheet.id()), sheet.code(), sheet.names(),
                rule != null && rule.codingPoint(),
                sheet.ngCodes().stream().map(n -> new TerminalNgCode(n.code(), n.names())).toList(),
                sheet.resultParams().stream().map(r -> new TerminalParam(r.code(), r.names(), r.dataType(), r.unit(),
                        r.decimals(), r.required())).toList());

        Map<Long, ActiveBatch> active = new HashMap<>();
        for (EquipmentPlacement e : st.equipment()) {
            activations.current(e.id()).ifPresent(a -> active.put(e.id(), a));
        }
        Map<Long, BatchSummary> batchInfo = batches.findAll(active.values().stream().map(ActiveBatch::batchId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(BatchSummary::id, Function.identity()));
        List<TerminalEquipment> equipment = st.equipment().stream().map(e -> {
            ActiveBatch a = active.get(e.id());
            TerminalBatch batch = null;
            if (a != null) {
                BatchSummary b = batchInfo.get(a.batchId());
                batch = new TerminalBatch(String.valueOf(a.batchId()), a.batchCode(),
                        b == null ? null : b.status().name(), b == null ? null : b.orderCode(),
                        b == null ? null : b.productCode(), b == null ? null : b.productName(), a.startedAt(),
                        a.startedBy());
            }
            return new TerminalEquipment(String.valueOf(e.id()), e.code(), e.name(), batch);
        }).toList();

        TerminalOperator operator = sessions.valid(p.stationId(), shiftId(at), at.productionDate())
                .map(this::operator).orElse(null);
        return new TerminalContext(p.stationCode(), p.lineCode(), p.lineName(), operation, equipment, operator,
                at.productionDate(), at.shift() == null ? null : at.shift().code(),
                counters(p.stationId(), at));
    }

    private TerminalOperator operator(OpenSession s) {
        EmployeeRef e = workforce.findEmployees(List.of(s.employeeId())).stream().findFirst().orElse(null);
        TeamRef t = s.teamId() == null ? null
                : workforce.findTeams(List.of(s.teamId())).stream().findFirst().orElse(null);
        return new TerminalOperator(String.valueOf(s.employeeId()), e == null ? null : e.employeeNo(),
                e == null ? null : e.name(), t == null ? null : t.code(), t == null ? null : t.name(),
                s.signedOnAt());
    }

    private TerminalCounters counters(long stationId, ShiftCatalog.ShiftAt at) {
        // 只看最近两天的分区（生产日最多跨一天），走 (station_id, in_time) 索引
        return jdbc.sql("""
                        select count(*), count(*) filter (where result = 'OK'), count(*) filter (where result = 'NG')
                        from execution.pass_record
                        where station_id = :station and in_time >= now() - interval '2 days'
                          and production_day = :day and shift_id is not distinct from :shift""")
                .param("station", stationId).param("day", at.productionDate()).param("shift", shiftId(at))
                .query((rs, i) -> new TerminalCounters(rs.getLong(1), rs.getLong(2), rs.getLong(3)))
                .single();
    }

    // ---------- 人员登录、退出 ----------

    public TerminalContext signOn(String stationCode, String badge) {
        StationAt st = station(stationCode);
        Placement p = st.placement();
        EmployeeRef employee = workforce.findByBadgeOrNo(badge)
                .orElseThrow(() -> BusinessException.notFound("execution.terminal.employeeUnknown", badge.strip()));
        if (!employee.active()) {
            throw BusinessException.conflict("execution.terminal.employeeLeft", employee.name());
        }
        ShiftCatalog.ShiftAt at = now();
        Qualification q = workforce.qualification(employee.id(), p.operationId(), at.productionDate());
        if (!q.ok()) {
            throw BusinessException.conflict("execution.terminal.notQualified." + q.reason(), employee.name(),
                    p.operationCode(), q.level() == null ? "-" : q.level(), q.minLevel() == null ? "-" : q.minLevel(),
                    q.validTo() == null ? "-" : q.validTo());
        }
        Long shiftId = shiftId(at);
        Long teamId = shiftId == null ? null
                : workforce.teamOnDuty(p.operationId(), p.lineId(), shiftId).map(TeamRef::id).orElse(null);
        String user = CurrentUser.username();
        tx.executeWithoutResult(status -> {
            sessions.lockOpen(p.stationId()).ifPresent(old -> close(old.id(), "REPLACED", user));
            jdbc.sql("""
                            insert into execution.station_session (station_id, employee_id, team_id, shift_id,
                                production_day, signed_on_at, signed_on_by)
                            values (:station, :employee, :team, :shift, :day, now(), :user)""")
                    .param("station", p.stationId()).param("employee", employee.id()).param("team", teamId)
                    .param("shift", shiftId).param("day", at.productionDate()).param("user", user)
                    .update();
        });
        sessions.evict(p.stationId());
        return context(stationCode);
    }

    public TerminalContext signOff(String stationCode) {
        StationAt st = station(stationCode);
        String user = CurrentUser.username();
        tx.executeWithoutResult(status ->
                sessions.lockOpen(st.placement().stationId()).ifPresent(old -> close(old.id(), "SIGN_OFF", user)));
        sessions.evict(st.placement().stationId());
        return context(stationCode);
    }

    private void close(long sessionId, String reason, String user) {
        jdbc.sql("""
                        update execution.station_session set signed_off_at = now(), signed_off_by = :user,
                            end_reason = :reason
                        where id = :id and signed_off_at is null""")
                .param("user", user).param("reason", reason).param("id", sessionId).update();
    }

    // ---------- 过站 ----------

    public EventOutcome submit(String stationCode, TerminalEventRequest request) {
        StationAt st = station(stationCode);
        String equipmentCode = request.equipmentCode().strip();
        if (st.equipment().stream().noneMatch(e -> e.code().equals(equipmentCode))) {
            throw BusinessException.conflict("execution.stationNotOnEquipment", st.placement().stationCode(),
                    equipmentCode);
        }
        List<UnitCommand> units = new ArrayList<>(request.units().size());
        ObjectNode payload = json.createObjectNode();
        payload.put("user", CurrentUser.username());
        ArrayNode unitNodes = payload.putArray("units");
        for (TerminalUnit u : request.units()) {
            String params = u.params() == null || u.params().isEmpty() ? null : json.writeValueAsString(u.params());
            units.add(new UnitCommand(u.code(), u.result(), u.ngCode(), params));
            ObjectNode n = unitNodes.addObject();
            n.put("code", u.code());
            if (u.result() != null) {
                n.put("result", u.result());
            }
            if (u.ngCode() != null) {
                n.put("ng_code", u.ngCode());
            }
            if (params != null) {
                n.set("params", json.readTree(params));
            }
        }
        DeviceEvent event = new DeviceEvent(request.eventId(), EventModels.SOURCE_TERMINAL,
                st.placement().lineCode(), equipmentCode, st.placement().stationCode(),
                EventType.valueOf(request.type().name()), null, false, 1, units, json.writeValueAsString(payload));
        return events.handle(event);
    }

    // ---------- 列表 ----------

    public List<TerminalWip> wip(String stationCode) {
        StationAt st = station(stationCode);
        record Row(String code, long batchId, OffsetDateTime inTime, Long equipmentId, Long operatorId) {
        }
        List<Row> rows = jdbc.sql("""
                        select u.code, u.batch_id, u.pass_in_time, u.equipment_id, r.operator_id
                        from execution.unit u
                        left join execution.pass_record r on r.id = u.pass_id and r.in_time = u.pass_in_time
                        where u.station_id = :station and u.state = 'IN_PROCESS'
                        order by u.pass_in_time limit 300""")
                .param("station", st.placement().stationId())
                .query((rs, i) -> new Row(rs.getString(1), rs.getLong(2), rs.getObject(3, OffsetDateTime.class),
                        (Long) rs.getObject(4), (Long) rs.getObject(5)))
                .list();
        Map<Long, BatchSummary> batchInfo = batchInfo(rows.stream().map(Row::batchId).toList());
        Map<Long, String> names = employeeNames(rows.stream().map(Row::operatorId).toList());
        Map<Long, String> eqCodes = equipmentCodes(st);
        return rows.stream().map(r -> {
            BatchSummary b = batchInfo.get(r.batchId());
            return new TerminalWip(r.code(), b == null ? null : b.code(), b == null ? null : b.productCode(),
                    b == null ? null : b.productName(), r.inTime(), eqCodes.get(r.equipmentId()),
                    names.get(r.operatorId()));
        }).toList();
    }

    public List<TerminalPass> passes(String stationCode, int limit) {
        StationAt st = station(stationCode);
        int size = Math.max(1, Math.min(limit, 200));
        record Row(String code, long batchId, long equipmentId, OffsetDateTime in, OffsetDateTime out, String result,
                   String ng, Long operatorId) {
        }
        List<Row> rows = jdbc.sql("""
                        select unit_code, batch_id, equipment_id, in_time, out_time, result, ng_code, operator_id
                        from execution.pass_record
                        where station_id = :station and in_time >= now() - interval '31 days'
                        order by in_time desc limit :limit""")
                .param("station", st.placement().stationId()).param("limit", size)
                .query((rs, i) -> new Row(rs.getString(1), rs.getLong(2), rs.getLong(3),
                        rs.getObject(4, OffsetDateTime.class), rs.getObject(5, OffsetDateTime.class),
                        rs.getString(6), rs.getString(7), (Long) rs.getObject(8)))
                .list();
        Map<Long, BatchSummary> batchInfo = batchInfo(rows.stream().map(Row::batchId).toList());
        Map<Long, String> names = employeeNames(rows.stream().map(Row::operatorId).toList());
        Map<Long, String> eqCodes = equipmentCodes(st);
        return rows.stream().map(r -> {
            BatchSummary b = batchInfo.get(r.batchId());
            return new TerminalPass(r.code(), b == null ? null : b.code(), eqCodes.get(r.equipmentId()), r.in(),
                    r.out(), r.result(), r.ng(), names.get(r.operatorId()));
        }).toList();
    }

    private Map<Long, BatchSummary> batchInfo(Collection<Long> ids) {
        Set<Long> distinct = new HashSet<>(ids);
        return batches.findAll(distinct).stream().collect(Collectors.toMap(BatchSummary::id, Function.identity()));
    }

    private Map<Long, String> employeeNames(Collection<Long> ids) {
        Set<Long> distinct = ids.stream().filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        return workforce.findEmployees(distinct).stream().collect(Collectors.toMap(EmployeeRef::id, EmployeeRef::name));
    }

    private static Map<Long, String> equipmentCodes(StationAt st) {
        return st.equipment().stream().collect(Collectors.toMap(EquipmentPlacement::id, EquipmentPlacement::code));
    }
}
