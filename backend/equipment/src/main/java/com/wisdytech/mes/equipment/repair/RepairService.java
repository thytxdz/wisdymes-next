package com.wisdytech.mes.equipment.repair;

import com.wisdytech.mes.equipment.history.AssetEvents;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.equipment.history.AssetEvents.EventType;
import com.wisdytech.mes.equipment.history.EquipmentDeclarations;
import com.wisdytech.mes.equipment.repair.RepairDtos.AssetOption;
import com.wisdytech.mes.equipment.repair.RepairDtos.CancelRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.ConfirmRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.FinishRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.OutsourceRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairAction;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairDetail;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairLogView;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairSearch;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairSource;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairStatus;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairView;
import com.wisdytech.mes.equipment.repair.RepairDtos.ReportRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.ReturnRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.Urgency;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentAsset;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 维修工单的业务规则（2026-11-26 决策）：
 * <ul>
 *   <li>设备和工装共用一种工单；报修只要"资产 + 现象 + 是否停机"，原因和处理由维修人员补；</li>
 *   <li>状态：待接单 → 维修中 ⇄ 委外中 → 待确认 → 已关闭；确认不通过回到维修中；只有待接单可以取消；</li>
 *   <li>每个动作都按"当前状态 + 版本号"更新，两个人同时点只有一个成功；每次状态变化记一条时间轴；</li>
 *   <li>工装：报修时没装在设备上的闲置工装改为"维修中"；关闭或取消时，没有其他进行中工单的改回"闲置"；</li>
 *   <li>报废、已处置的设备、已报废的工装不能报修；同一资产可以有多张进行中的工单。</li>
 * </ul>
 */
@Service
public class RepairService {

    static final String ENTITY = "equipment.repair";
    private static final String COLUMNS = """
            id, code, asset_type, asset_id, asset_code, asset_name, title, description, stopped, urgency, source,
            source_task_id, status, reported_by, reported_at, accepted_by, accepted_at, repair_started_at,
            repair_finished_at, cause_code, cause, solution, vendor, outsourced_at, expected_return, returned_at,
            confirmed_by, confirmed_at, cancel_reason, version""";

    private final JdbcClient jdbc;
    private final EquipmentDirectory equipment;
    private final CodeGenerator codes;
    private final Dictionaries dictionaries;
    private final AssetEvents events;
    private final AuditLog audit;

    RepairService(JdbcClient jdbc, EquipmentDirectory equipment, CodeGenerator codes, Dictionaries dictionaries,
                  AssetEvents events, AuditLog audit) {
        this.jdbc = jdbc;
        this.equipment = equipment;
        this.codes = codes;
        this.dictionaries = dictionaries;
        this.events = events;
        this.audit = audit;
    }

