package com.wisdytech.mes.equipment.downtime;

import com.wisdytech.mes.equipment.downtime.DowntimeDtos.Category;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ClassifyRequest;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.DowntimeSearch;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.DowntimeView;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.EquipmentOption;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ManualRequest;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonStatus;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.RunState;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.Source;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateOutcome;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateReport;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateSegment;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateView;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StatsRow;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StatsSearch;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ToRepairRequest;
import com.wisdytech.mes.equipment.downtime.DowntimeReasonService.Reason;
import com.wisdytech.mes.equipment.history.EquipmentDeclarations;
import com.wisdytech.mes.equipment.repair.RepairService;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentAsset;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.EquipmentDirectory.Placement;
import com.wisdytech.mes.masterdata.ProductionCalendar;
import com.wisdytech.mes.masterdata.ShiftCatalog;
import com.wisdytech.mes.masterdata.ShiftCatalog.ShiftAt;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.SiteProfile;
import com.wisdytech.mes.platform.SystemConfig;
import com.wisdytech.mes.platform.data.DataStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 设备运行状态与停机的业务规则（2026-11-26 决策，2026-11-29 实现）：
 * <ul>
 *   <li>设备只报物理状态 RUN / IDLE / DOWN，同样的状态定时重复发就是心跳；心跳超时由 MES 改为 OFFLINE；</li>
 *   <li>不是 RUN 的连续一段就是一次停机（待机 → 停机 → 待机还是同一次），记录设备报过的最严重状态；</li>
 *   <li>恢复 RUN 时结束停机：短于短停阈值的自动归为"短停"；开始时刻不在计划生产时间的自动归为"计划停机"；
 *       其他的等班组长 / 维修工选原因；自动归的也可以改；</li>
 *   <li>时间比当前状态还早的上报（离线补传、乱序）只当心跳，不改状态和停机记录（第一版的限制）；</li>
 *   <li>没接采集的设备没有状态，停机人工补录（必须有结束时间和原因，同一台设备时间不能重叠）；</li>
 *   <li>停机可以转维修工单（一条停机最多转一张）；故障停机的次数和时长用来算 MTBF、MTTR。</li>
 * </ul>
 */
@Service
public class DowntimeService {

