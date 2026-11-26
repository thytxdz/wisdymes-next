package com.wisdytech.mes.production.activation;

import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.EquipmentDirectory.Placement;
import com.wisdytech.mes.planning.BatchClosed;
import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.BatchDirectory.BatchState;
import com.wisdytech.mes.planning.BatchDirectory.BatchStep;
import com.wisdytech.mes.planning.BatchDirectory.BatchSummary;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.production.EquipmentActivations;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivateRequest;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationSearch;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationCandidateSearch;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationCandidate;
import com.wisdytech.mes.production.activation.ActivationDtos.CurrentActivation;
import com.wisdytech.mes.production.activation.ActivationDtos.EndReason;
import com.wisdytech.mes.production.activation.ActivationDtos.EquipmentActivationView;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationOptions;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationHistorySearch;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationHistoryView;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationLine;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationOperation;
import org.springframework.context.MessageSource;
import org.springframework.context.event.EventListener;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 设备激活批次的业务规则（2026-11-24 决策，2026-11-25 实现）：
 * <ul>
 *   <li>任何工序的设备都可以激活一个批次；一台设备同一时间只有一个激活（数据库唯一约束），重新激活就顶替并记录；</li>
 *   <li>设备必须是启用的；批次必须是已下达或生产中（草稿、暂停、已完工不能激活）；激活不改批次状态，
 *       批次第一次过站时才变"生产中"；</li>
 *   <li>匹配：批次的工序计划里要有一步，工序是设备挂的工位做的工序，产线不限或者包含这个工位的产线；
 *       有多步对得上时取工单顺序、段、步骤最前的那一步；</li>
 *   <li>一次可以激活多台设备（例如卷绕 1～5 号机做批次 A），一台不行就全部不激活，逐台说明原因；</li>
 *   <li>批次撤回、完工、删除时（计划管理发出 {@link BatchClosed}），在同一个事务里自动结束它的激活；
 *       批次暂停时激活保留（以后 EIP 拦截生产），但不能新激活。</li>
 * </ul>
 */
@Service
class ActivationService implements EquipmentActivations {

    static final String ENTITY = "production.activation";
    private static final String COLUMNS = """
            id, equipment_id, equipment_code, batch_id, batch_code, work_order_id, operation_id, line_id, remark,
            started_by, started_at, ended_by, ended_at, end_reason""";

    private final JdbcClient jdbc;
    private final EquipmentDirectory equipment;
    private final BatchDirectory batches;
    private final AuditLog audit;
    private final MessageSource messages;

    ActivationService(JdbcClient jdbc, EquipmentDirectory equipment, BatchDirectory batches, AuditLog audit,
                      MessageSource messages) {
        this.jdbc = jdbc;
        this.equipment = equipment;
        this.batches = batches;
        this.audit = audit;
        this.messages = messages;
    }