    private record Row(long id, String code, AssetType assetType, long assetId, String assetCode, String assetName,
                       String title, String description, boolean stopped, Urgency urgency, RepairSource source,
                       Long sourceTaskId, RepairStatus status, String reportedBy, OffsetDateTime reportedAt,
                       String acceptedBy, OffsetDateTime acceptedAt, OffsetDateTime repairStartedAt,
                       OffsetDateTime repairFinishedAt, String causeCode, String cause, String solution, String vendor,
                       OffsetDateTime outsourcedAt, LocalDate expectedReturn, OffsetDateTime returnedAt,
                       String confirmedBy, OffsetDateTime confirmedAt, String cancelReason, int version) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getString(2), AssetType.valueOf(rs.getString(3)), rs.getLong(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getBoolean(9),
                Urgency.valueOf(rs.getString(10)), RepairSource.valueOf(rs.getString(11)), (Long) rs.getObject(12),
                RepairStatus.valueOf(rs.getString(13)), rs.getString(14), rs.getObject(15, OffsetDateTime.class),
                rs.getString(16), rs.getObject(17, OffsetDateTime.class), rs.getObject(18, OffsetDateTime.class),
                rs.getObject(19, OffsetDateTime.class), rs.getString(20), rs.getString(21), rs.getString(22),
                rs.getString(23), rs.getObject(24, OffsetDateTime.class), rs.getObject(25, LocalDate.class),
                rs.getObject(26, OffsetDateTime.class), rs.getString(27), rs.getObject(28, OffsetDateTime.class),
                rs.getString(29), rs.getInt(30));
    }

    // ---------- 选项、查询 ----------

    /** 可以报修的资产：启用且没报废的设备、没报废的工装 */
    @Transactional(readOnly = true)
    List<AssetOption> assets(AssetType type, String keyword) {
        List<AssetOption> result = new ArrayList<>();
        if (type == null || type == AssetType.EQUIPMENT) {
            equipment.serviceableAssets(null, keyword, 50)
                    .forEach(e -> result.add(new AssetOption(AssetType.EQUIPMENT, e.id(), e.code(), e.name())));
        }
        if (type == null || type == AssetType.TOOLING) {
            String k = StringUtils.hasText(keyword) ? "%" + keyword.strip().toUpperCase() + "%" : null;
            jdbc.sql("""
                            select id, code, name from equipment.tooling where not deleted and state <> 'SCRAPPED'
                              and (cast(:k as text) is null or upper(code) like :k or upper(name) like :k)
                            order by code limit 50""")
                    .param("k", k)
                    .query((rs, i) -> result.add(new AssetOption(AssetType.TOOLING, rs.getLong(1), rs.getString(2),
                            rs.getString(3))))
                    .list();
        }
        return result;
    }

    @Transactional(readOnly = true)
    PageResult<RepairView> search(RepairSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        ZoneId zone = ZoneId.systemDefault();
        Map<String, Object> params = new HashMap<>();
        params.put("st", s.status() == null ? null : s.status().name());
        params.put("t", s.assetType() == null ? null : s.assetType().name());
        params.put("a", s.assetId());
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        params.put("open", Boolean.TRUE.equals(s.open()));
        params.put("from", s.from() == null ? null : s.from().atStartOfDay(zone).toOffsetDateTime());
        params.put("to", s.to() == null ? null : s.to().plusDays(1).atStartOfDay(zone).toOffsetDateTime());
        String where = " " + " " + """
                 where (cast(:st as text) is null or status = :st)
                   and (cast(:t as text) is null or asset_type = :t)
                   and (cast(:a as bigint) is null or asset_id = :a)
                   and (cast(:k as text) is null or upper(code) like :k or upper(asset_code) like :k
                        or upper(title) like :k)
                   and (not :open or status not in ('CLOSED', 'CANCELLED'))
                   and (cast(:from as timestamptz) is null or reported_at >= :from)
                   and (cast(:to as timestamptz) is null or reported_at < :to)""";
        long total = jdbc.sql("select count(*) from equipment.repair_order" + where).params(params)
                .query(Long.class).single();
        List<RepairView> items = jdbc.sql("select " + COLUMNS + " from equipment.repair_order" + where
                        + " order by reported_at desc, id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(RepairService::row).list().stream().map(this::view).toList();
        return new PageResult<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    RepairDetail get(long id) {
        Row r = load(id);
        List<RepairLogView> logs = jdbc.sql("""
                        select id, action, from_status, to_status, note, actor, occurred_at
                        from equipment.repair_order_log where order_id = :id order by occurred_at, id""")
                .param("id", id)
                .query((rs, i) -> new RepairLogView(rs.getLong(1), RepairAction.valueOf(rs.getString(2)),
                        rs.getString(3) == null ? null : RepairStatus.valueOf(rs.getString(3)),
                        RepairStatus.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6),
                        rs.getObject(7, OffsetDateTime.class)))
                .list();
        return new RepairDetail(view(r), logs);
    }

    private RepairView view(Row r) {
        Long response = r.acceptedAt() == null ? null : Duration.between(r.reportedAt(), r.acceptedAt()).toMinutes();
        Long repair = r.repairStartedAt() == null || r.repairFinishedAt() == null ? null
                : Duration.between(r.repairStartedAt(), r.repairFinishedAt()).toMinutes();
        String causeLabel = r.causeCode() == null ? null
                : dictionaries.label(EquipmentDeclarations.FAULT_CAUSE, r.causeCode());
        return new RepairView(r.id(), r.code(), r.assetType(), r.assetId(), r.assetCode(), r.assetName(), r.title(),
                r.description(), r.stopped(), r.urgency(), r.source(), r.sourceTaskId(), r.status(), r.reportedBy(),
                r.reportedAt(), r.acceptedBy(), r.acceptedAt(), r.repairStartedAt(), r.repairFinishedAt(), r.causeCode(),
                causeLabel, r.cause(), r.solution(), r.vendor(), r.outsourcedAt(), r.expectedReturn(), r.returnedAt(),
                r.confirmedBy(), r.confirmedAt(), r.cancelReason(), response, repair, r.version());
    }

    private Row load(long id) {
        return jdbc.sql("select " + COLUMNS + " from equipment.repair_order where id = :id").param("id", id)
                .query(RepairService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.repair.notFound"));
    }

    // ---------- 报修 ----------

    @Transactional
    RepairDetail report(ReportRequest in) {
        Asset a = asset(in.assetType(), in.assetId());
        long id = insert(a, in.title().strip(), text(in.description()), Boolean.TRUE.equals(in.stopped()),
                in.urgency() == null ? Urgency.NORMAL : in.urgency(), RepairSource.MANUAL, null);
        return get(id);
    }

    /** 工装拆下时选了"待修"：自动报修（工装状态由调用方改为维修中） */
    public long reportForRemovedTooling(long toolingId, String toolingCode, String toolingName, String reason) {
        Asset a = new Asset(AssetType.TOOLING, toolingId, toolingCode, toolingName);
        String title = StringUtils.hasText(reason) ? reason.strip() : toolingCode;
        return insert(a, title.length() > 200 ? title.substring(0, 200) : title, text(reason), false, Urgency.NORMAL,
                RepairSource.TOOLING_REMOVAL, null);
    }

    /**
     * 检查任务不合格转报修。
     *
     * @return 新工单的 ID
     */
    public long reportForCareTask(AssetType assetType, long assetId, long taskId, String title, String description,
                                  boolean stopped) {
        Asset a = asset(assetType, assetId);
        return insert(a, title.length() > 200 ? title.substring(0, 200) : title,
                description == null || description.length() <= 1000 ? description : description.substring(0, 1000),
                stopped, Urgency.NORMAL, RepairSource.CARE_TASK, taskId);
    }

    /**
     * 停机记录转维修（2026-11-29）：设备停着，所以"是否停机"为是。
     *
     * @return 新工单的 ID
     */
    public long reportForDowntime(long equipmentId, long downtimeId, String title, String description) {
        Asset a = asset(AssetType.EQUIPMENT, equipmentId);
        long id = insert(a, title.length() > 200 ? title.substring(0, 200) : title,
                description == null || description.length() <= 1000 ? description : description.substring(0, 1000),
                true, Urgency.HIGH, RepairSource.DOWNTIME, null);
        jdbc.sql("update equipment.repair_order set source_downtime_id = :d where id = :id")
                .param("d", downtimeId).param("id", id).update();
        return id;
    }

    private record Asset(AssetType type, long id, String code, String name) {
    }

    private Asset asset(AssetType type, long id) {
        if (type == AssetType.EQUIPMENT) {
            EquipmentAsset e = equipment.findAsset(id)
                    .orElseThrow(() -> BusinessException.notFound("equipment.repair.assetNotFound"));
            if (!e.isServiceable()) {
                throw BusinessException.conflict("equipment.repair.assetNotServiceable", e.code());
            }
            return new Asset(type, e.id(), e.code(), e.name());
        }
        record T(String code, String name, String state) {
        }
        T t = jdbc.sql("select code, name, state from equipment.tooling where id = :id and not deleted").param("id", id)
                .query((rs, i) -> new T(rs.getString(1), rs.getString(2), rs.getString(3))).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.repair.assetNotFound"));
        if ("SCRAPPED".equals(t.state())) {
            throw BusinessException.conflict("equipment.repair.assetNotServiceable", t.code());
        }
        return new Asset(type, id, t.code(), t.name());
    }

    private long insert(Asset a, String title, String description, boolean stopped, Urgency urgency,
                        RepairSource source, Long taskId) {
        String code = codes.next(EquipmentDeclarations.REPAIR_NO);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into equipment.repair_order (code, asset_type, asset_id, asset_code, asset_name, title,
                            description, stopped, urgency, source, source_task_id, status, reported_by, reported_at,
                            created_by, created_at, updated_by, updated_at)
                        values (:c, :t, :a, :ac, :an, :ti, :d, :s, :ur, :src, :task, 'REPORTED', :u, now(), :u, now(),
                            :u, now())
                        returning id""")
                .param("c", code).param("t", a.type().name()).param("a", a.id()).param("ac", a.code())
                .param("an", a.name()).param("ti", title).param("d", description).param("s", stopped)
                .param("ur", urgency.name()).param("src", source.name()).param("task", taskId).param("u", user)
                .query(Long.class).single();
        log(id, RepairAction.REPORT, null, RepairStatus.REPORTED, description);
        if (a.type() == AssetType.TOOLING) {
            // 闲置工装送修：改为维修中（装在设备上的就地维修，状态不变）
            jdbc.sql("""
                            update equipment.tooling set state = 'REPAIR', version = version + 1, updated_by = :u,
                                updated_at = now()
                            where id = :id and state = 'IDLE'""")
                    .param("u", user).param("id", a.id()).update();
        }
        events.record(a.type(), a.id(), a.code(), EventType.REPAIR_REPORTED, "REPAIR_ORDER", id, code, title);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("asset", a.code(), "title", title, "source", source.name()));
        return id;
    }

    // ---------- 处理 ----------

    @Transactional
    RepairDetail accept(long id, int version) {
        Row r = load(id);
        move(r, version, RepairStatus.REPORTED, RepairStatus.IN_REPAIR, RepairAction.ACCEPT, null, """
                accepted_by = :u, accepted_at = now(), repair_started_at = now()""", Map.of());
        return get(id);
    }

    @Transactional
    RepairDetail outsource(long id, OutsourceRequest in) {
        Row r = load(id);
        Map<String, Object> p = new HashMap<>();
        p.put("vendor", in.vendor().strip());
        p.put("er", in.expectedReturn());
        move(r, in.version(), RepairStatus.IN_REPAIR, RepairStatus.OUTSOURCED, RepairAction.OUTSOURCE,
                text(in.note()) == null ? in.vendor().strip() : in.vendor().strip() + "：" + text(in.note()),
                "vendor = :vendor, outsourced_at = now(), expected_return = :er, returned_at = null", p);
        return get(id);
    }

    @Transactional
    RepairDetail returnBack(long id, ReturnRequest in) {
        Row r = load(id);
        move(r, in.version(), RepairStatus.OUTSOURCED, RepairStatus.IN_REPAIR, RepairAction.RETURN, text(in.note()),
                "returned_at = now()", Map.of());
        return get(id);
    }

    @Transactional
    RepairDetail finish(long id, FinishRequest in) {
        Row r = load(id);
        String cause = in.causeCode().strip();
        if (!dictionaries.isReferenceable(EquipmentDeclarations.FAULT_CAUSE, cause)) {
            throw new BusinessException("equipment.repair.causeInvalid", cause);
        }
        Map<String, Object> p = new HashMap<>();
        p.put("cc", cause);
        p.put("cause", text(in.cause()));
        p.put("sol", in.solution().strip());
        move(r, in.version(), RepairStatus.IN_REPAIR, RepairStatus.PENDING_CONFIRM, RepairAction.FINISH,
                in.solution().strip(), "repair_finished_at = now(), cause_code = :cc, cause = :cause, solution = :sol", p);
        return get(id);
    }

    @Transactional
    RepairDetail confirm(long id, ConfirmRequest in) {
        Row r = load(id);
        if (Boolean.TRUE.equals(in.approved())) {
            move(r, in.version(), RepairStatus.PENDING_CONFIRM, RepairStatus.CLOSED, RepairAction.CONFIRM,
                    text(in.note()), "confirmed_by = :u, confirmed_at = now()", Map.of());
            releaseTooling(r);
            events.record(r.assetType(), r.assetId(), r.assetCode(), EventType.REPAIR_CLOSED, "REPAIR_ORDER", r.id(),
                    r.code(), r.solution());
        } else {
            if (text(in.note()) == null) {
                throw new BusinessException("equipment.repair.rejectReasonRequired");
            }
            move(r, in.version(), RepairStatus.PENDING_CONFIRM, RepairStatus.IN_REPAIR, RepairAction.REJECT,
                    text(in.note()), "repair_finished_at = null", Map.of());
        }
        return get(id);
    }

    @Transactional
    RepairDetail cancel(long id, CancelRequest in) {
        Row r = load(id);
        Map<String, Object> p = new HashMap<>();
        p.put("reason", in.reason().strip());
        move(r, in.version(), RepairStatus.REPORTED, RepairStatus.CANCELLED, RepairAction.CANCEL, in.reason().strip(),
                "cancel_reason = :reason", p);
        releaseTooling(r);
        events.record(r.assetType(), r.assetId(), r.assetCode(), EventType.REPAIR_CANCELLED, "REPAIR_ORDER", r.id(),
                r.code(), in.reason().strip());
        return get(id);
    }

    /** 工装维修结束：没有其他进行中的工单时，"维修中"改回"闲置" */
    private void releaseTooling(Row r) {
        if (r.assetType() != AssetType.TOOLING) {
            return;
        }
        jdbc.sql("""
                        update equipment.tooling set state = 'IDLE', version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id and state = 'REPAIR' and not exists (select 1 from equipment.repair_order o
                            where o.asset_type = 'TOOLING' and o.asset_id = :id and o.id <> :order
                              and o.status not in ('CLOSED', 'CANCELLED'))""")
                .param("u", CurrentUser.username()).param("id", r.assetId()).param("order", r.id()).update();
    }

    /** 按"当前状态 + 版本号"改状态，两个人同时操作只有一个成功 */
    private void move(Row r, Integer version, RepairStatus from, RepairStatus to, RepairAction action, String note,
                      String set, Map<String, Object> params) {
        if (version == null || version != r.version()) {
            throw BusinessException.staleVersion();
        }
        if (r.status() != from) {
            throw BusinessException.conflict("equipment.repair.wrongStatus", r.code());
        }
        Map<String, Object> all = new HashMap<>(params);
        all.put("to", to.name());
        all.put("from", from.name());
        all.put("u", CurrentUser.username());
        all.put("id", r.id());
        all.put("v", r.version());
        int updated = jdbc.sql("update equipment.repair_order set status = :to, " + set + " " + """
                        , version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and status = :from and version = :v""")
                .params(all).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        log(r.id(), action, from, to, note);
        audit.record(ENTITY, r.id(), AuditLog.UPDATE, r.code(),
                Map.of("action", action.name(), "from", from.name(), "to", to.name()));
    }

    private void log(long orderId, RepairAction action, RepairStatus from, RepairStatus to, String note) {
        jdbc.sql("""
                        insert into equipment.repair_order_log (order_id, action, from_status, to_status, note, actor,
                            occurred_at)
                        values (:o, :a, :f, :t, :n, :u, now())""")
                .param("o", orderId).param("a", action.name()).param("f", from == null ? null : from.name())
                .param("t", to.name()).param("n", note).param("u", CurrentUser.username()).update();
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