    private static final Logger log = LoggerFactory.getLogger(DowntimeService.class);
    static final String ENTITY = "equipment.downtime";
    /** 自动生成和自动归类时记的操作人 */
    private static final String SYSTEM = "system";
    private static final int MAX_STATS_DAYS = 62;
    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };
    private static final String COLUMNS = """
            d.id, d.equipment_id, d.equipment_code, d.equipment_name, d.line_id, d.start_at, d.end_at,
            d.production_date, d.shift_id, d.source, d.device_state, d.alarm_code, d.reason_id, r.names::text,
            d.category, d.auto_classified, d.classified_by, d.classified_at, d.remark, d.repair_order_id, o.code,
            d.version""";
    private static final String FROM = " " + """
            from equipment.downtime d
             left join equipment.downtime_reason r on r.id = d.reason_id
            left join equipment.repair_order o on o.id = d.repair_order_id""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final EquipmentDirectory equipment;
    private final ShiftCatalog shifts;
    private final ProductionCalendar calendar;
    private final SiteProfile site;
    private final SystemConfig config;
    private final DowntimeReasonService reasons;
    private final RepairService repairs;
    private final AuditLog audit;

    DowntimeService(JdbcClient jdbc, JsonMapper json, EquipmentDirectory equipment, ShiftCatalog shifts,
                    ProductionCalendar calendar, SiteProfile site, SystemConfig config, DowntimeReasonService reasons,
                    RepairService repairs, AuditLog audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.equipment = equipment;
        this.shifts = shifts;
        this.calendar = calendar;
        this.site = site;
        this.config = config;
        this.reasons = reasons;
        this.repairs = repairs;
        this.audit = audit;
    }

    // =====================================================================
    // 设备上报
    // =====================================================================

    private record Current(RunState state, OffsetDateTime since, String alarmCode, OffsetDateTime lastSeenAt,
                           Long openDowntimeId) {
    }

    /**
     * 处理设备上报的一条状态（也是心跳）。同一台设备的上报按行锁排队。
     */
    @Transactional
    public StateOutcome ingest(StateReport r) {
        if (r == null || !StringUtils.hasText(r.equipmentCode()) || r.state() == null
                || r.state() == RunState.OFFLINE) {
            return new StateOutcome(false, false, "equipment.eip.invalid");
        }
        String code = r.equipmentCode().strip();
        Optional<EquipmentPlacement> found = equipment.searchActive(null, null, code).stream()
                .filter(e -> e.code().equalsIgnoreCase(code)).findFirst();
        if (found.isEmpty()) {
            return new StateOutcome(false, false, "equipment.eip.unknownEquipment");
        }
        EquipmentPlacement e = found.get();
        OffsetDateTime now = OffsetDateTime.now();
        // 设备时间比服务器快太多时按服务器时间（不能在未来开始停机）
        OffsetDateTime t = r.time() == null || r.time().isAfter(now.plusMinutes(1)) ? now : r.time();
        String alarm = StringUtils.hasText(r.alarmCode()) ? cut(r.alarmCode().strip(), 64) : null;

        Current cur = lockState(e.id());
        if (cur == null) {
            jdbc.sql("""
                            insert into equipment.equipment_state (equipment_id, equipment_code, state, since, alarm_code,
                                last_seen_at)
                            values (:id, :c, :s, :t, :a, :now) on conflict (equipment_id) do nothing""")
                    .param("id", e.id()).param("c", e.code()).param("s", r.state().name()).param("t", t)
                    .param("a", alarm).param("now", now).update();
            cur = lockState(e.id());
            if (cur.since().isEqual(t) && cur.state() == r.state()) {
                insertLog(e.id(), r.state(), t, alarm);
                if (r.state() != RunState.RUN) {
                    long dt = openDowntime(e, t, r.state(), alarm);
                    jdbc.sql("update equipment.equipment_state set open_downtime_id = :d where equipment_id = :id")
                            .param("d", dt).param("id", e.id()).update();
                }
                return new StateOutcome(true, false, null);
            }
        }
        if (t.isBefore(cur.since())) {
            touch(e.id(), now);
            return new StateOutcome(true, true, null);
        }
        if (r.state() == cur.state()) {
            jdbc.sql("""
                            update equipment.equipment_state
                            set last_seen_at = greatest(last_seen_at, :now), alarm_code = coalesce(:a, alarm_code)
                            where equipment_id = :id""")
                    .param("now", now).param("a", alarm).param("id", e.id()).update();
            if (alarm != null && cur.openDowntimeId() != null) {
                jdbc.sql("update equipment.downtime set alarm_code = coalesce(alarm_code, :a) where id = :d")
                        .param("a", alarm).param("d", cur.openDowntimeId()).update();
            }
            return new StateOutcome(true, false, null);
        }
        transition(e, cur, r.state(), alarm, t, now);
        return new StateOutcome(true, false, null);
    }

    /**
     * 心跳超时的设备改为"通讯中断"（定时任务调用，多实例只有一个执行）。通讯中断从最后一次收到状态的时刻算起。
     * 心跳按服务器收到的时间算（设备时钟可能不准），状态变化的时刻按设备时间算。
     *
     * @return 改了几台
     */
    @Transactional
    public int markOffline() {
        int timeout = config.integer(EquipmentDeclarations.HEARTBEAT_TIMEOUT_SECONDS);
        OffsetDateTime limit = OffsetDateTime.now().minusSeconds(timeout);
        List<Long> ids = jdbc.sql("""
                        select equipment_id from equipment.equipment_state
                        where state <> 'OFFLINE' and last_seen_at < :limit
                        for update skip locked""")
                .param("limit", limit).query(Long.class).list();
        if (ids.isEmpty()) {
            return 0;
        }
        Map<Long, EquipmentPlacement> placements = new HashMap<>();
        equipment.findByIds(ids).forEach(p -> placements.put(p.id(), p));
        int n = 0;
        for (long id : ids) {
            Current cur = lockState(id);
            EquipmentPlacement e = placements.get(id);
            if (cur == null || e == null || cur.state() == RunState.OFFLINE || !cur.lastSeenAt().isBefore(limit)) {
                continue;
            }
            transition(e, cur, RunState.OFFLINE, null, cur.lastSeenAt(), null);
            n++;
        }
        return n;
    }

    private Current lockState(long equipmentId) {
        return jdbc.sql("""
                        select state, since, alarm_code, last_seen_at, open_downtime_id from equipment.equipment_state
                        where equipment_id = :id for update""")
                .param("id", equipmentId)
                .query((rs, i) -> new Current(RunState.valueOf(rs.getString(1)), rs.getObject(2, OffsetDateTime.class),
                        rs.getString(3), rs.getObject(4, OffsetDateTime.class), (Long) rs.getObject(5)))
                .optional().orElse(null);
    }

    private void touch(long equipmentId, OffsetDateTime t) {
        jdbc.sql("update equipment.equipment_state set last_seen_at = greatest(last_seen_at, :t) where equipment_id = :id")
                .param("t", t).param("id", equipmentId).update();
    }

    /**
     * 状态变化：结束上一段、开始新的一段；进入非运行开始停机（已经在停机就把设备状态升级），回到运行结束停机。
     *
     * @param seen 收到上报的时间（更新心跳）；通讯中断时为空，不更新心跳
     */
    private void transition(EquipmentPlacement e, Current cur, RunState to, String alarm, OffsetDateTime t,
                            OffsetDateTime seen) {
        jdbc.sql("update equipment.equipment_state_log set end_at = :t where equipment_id = :id and end_at is null")
                .param("t", t).param("id", e.id()).update();
        insertLog(e.id(), to, t, alarm);
        Long open = cur.openDowntimeId();
        if (to != RunState.RUN) {
            if (open == null) {
                open = openDowntime(e, t, to, alarm);
            } else {
                jdbc.sql("""
                                update equipment.downtime
                                set device_state = case when :rank > (case device_state when 'DOWN' then 3
                                        when 'OFFLINE' then 2 else 1 end) then :s else device_state end,
                                    alarm_code = coalesce(alarm_code, :a)
                                where id = :d""")
                        .param("rank", rank(to)).param("s", to.name()).param("a", alarm).param("d", open).update();
            }
        } else if (open != null) {
            closeDowntime(open, t);
            open = null;
        }
        jdbc.sql("""
                        update equipment.equipment_state
                        set state = :s, since = :t, alarm_code = :a, open_downtime_id = :d,
                            last_seen_at = case when cast(:seen as timestamptz) is null then last_seen_at
                                else greatest(last_seen_at, :seen) end
                        where equipment_id = :id""")
                .param("s", to.name()).param("t", t).param("a", alarm).param("d", open).param("seen", seen)
                .param("id", e.id()).update();
    }

    private static int rank(RunState s) {
        return switch (s) {
            case DOWN -> 3;
            case OFFLINE -> 2;
            default -> 1;
        };
    }

    private void insertLog(long equipmentId, RunState state, OffsetDateTime t, String alarm) {
        jdbc.sql("""
                        insert into equipment.equipment_state_log (equipment_id, state, start_at, alarm_code)
                        values (:id, :s, :t, :a)""")
                .param("id", equipmentId).param("s", state.name()).param("t", t).param("a", alarm).update();
    }

    private long openDowntime(EquipmentPlacement e, OffsetDateTime t, RunState state, String alarm) {
        ShiftAt at = ShiftCatalog.locate(shifts.enabled(), t.atZoneSameInstant(zone()).toLocalDateTime());
        return jdbc.sql("""
                        insert into equipment.downtime (equipment_id, equipment_code, equipment_name, line_id, start_at,
                            production_date, shift_id, source, device_state, alarm_code, created_by, created_at,
                            updated_by, updated_at)
                        values (:e, :c, :n, :l, :t, :pd, :sh, 'AUTO', :s, :a, :u, now(), :u, now()) returning id""")
                .param("e", e.id()).param("c", e.code()).param("n", e.name()).param("l", lineOf(e))
                .param("t", t).param("pd", at.productionDate()).param("sh", at.shift() == null ? null : at.shift().id())
                .param("s", state.name()).param("a", alarm).param("u", SYSTEM)
                .query(Long.class).single();
    }

    /** 结束停机，没有原因的按短停阈值和生产日历自动归类 */
    private void closeDowntime(long id, OffsetDateTime end) {
        record Open(OffsetDateTime start, Long lineId, Long reasonId) {
        }
        Open o = jdbc.sql("select start_at, line_id, reason_id from equipment.downtime where id = :id")
                .param("id", id)
                .query((rs, i) -> new Open(rs.getObject(1, OffsetDateTime.class), (Long) rs.getObject(2),
                        (Long) rs.getObject(3)))
                .single();
        jdbc.sql("update equipment.downtime set end_at = :t, version = version + 1, updated_by = :u, updated_at = now() "
                        + "where id = :id")
                .param("t", end).param("u", SYSTEM).param("id", id).update();
        if (o.reasonId() != null) {
            return;
        }
        String auto = null;
        int shortStop = config.integer(EquipmentDeclarations.SHORT_STOP_SECONDS);
        if (shortStop > 0 && Duration.between(o.start(), end).getSeconds() < shortStop) {
            auto = DowntimeReasonService.MINOR_STOP;
        } else if (!plannedProduction(o.lineId(), o.start())) {
            auto = DowntimeReasonService.PLANNED;
        }
        if (auto != null) {
            Reason r = reasons.byCode(auto);
            jdbc.sql("""
                            update equipment.downtime set reason_id = :r, category = :c, auto_classified = true,
                                classified_by = :u, classified_at = now()
                            where id = :id""")
                    .param("r", r.id()).param("c", r.category().name()).param("u", SYSTEM).param("id", id).update();
        }
    }

    private boolean plannedProduction(Long lineId, OffsetDateTime t) {
        try {
            return calendar.isPlannedProduction(lineId, t.atZoneSameInstant(zone()).toLocalDateTime());
        } catch (BusinessException ex) {
            // 产线已经删除等：当作生产时间，交给人判断
            log.warn("停机自动归类查生产日历失败：{}", ex.getMessage());
            return true;
        }
    }

    // =====================================================================
    // 停机记录
    // =====================================================================

    private DowntimeView row(ResultSet rs, int i) throws SQLException {
        OffsetDateTime start = rs.getObject(6, OffsetDateTime.class);
        OffsetDateTime end = rs.getObject(7, OffsetDateTime.class);
        long seconds = Duration.between(start, end == null ? OffsetDateTime.now() : end).getSeconds();
        String names = rs.getString(14);
        String state = rs.getString(11);
        String category = rs.getString(15);
        return new DowntimeView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), (Long) rs.getObject(5),
                start, end, Math.max(0, seconds), rs.getObject(8, LocalDate.class), (Long) rs.getObject(9),
                Source.valueOf(rs.getString(10)), state == null ? null : RunState.valueOf(state), rs.getString(12),
                (Long) rs.getObject(13),
                names == null ? null : DowntimeReasonService.localName(json.readValue(names, NAMES)),
                category == null ? null : Category.valueOf(category), rs.getBoolean(16), rs.getString(17),
                rs.getObject(18, OffsetDateTime.class), rs.getString(19), (Long) rs.getObject(20), rs.getString(21),
                rs.getInt(22));
    }

    @Transactional(readOnly = true)
    PageResult<DowntimeView> search(DowntimeSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        Map<String, Object> p = new HashMap<>();
        p.put("e", s.equipmentId());
        p.put("l", s.lineId());
        p.put("c", s.category() == null ? null : s.category().name());
        p.put("r", s.reasonId());
        p.put("pending", Boolean.TRUE.equals(s.pending()));
        p.put("open", Boolean.TRUE.equals(s.open()));
        p.put("src", s.source() == null ? null : s.source().name());
        p.put("from", s.from());
        p.put("to", s.to());
        p.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        String where = " " + """
                where not d.deleted
                   and (cast(:e as bigint) is null or d.equipment_id = :e)
                   and (cast(:l as bigint) is null or d.line_id = :l)
                   and (cast(:c as text) is null or d.category = :c)
                   and (cast(:r as bigint) is null or d.reason_id = :r)
                   and (not :pending or (d.reason_id is null and d.end_at is not null))
                   and (not :open or d.end_at is null)
                   and (cast(:src as text) is null or d.source = :src)
                   and (cast(:from as date) is null or d.production_date >= :from)
                   and (cast(:to as date) is null or d.production_date <= :to)
                   and (cast(:k as text) is null or upper(d.equipment_code) like :k
                        or upper(coalesce(d.equipment_name, '')) like :k or upper(coalesce(d.alarm_code, '')) like :k)""";
        long total = jdbc.sql("select count(*) from equipment.downtime d" + where).params(p).query(Long.class).single();
        List<DowntimeView> items = jdbc.sql("select " + COLUMNS + FROM + where
                        + " order by d.start_at desc, d.id desc limit :size offset :offset")
                .params(p).param("size", size).param("offset", (long) (page - 1) * size)
                .query(this::row).list();
        return new PageResult<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    DowntimeView get(long id) {
        return jdbc.sql("select " + COLUMNS + FROM + " where d.id = :id and not d.deleted").param("id", id)
                .query(this::row).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.downtime.notFound"));
    }

    /** 批量选原因：只能给已经结束的停机选；自动归的也可以改 */
    @Transactional
    List<DowntimeView> classify(ClassifyRequest in) {
        Reason r = activeReason(in.reasonId());
        String user = CurrentUser.username();
        String remark = StringUtils.hasText(in.remark()) ? in.remark().strip() : null;
        List<DowntimeView> result = new ArrayList<>();
        for (long id : new HashSet<>(in.ids())) {
            DowntimeView d = get(id);
            if (d.endAt() == null) {
                throw BusinessException.conflict("equipment.downtime.stillOpen");
            }
            jdbc.sql("""
                            update equipment.downtime set reason_id = :r, category = :c, auto_classified = false,
                                classified_by = :u, classified_at = now(), remark = coalesce(:rm, remark),
                                version = version + 1, updated_by = :u, updated_at = now()
                            where id = :id""")
                    .param("r", r.id()).param("c", r.category().name()).param("u", user).param("rm", remark)
                    .param("id", id).update();
            audit.record(ENTITY, id, AuditLog.UPDATE, d.equipmentCode(),
                    Map.of("reason", r.code(), "before", d.reasonId() == null ? "" : String.valueOf(d.reasonId())));
            result.add(get(id));
        }
        return result;
    }

    /** 人工补录（没接采集的设备） */
    @Transactional
    DowntimeView createManual(ManualRequest in) {
        EquipmentAsset a = equipment.findAsset(in.equipmentId())
                .filter(x -> x.status() == DataStatus.ACTIVE)
                .orElseThrow(() -> BusinessException.notFound("equipment.downtime.equipmentNotFound",
                        String.valueOf(in.equipmentId())));
        checkTime(in.startAt(), in.endAt());
        checkOverlap(a.id(), in.startAt(), in.endAt(), null);
        Reason r = activeReason(in.reasonId());
        EquipmentPlacement e = equipment.findByIds(List.of(a.id())).getFirst();
        ShiftAt at = ShiftCatalog.locate(shifts.enabled(), in.startAt().atZoneSameInstant(zone()).toLocalDateTime());
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into equipment.downtime (equipment_id, equipment_code, equipment_name, line_id, start_at,
                            end_at, production_date, shift_id, source, reason_id, category, classified_by,
                            classified_at, remark, created_by, created_at, updated_by, updated_at)
                        values (:e, :c, :n, :l, :s, :t, :pd, :sh, 'MANUAL', :r, :cat, :u, now(), :rm, :u, now(), :u,
                            now())
                        returning id""")
                .param("e", a.id()).param("c", a.code()).param("n", a.name()).param("l", lineOf(e))
                .param("s", in.startAt()).param("t", in.endAt()).param("pd", at.productionDate())
                .param("sh", at.shift() == null ? null : at.shift().id()).param("r", r.id())
                .param("cat", r.category().name()).param("u", user).param("rm", blank(in.remark()))
                .query(Long.class).single();
        audit.record(ENTITY, id, AuditLog.CREATE, a.code(),
                Map.of("start", in.startAt().toString(), "end", in.endAt().toString(), "reason", r.code()));
        return get(id);
    }

    /** 修改人工补录的记录（设备不能换） */
    @Transactional
    DowntimeView updateManual(long id, ManualRequest in) {
        DowntimeView d = get(id);
        if (d.source() != Source.MANUAL) {
            throw BusinessException.conflict("equipment.downtime.notManual");
        }
        checkTime(in.startAt(), in.endAt());
        checkOverlap(d.equipmentId(), in.startAt(), in.endAt(), id);
        Reason r = activeOrSameReason(in.reasonId(), d.reasonId());
        ShiftAt at = ShiftCatalog.locate(shifts.enabled(), in.startAt().atZoneSameInstant(zone()).toLocalDateTime());
        String user = CurrentUser.username();
        int n = jdbc.sql("""
                        update equipment.downtime set start_at = :s, end_at = :t, production_date = :pd, shift_id = :sh,
                            reason_id = :r, category = :cat, classified_by = :u, classified_at = now(), remark = :rm,
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("s", in.startAt()).param("t", in.endAt()).param("pd", at.productionDate())
                .param("sh", at.shift() == null ? null : at.shift().id()).param("r", r.id())
                .param("cat", r.category().name()).param("u", user).param("rm", blank(in.remark()))
                .param("id", id).param("v", in.version() == null ? d.version() : in.version()).update();
        if (n == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, id, AuditLog.UPDATE, d.equipmentCode(),
                Map.of("start", in.startAt().toString(), "end", in.endAt().toString(), "reason", r.code()));
        return get(id);
    }

    @Transactional
    void deleteManual(long id) {
        DowntimeView d = get(id);
        if (d.source() != Source.MANUAL) {
            throw BusinessException.conflict("equipment.downtime.notManual");
        }
        jdbc.sql("update equipment.downtime set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, d.equipmentCode(), Map.of("start", d.startAt().toString()));
    }

    /** 转维修工单：停机还没结束也可以转（设备停着等人修） */
    @Transactional
    DowntimeView toRepair(long id, ToRepairRequest in) {
        DowntimeView d = get(id);
        if (d.repairOrderId() != null) {
            throw BusinessException.conflict("equipment.downtime.alreadyRepaired", d.repairOrderCode());
        }
        StringBuilder desc = new StringBuilder();
        if (StringUtils.hasText(in.description())) {
            desc.append(in.description().strip());
        }
        if (d.alarmCode() != null) {
            desc.append(desc.isEmpty() ? "" : "\n").append("Alarm: ").append(d.alarmCode());
        }
        long order = repairs.reportForDowntime(d.equipmentId(), id, in.title().strip(),
                desc.isEmpty() ? null : desc.toString());
        jdbc.sql("""
                        update equipment.downtime set repair_order_id = :o, version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id""")
                .param("o", order).param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.UPDATE, d.equipmentCode(), Map.of("repairOrder", order));
        return get(id);
    }

    /** 人工补录时选设备：启用、没报废的 */
    @Transactional(readOnly = true)
    List<EquipmentOption> equipmentOptions(String keyword) {
        return equipment.serviceableAssets(null, keyword, 50).stream()
                .map(a -> new EquipmentOption(a.id(), a.code(), a.name())).toList();
    }

    private Reason activeReason(long id) {
        Reason r = reasons.find(id).orElseThrow(() -> BusinessException.notFound("equipment.downtime.reasonNotFound"));
        if (r.status() != ReasonStatus.ACTIVE) {
            throw BusinessException.conflict("equipment.downtime.reasonInactive", r.code());
        }
        return r;
    }

    /** 修改时原来的原因停用了也可以不换 */
    private Reason activeOrSameReason(long id, Long before) {
        if (before != null && before == id) {
            return reasons.find(id).orElseThrow(() -> BusinessException.notFound("equipment.downtime.reasonNotFound"));
        }
        return activeReason(id);
    }

    private static void checkTime(OffsetDateTime start, OffsetDateTime end) {
        if (!end.isAfter(start) || end.isAfter(OffsetDateTime.now().plusMinutes(1))) {
            throw new BusinessException("equipment.downtime.timeInvalid");
        }
    }

    private void checkOverlap(long equipmentId, OffsetDateTime start, OffsetDateTime end, Long exceptId) {
        jdbc.sql("""
                        select start_at from equipment.downtime
                        where equipment_id = :e and not deleted and (cast(:x as bigint) is null or id <> :x)
                          and start_at < :end and coalesce(end_at, 'infinity'::timestamptz) > :start
                        order by start_at limit 1""")
                .param("e", equipmentId).param("x", exceptId).param("start", start).param("end", end)
                .query((rs, i) -> rs.getObject(1, OffsetDateTime.class)).optional()
                .ifPresent(t -> {
                    throw BusinessException.conflict("equipment.downtime.overlap",
                            t.atZoneSameInstant(zone()).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES).toString()
                                    .replace('T', ' '));
                });
    }

    // =====================================================================
    // 状态看板
    // =====================================================================

    @Transactional(readOnly = true)
    List<StateView> states(Long lineId, String keyword) {
        record S(long id, RunState state, OffsetDateTime since, String alarm, OffsetDateTime lastSeen, Long open) {
        }
        List<S> rows = jdbc.sql("""
                        select equipment_id, state, since, alarm_code, last_seen_at, open_downtime_id
                        from equipment.equipment_state order by equipment_code""")
                .query((rs, i) -> new S(rs.getLong(1), RunState.valueOf(rs.getString(2)),
                        rs.getObject(3, OffsetDateTime.class), rs.getString(4), rs.getObject(5, OffsetDateTime.class),
                        (Long) rs.getObject(6)))
                .list();
        Map<Long, EquipmentPlacement> placements = new HashMap<>();
        equipment.findByIds(rows.stream().map(S::id).toList()).forEach(p -> placements.put(p.id(), p));
        String k = StringUtils.hasText(keyword) ? keyword.strip().toLowerCase() : null;
        List<StateView> result = new ArrayList<>();
        for (S s : rows) {
            EquipmentPlacement e = placements.get(s.id());
            if (e == null || e.status() != DataStatus.ACTIVE) {
                continue;
            }
            Placement first = e.placements().isEmpty() ? null : e.placements().getFirst();
            if (lineId != null && e.placements().stream().noneMatch(p -> p.lineId() == lineId)) {
                continue;
            }
            if (k != null && !e.code().toLowerCase().contains(k)
                    && (e.name() == null || !e.name().toLowerCase().contains(k))) {
                continue;
            }
            result.add(new StateView(e.id(), e.code(), e.name(), first == null ? null : first.lineCode(),
                    first == null ? null : first.lineName(), s.state(), s.since(), s.alarm(), s.lastSeen(), s.open()));
        }
        return result;
    }

    /** 某台设备某天（工厂时区的自然日）的状态时间线 */
    @Transactional(readOnly = true)
    List<StateSegment> timeline(long equipmentId, LocalDate day) {
        ZoneId zone = zone();
        OffsetDateTime from = day.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime to = day.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        return jdbc.sql("""
                        select state, start_at, end_at, alarm_code from equipment.equipment_state_log
                        where equipment_id = :e and start_at < :to and coalesce(end_at, now()) > :from
                        order by start_at""")
                .param("e", equipmentId).param("from", from).param("to", to)
                .query((rs, i) -> new StateSegment(RunState.valueOf(rs.getString(1)),
                        rs.getObject(2, OffsetDateTime.class), rs.getObject(3, OffsetDateTime.class), rs.getString(4)))
                .list();
    }

    // =====================================================================
    // 统计：可用率、MTBF、MTTR
    // =====================================================================

    @Transactional(readOnly = true)
    List<StatsRow> stats(StatsSearch s) {
        if (s.to().isBefore(s.from()) || ChronoUnit.DAYS.between(s.from(), s.to()) >= MAX_STATS_DAYS) {
            throw new BusinessException("equipment.downtime.rangeInvalid", MAX_STATS_DAYS);
        }
        ZoneId zone = zone();
        OffsetDateTime from = s.from().atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime to = s.to().plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime until = to.isAfter(now) ? now : to;

        record D(long equipmentId, String code, String name, Long lineId, OffsetDateTime start, OffsetDateTime end,
                 String category) {
        }
        List<D> downs = jdbc.sql("""
                        select equipment_id, equipment_code, equipment_name, line_id, start_at, end_at, category
                        from equipment.downtime
                        where not deleted and start_at < :to and coalesce(end_at, now()) > :from
                          and (cast(:l as bigint) is null or line_id = :l)""")
                .param("from", from).param("to", until).param("l", s.lineId())
                .query((rs, i) -> new D(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4),
                        rs.getObject(5, OffsetDateTime.class), rs.getObject(6, OffsetDateTime.class), rs.getString(7)))
                .list();

        // 统计哪些设备：这段时间有停机的 + 接了采集的（没停机的也要显示 100%）
        Set<Long> ids = new java.util.LinkedHashSet<>();
        downs.forEach(d -> ids.add(d.equipmentId()));
        ids.addAll(jdbc.sql("select equipment_id from equipment.equipment_state").query(Long.class).list());
        Map<Long, EquipmentPlacement> placements = new HashMap<>();
        equipment.findByIds(ids).forEach(p -> placements.put(p.id(), p));

        Map<Long, List<D>> byEquipment = new LinkedHashMap<>();
        for (long id : ids) {
            byEquipment.put(id, new ArrayList<>());
        }
        downs.forEach(d -> byEquipment.get(d.equipmentId()).add(d));

        Map<String, Integer> plannedByLine = new HashMap<>();
        List<StatsRow> rows = new ArrayList<>();
        for (Map.Entry<Long, List<D>> entry : byEquipment.entrySet()) {
            EquipmentPlacement e = placements.get(entry.getKey());
            List<D> list = entry.getValue();
            Long lineId;
            String code;
            String name;
            if (e != null) {
                lineId = e.placements().isEmpty() ? null : e.placements().getFirst().lineId();
                code = e.code();
                name = e.name();
            } else if (!list.isEmpty()) {
                lineId = list.getFirst().lineId();
                code = list.getFirst().code();
                name = list.getFirst().name();
            } else {
                continue;
            }
            if (s.lineId() != null && (e == null ? !s.lineId().equals(lineId)
                    : e.placements().stream().noneMatch(p -> p.lineId() == s.lineId()))) {
                continue;
            }
            Long line = lineId;
            int planned = plannedByLine.computeIfAbsent(String.valueOf(line), k -> plannedMinutes(line, s));
            Map<String, Long> seconds = new LinkedHashMap<>();
            long total = 0;
            long loss = 0;
            long faultSeconds = 0;
            long faultCount = 0;
            for (D d : list) {
                OffsetDateTime a = d.start().isBefore(from) ? from : d.start();
                OffsetDateTime end = d.end() == null ? now : d.end();
                OffsetDateTime b = end.isAfter(until) ? until : end;
                long sec = Math.max(0, Duration.between(a, b).getSeconds());
                String key = d.category() == null ? "PENDING" : d.category();
                seconds.merge(key, sec, Long::sum);
                total += sec;
                if (d.category() == null || Category.valueOf(d.category()).availabilityLoss()) {
                    loss += sec;
                }
                if (Category.FAULT.name().equals(d.category())) {
                    faultSeconds += sec;
                    faultCount++;
                }
            }
            long lossMinutes = Math.round(loss / 60.0);
            Map<String, Long> minutes = new LinkedHashMap<>();
            seconds.forEach((k, v) -> minutes.put(k, Math.round(v / 60.0)));
            Double availability = planned > 0 ? Math.max(0, planned - lossMinutes) / (double) planned : null;
            Double mtbf = faultCount > 0 ? Math.max(0, planned - lossMinutes) / (double) faultCount : null;
            Double mttr = faultCount > 0 ? faultSeconds / 60.0 / faultCount : null;
            rows.add(new StatsRow(entry.getKey(), code, name, planned, list.size(), faultCount,
                    Math.round(total / 60.0), lossMinutes, minutes, availability, mtbf, mttr));
        }
        rows.sort(java.util.Comparator.comparing(StatsRow::equipmentCode));
        return rows;
    }

    private int plannedMinutes(Long lineId, StatsSearch s) {
        try {
            return calendar.plannedMinutes(lineId, s.from(), s.to());
        } catch (BusinessException ex) {
            log.warn("停机统计查生产日历失败：{}", ex.getMessage());
            return 0;
        }
    }

    // =====================================================================

    private ZoneId zone() {
        return site.current().timeZone();
    }

    private static Long lineOf(EquipmentPlacement e) {
        return e.placements().isEmpty() ? null : e.placements().getFirst().lineId();
    }

    private static String blank(String s) {
        return StringUtils.hasText(s) ? cut(s.strip(), 500) : null;
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