    private record Row(long id, long equipmentId, String equipmentCode, long batchId, String batchCode,
                       long workOrderId, long operationId, long lineId, String remark, String startedBy,
                       OffsetDateTime startedAt, String endedBy, OffsetDateTime endedAt, EndReason endReason) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        String reason = rs.getString(14);
        return new Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getString(5),
                rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getString(9), rs.getString(10),
                rs.getObject(11, OffsetDateTime.class), rs.getString(12), rs.getObject(13, OffsetDateTime.class),
                reason == null ? null : EndReason.valueOf(reason));
    }

    /** 设备和批次的一处匹配：批次的哪一步、设备的哪个工位 */
    private record Match(BatchStep step, Placement placement) {
    }

    // ---------- 公开端口 ----------

    @Override
    @Transactional(readOnly = true)
    public Optional<ActiveBatch> current(long equipmentId) {
        return jdbc.sql("select " + COLUMNS + " from production.equipment_activation"
                        + " where equipment_id = :e and ended_at is null")
                .param("e", equipmentId).query(ActivationService::row).optional()
                .map(r -> new ActiveBatch(r.id(), r.equipmentId(), r.batchId(), r.batchCode(), r.workOrderId(),
                        r.operationId(), r.lineId(), r.startedBy(), r.startedAt()));
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<EquipmentActivationView> search(ActivationSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        List<EquipmentPlacement> all = equipment.searchActive(s.lineId(), s.operationId(), s.keyword());
        Map<Long, Row> active = activeOf(all.stream().map(EquipmentPlacement::id).toList());
        List<EquipmentPlacement> filtered = all.stream()
                .filter(e -> s.activated() == null || s.activated() == active.containsKey(e.id()))
                .toList();
        List<EquipmentPlacement> slice = filtered.stream().skip((long) (page - 1) * size).limit(size).toList();
        return new PageResult<>(views(slice, active), filtered.size(), page, size);
    }

    @Transactional(readOnly = true)
    ActivationOptions options() {
        Map<Long, ActivationLine> lines = new LinkedHashMap<>();
        Map<Long, ActivationOperation> operations = new LinkedHashMap<>();
        for (EquipmentPlacement e : equipment.searchActive(null, null, null)) {
            for (Placement p : e.placements()) {
                lines.putIfAbsent(p.lineId(), lineRef(p));
                if (p.operationId() != null) {
                    operations.putIfAbsent(p.operationId(), operationRef(p));
                }
            }
        }
        List<ActivationLine> lineList = lines.values().stream()
                .sorted((a, b) -> a.code().compareTo(b.code())).toList();
        List<ActivationOperation> opList = operations.values().stream()
                .sorted((a, b) -> a.code().compareTo(b.code())).toList();
        return new ActivationOptions(lineList, opList);
    }

    @Transactional(readOnly = true)
    List<ActivationCandidate> candidates(ActivationCandidateSearch s) {
        if (s.equipmentIds() == null || s.equipmentIds().isEmpty()) {
            return List.of();
        }
        List<EquipmentPlacement> list = equipment.findByIds(new LinkedHashSet<>(s.equipmentIds()));
        if (list.size() != new LinkedHashSet<>(s.equipmentIds()).size()) {
            return List.of();
        }
        Set<Long> ops = list.stream().flatMap(e -> e.placements().stream()).map(Placement::operationId)
                .filter(id -> id != null).collect(Collectors.toSet());
        if (ops.isEmpty()) {
            return List.of();
        }
        List<BatchSummary> open = batches.searchOpen(s.keyword(), ops, 200);
        Map<Long, List<BatchStep>> steps = batches.steps(open.stream().map(BatchSummary::id).toList());
        List<ActivationCandidate> result = new ArrayList<>();
        for (BatchSummary b : open) {
            List<BatchStep> bs = steps.getOrDefault(b.id(), List.of());
            if (list.stream().allMatch(e -> match(e, bs).isPresent())) {
                result.add(new ActivationCandidate(b.id(), b.code(), b.status(), b.orderCode(), b.productCode(),
                        b.productName(), b.quantity(), b.unit()));
                if (result.size() >= 50) {
                    break;
                }
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    PageResult<ActivationHistoryView> history(ActivationHistorySearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        StringBuilder where = new StringBuilder(" where true");
        Map<String, Object> params = new HashMap<>();
        if (s.equipmentId() != null) {
            where.append(" and equipment_id = :e");
            params.put("e", s.equipmentId());
        }
        if (s.batchId() != null) {
            where.append(" and batch_id = :b");
            params.put("b", s.batchId());
        }
        long total = jdbc.sql("select count(*) from production.equipment_activation" + where).params(params)
                .query(Long.class).single();
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from production.equipment_activation" + where
                        + " order by started_at desc, id desc limit :limit offset :offset")
                .params(params).param("limit", size).param("offset", (page - 1) * size)
                .query(ActivationService::row).list();
        Map<Long, EquipmentPlacement> eq = byId(equipment.findByIds(
                rows.stream().map(Row::equipmentId).collect(Collectors.toSet())), EquipmentPlacement::id);
        Map<Long, List<BatchStep>> steps = batches.steps(rows.stream().map(Row::batchId).collect(Collectors.toSet()));
        List<ActivationHistoryView> items = rows.stream().map(r -> {
            EquipmentPlacement e = eq.get(r.equipmentId());
            BatchStep step = stepOf(steps, r);
            return new ActivationHistoryView(r.id(), r.equipmentId(), r.equipmentCode(), e == null ? null : e.name(),
                    r.batchId(), r.batchCode(), step == null ? null : step.workOrderCode(),
                    operationOf(r, e, step), lineOf(r, e), r.remark(), r.startedBy(), r.startedAt(), r.endedBy(),
                    r.endedAt(), r.endReason());
        }).toList();
        return new PageResult<>(items, total, page, size);
    }

    // ---------- 激活、取消 ----------

    @Transactional
    List<EquipmentActivationView> activate(ActivateRequest request) {
        List<Long> ids = List.copyOf(new LinkedHashSet<>(request.equipmentIds()));
        Locale locale = LocaleContextHolder.getLocale();
        BatchSummary batch = batches.find(request.batchId())
                .orElseThrow(() -> BusinessException.notFound("production.activation.batchNotFound",
                        String.valueOf(request.batchId())));
        if (batch.status() != BatchState.RELEASED && batch.status() != BatchState.IN_PROGRESS) {
            throw BusinessException.conflict("production.activation.batchNotOpen", batch.code(),
                    msg("production.activation.batchState." + batch.status().name(), locale));
        }
        List<BatchStep> steps = batches.steps(List.of(batch.id())).getOrDefault(batch.id(), List.of());
        Map<Long, EquipmentPlacement> found = byId(equipment.findByIds(ids), EquipmentPlacement::id);
        List<String> errors = new ArrayList<>();
        Map<Long, Match> matches = new LinkedHashMap<>();
        for (Long id : ids) {
            EquipmentPlacement e = found.get(id);
            if (e == null) {
                errors.add(msg("production.activation.equipmentNotFound", locale, id));
            } else if (e.status() != DataStatus.ACTIVE) {
                errors.add(msg("production.activation.equipmentNotActive", locale, e.code()));
            } else {
                Optional<Match> m = match(e, steps);
                if (m.isEmpty()) {
                    errors.add(msg("production.activation.noMatch", locale, e.code(), batch.code()));
                } else {
                    matches.put(id, m.get());
                }
            }
        }
        if (!errors.isEmpty()) {
            throw BusinessException.conflict("production.activation.rejected", String.join("；", errors));
        }
        // 先锁住这些设备当前的激活，同一台设备的并发激活在这里排队
        Map<Long, Row> current = new HashMap<>();
        jdbc.sql("select " + COLUMNS + " from production.equipment_activation"
                        + " where equipment_id in (:ids) and ended_at is null for update")
                .param("ids", ids).query(ActivationService::row).list()
                .forEach(r -> current.put(r.equipmentId(), r));
        String user = CurrentUser.username();
        try {
            for (Long id : ids) {
                EquipmentPlacement e = found.get(id);
                Row old = current.get(id);
                if (old != null && old.batchId() == batch.id()) {
                    continue; // 已经在做这个批次，不重复记录
                }
                if (old != null) {
                    end(List.of(old.id()), EndReason.REPLACED, user);
                }
                Match m = matches.get(id);
                long newId = jdbc.sql("""
                                insert into production.equipment_activation
                                    (equipment_id, equipment_code, batch_id, batch_code, work_order_id, operation_id,
                                     line_id, remark, started_by, started_at)
                                values (:e, :ec, :b, :bc, :wo, :op, :line, :remark, :u, now()) returning id""")
                        .param("e", id).param("ec", e.code()).param("b", batch.id()).param("bc", batch.code())
                        .param("wo", m.step().workOrderId()).param("op", m.step().operationId())
                        .param("line", m.placement().lineId()).param("remark", trim(request.remark()))
                        .param("u", user).query(Long.class).single();
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("equipment", e.code());
                detail.put("batch", batch.code());
                detail.put("workOrder", m.step().workOrderCode());
                detail.put("operation", m.step().operationCode());
                detail.put("line", m.placement().lineCode());
                if (old != null) {
                    detail.put("replaced", old.batchCode());
                }
                audit.record(ENTITY, newId, "ACTIVATE", e.code() + " → " + batch.code(), detail);
            }
        } catch (DuplicateKeyException ex) {
            throw BusinessException.conflict("production.activation.concurrent");
        }
        Map<Long, Row> active = activeOf(ids);
        return views(ids.stream().map(found::get).toList(), active);
    }

    @Transactional
    void cancel(List<Long> activationIds) {
        List<Long> ids = List.copyOf(new LinkedHashSet<>(activationIds));
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from production.equipment_activation"
                        + " where id in (:ids) for update")
                .param("ids", ids).query(ActivationService::row).list();
        Map<Long, Row> byId = byId(rows, Row::id);
        for (Long id : ids) {
            Row r = byId.get(id);
            if (r == null) {
                throw BusinessException.notFound("production.activation.notFound", String.valueOf(id));
            }
            if (r.endedAt() != null) {
                throw BusinessException.conflict("production.activation.alreadyEnded", r.equipmentCode(),
                        r.batchCode());
            }
        }
        String user = CurrentUser.username();
        end(ids, EndReason.CANCELLED, user);
        for (Row r : rows) {
            audit.record(ENTITY, r.id(), "CANCEL", r.equipmentCode() + " → " + r.batchCode(),
                    Map.of("equipment", r.equipmentCode(), "batch", r.batchCode()));
        }
    }

    /**
     * 批次撤回、完工、删除：在计划管理的同一个事务里同步结束这些批次的激活。
     */
    @EventListener
    void onBatchClosed(BatchClosed event) {
        if (event.batchIds() == null || event.batchIds().isEmpty()) {
            return;
        }
        EndReason reason = switch (event.reason()) {
            case WITHDRAWN -> EndReason.BATCH_WITHDRAWN;
            case COMPLETED -> EndReason.BATCH_COMPLETED;
            case DELETED -> EndReason.BATCH_DELETED;
        };
        List<Row> rows = jdbc.sql("""
                        update production.equipment_activation
                        set ended_at = now(), ended_by = :u, end_reason = :reason
                        where batch_id in (:ids) and ended_at is null
                        returning\s""" + COLUMNS)
                .param("u", CurrentUser.username()).param("reason", reason.name())
                .param("ids", event.batchIds()).query(ActivationService::row).list();
        for (Row r : rows) {
            audit.record(ENTITY, r.id(), "END", r.equipmentCode() + " → " + r.batchCode(),
                    Map.of("equipment", r.equipmentCode(), "batch", r.batchCode(), "reason", reason.name()));
        }
    }

    private void end(List<Long> ids, EndReason reason, String user) {
        jdbc.sql("""
                        update production.equipment_activation set ended_at = now(), ended_by = :u, end_reason = :reason
                        where id in (:ids) and ended_at is null""")
                .param("u", user).param("reason", reason.name()).param("ids", ids).update();
    }

    // ---------- 匹配和组装 ----------

    /**
     * 设备能不能做这个批次：按工单顺序、段、步骤找第一步，工序是设备某个工位做的工序，
     * 产线不限或者包含这个工位的产线。
     */
    static Optional<Match> match(EquipmentPlacement e, List<BatchStep> steps) {
        for (BatchStep step : steps) {
            for (Placement p : e.placements()) {
                if (p.operationId() != null && p.operationId() == step.operationId()
                        && (step.lineIds().isEmpty() || step.lineIds().contains(p.lineId()))) {
                    return Optional.of(new Match(step, p));
                }
            }
        }
        return Optional.empty();
    }

    private Map<Long, Row> activeOf(Collection<Long> equipmentIds) {
        Map<Long, Row> result = new HashMap<>();
        if (equipmentIds.isEmpty()) {
            return result;
        }
        jdbc.sql("select " + COLUMNS + " from production.equipment_activation"
                        + " where equipment_id in (:ids) and ended_at is null")
                .param("ids", List.copyOf(equipmentIds)).query(ActivationService::row).list()
                .forEach(r -> result.put(r.equipmentId(), r));
        return result;
    }

    private List<EquipmentActivationView> views(List<EquipmentPlacement> list, Map<Long, Row> active) {
        List<Long> batchIds = list.stream().map(e -> active.get(e.id())).filter(r -> r != null)
                .map(Row::batchId).distinct().toList();
        Map<Long, BatchSummary> summaries = byId(batches.findAll(batchIds), BatchSummary::id);
        Map<Long, List<BatchStep>> steps = batches.steps(batchIds);
        List<EquipmentActivationView> result = new ArrayList<>();
        for (EquipmentPlacement e : list) {
            Map<Long, ActivationLine> lines = new LinkedHashMap<>();
            Map<Long, ActivationOperation> ops = new LinkedHashMap<>();
            for (Placement p : e.placements()) {
                lines.putIfAbsent(p.lineId(), lineRef(p));
                if (p.operationId() != null) {
                    ops.putIfAbsent(p.operationId(), operationRef(p));
                }
            }
            Row r = active.get(e.id());
            CurrentActivation current = null;
            if (r != null) {
                BatchSummary b = summaries.get(r.batchId());
                BatchStep step = stepOf(steps, r);
                current = new CurrentActivation(r.id(), r.batchId(), r.batchCode(), b == null ? null : b.status(),
                        b == null ? null : b.orderCode(), b == null ? null : b.productCode(),
                        b == null ? null : b.productName(), step == null ? null : step.workOrderCode(),
                        operationOf(r, e, step), lineOf(r, e), r.remark(), r.startedBy(), r.startedAt());
            }
            result.add(new EquipmentActivationView(e.id(), e.code(), e.name(), List.copyOf(lines.values()),
                    List.copyOf(ops.values()), current));
        }
        return result;
    }

    private static BatchStep stepOf(Map<Long, List<BatchStep>> steps, Row r) {
        return steps.getOrDefault(r.batchId(), List.of()).stream()
                .filter(s -> s.workOrderId() == r.workOrderId() && s.operationId() == r.operationId())
                .findFirst().orElse(null);
    }

    private static ActivationOperation operationOf(Row r, EquipmentPlacement e, BatchStep step) {
        if (step != null) {
            return new ActivationOperation(step.operationId(), step.operationCode(), step.operationNames());
        }
        if (e != null) {
            for (Placement p : e.placements()) {
                if (p.operationId() != null && p.operationId() == r.operationId()) {
                    return operationRef(p);
                }
            }
        }
        return new ActivationOperation(r.operationId(), null, Map.of());
    }

    private static ActivationLine lineOf(Row r, EquipmentPlacement e) {
        if (e != null) {
            for (Placement p : e.placements()) {
                if (p.lineId() == r.lineId()) {
                    return lineRef(p);
                }
            }
        }
        return new ActivationLine(r.lineId(), null, null);
    }

    private static ActivationLine lineRef(Placement p) {
        return new ActivationLine(p.lineId(), p.lineCode(), p.lineName());
    }

    private static ActivationOperation operationRef(Placement p) {
        return new ActivationOperation(p.operationId(), p.operationCode(), p.operationNames());
    }

    private static <T> Map<Long, T> byId(Collection<T> items, Function<T, Long> id) {
        Map<Long, T> map = new LinkedHashMap<>();
        items.forEach(i -> map.put(id.apply(i), i));
        return map;
    }

    private String msg(String code, Locale locale, Object... args) {
        return messages.getMessage(code, args, code, locale);
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
