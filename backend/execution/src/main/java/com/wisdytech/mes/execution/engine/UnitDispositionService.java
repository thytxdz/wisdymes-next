package com.wisdytech.mes.execution.engine;

import com.wisdytech.mes.execution.UnitDispositions;
import com.wisdytech.mes.execution.engine.ShopFloorSnapshot.Route;
import com.wisdytech.mes.planning.WorkOrderRoutes.RouteStep;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.PageResult;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link UnitDispositions} 的实现（2026-11-26，质量模块第 1 批）：在 mes-server 里执行不良品处置。
 * 和进出站一样先锁住在制品这一行（{@code for update}），改完 {@code version + 1}，所以和 eip 同时处理同一个在制品时不会互相覆盖。
 * 不写过站记录：处置记录在质量模块的处置单里。
 */
@Service
class UnitDispositionService implements UnitDispositions {

    private static final String COLUMNS = """
            u.id, u.code, u.state, u.material_id, u.batch_id, u.work_order_id, u.step_id, u.operation_id,
            u.equipment_id, p.result, p.ng_code, coalesce(p.out_time, p.in_time), u.updated_at""";
    private static final String FROM = " " + """
             from execution.unit u
             left join execution.pass_record p on p.id = u.pass_id and p.in_time = u.pass_in_time""";

    private final JdbcClient jdbc;
    private final ShopFloorSnapshot snapshot;

    UnitDispositionService(JdbcClient jdbc, ShopFloorSnapshot snapshot) {
        this.jdbc = jdbc;
        this.snapshot = snapshot;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UnitInfo> find(String code) {
        if (!StringUtils.hasText(code)) {
            return Optional.empty();
        }
        return jdbc.sql("select " + COLUMNS + FROM + " where u.code = :code").param("code", code.strip())
                .query(this::row).optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UnitInfo> findAll(Collection<String> codes) {
        List<String> list = codes.stream().filter(StringUtils::hasText).map(String::strip).distinct().toList();
        if (list.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select " + COLUMNS + FROM + " where u.code in (:codes) order by u.code")
                .param("codes", list).query(this::row).list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UnitInfo> findByIds(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select " + COLUMNS + FROM + " where u.id in (:ids) order by u.code")
                .param("ids", List.copyOf(ids)).query(this::row).list();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<UnitInfo> ngUnits(NgSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 500);
        String where = " " + """
                 where u.state = 'HOLD_NG'
                   and (cast(:op as bigint) is null or u.operation_id = :op)
                   and (cast(:batch as bigint) is null or u.batch_id = :batch)
                   and (cast(:k as text) is null or upper(u.code) like :k)""";
        Map<String, Object> params = new HashMap<>();
        params.put("op", s.operationId());
        params.put("batch", s.batchId());
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        long total = jdbc.sql("select count(*) from execution.unit u" + where).params(params)
                .query(Long.class).single();
        List<UnitInfo> rows = jdbc.sql("select " + COLUMNS + FROM + where
                        + " order by u.updated_at desc, u.id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(this::row).list();
        return new PageResult<>(rows, total, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UnitInfo> passedAt(long equipmentId, OffsetDateTime from, OffsetDateTime to, int limit) {
        List<Long> ids = jdbc.sql("""
                        select distinct unit_id from execution.pass_record
                        where equipment_id = :eq and in_time >= :from and in_time < :to
                        limit :limit""")
                .param("eq", equipmentId).param("from", from).param("to", to).param("limit", limit)
                .query(Long.class).list();
        return findByIds(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StepOption> reworkTargets(String code) {
        UnitInfo u = find(code).orElseThrow(() -> BusinessException.notFound("execution.unitUnknown", code));
        Route route = snapshot.route(u.workOrderId());
        RouteStep current = route.step(u.stepId())
                .orElseThrow(() -> new BusinessException("execution.routeMissing", code));
        Map<Long, Integer> passes = passCounts(u.id());
        List<StepOption> options = new ArrayList<>();
        for (RouteStep s : route.steps()) {
            if (s.segmentId() == current.segmentId() && s.seq() <= current.seq()) {
                options.add(new StepOption(s.id(), s.seq(), s.operationId(), s.operationCode(), s.maxRefeeds(),
                        refeeds(passes, s.id()), s.id() == current.id()));
            }
        }
        return options;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UnitInfo apply(String code, Action action, Long targetStepId) {
        Objects.requireNonNull(action, "action");
        UnitInfo u = lock(code);
        Route route = snapshot.route(u.workOrderId());
        RouteStep current = route.step(u.stepId())
                .orElseThrow(() -> new BusinessException("execution.routeMissing", code));
        switch (action) {
            case CONCESSION -> {
                requireState(u, StationEngine.HOLD_NG);
                String next = route.next(current).isPresent() ? StationEngine.WAITING : StationEngine.DONE;
                update(u.id(), next, null);
            }
            case SCRAP -> {
                requireState(u, StationEngine.HOLD_NG, StationEngine.WAITING);
                update(u.id(), StationEngine.SCRAPPED, null);
            }
            case RETEST, REWORK -> {
                requireState(u, StationEngine.HOLD_NG, StationEngine.WAITING);
                RouteStep target = action == Action.RETEST ? current : route.step(required(targetStepId))
                        .filter(s -> s.segmentId() == current.segmentId() && s.seq() <= current.seq())
                        .orElseThrow(() -> new BusinessException("execution.disposition.badTarget", code));
                int done = refeeds(passCounts(u.id()), target.id());
                if (target.maxRefeeds() != null && done >= target.maxRefeeds()) {
                    throw new BusinessException("execution.disposition.refeedLimit", code, target.operationCode(),
                            String.valueOf(target.maxRefeeds()));
                }
                update(u.id(), StationEngine.WAITING, target.id());
            }
            default -> throw new IllegalStateException(action.name());
        }
        return find(code).orElseThrow();
    }

    // ---------- 内部 ----------

    private UnitInfo lock(String code) {
        String c = code == null ? "" : code.strip();
        return jdbc.sql("select " + COLUMNS + FROM + " where u.code = :code for update of u").param("code", c)
                .query(this::row).optional()
                .orElseThrow(() -> BusinessException.notFound("execution.unitUnknown", c));
    }

    private void update(long id, String state, Long nextStepId) {
        jdbc.sql("""
                        update execution.unit set state = :state, next_step_id = :next, updated_at = now(),
                            version = version + 1
                        where id = :id""")
                .param("state", state).param("next", nextStepId).param("id", id).update();
    }

    private static void requireState(UnitInfo u, String... allowed) {
        for (String a : allowed) {
            if (a.equals(u.state())) {
                return;
            }
        }
        throw new BusinessException("execution.disposition.badState", u.code(), u.state());
    }

    private static long required(Long id) {
        if (id == null) {
            throw new BusinessException("execution.disposition.targetRequired");
        }
        return id;
    }

    /** 每一步过站了几次 */
    private Map<Long, Integer> passCounts(long unitId) {
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.sql("select step_id, count(*) from execution.pass_record where unit_id = :u group by step_id")
                .param("u", unitId)
                .query((rs, i) -> counts.put(rs.getLong(1), rs.getInt(2))).list();
        return counts;
    }

    /** 复投次数 = 在这一步过站的次数 − 1（第一次不算复投） */
    private static int refeeds(Map<Long, Integer> passes, long stepId) {
        return Math.max(passes.getOrDefault(stepId, 0) - 1, 0);
    }

    private UnitInfo row(ResultSet rs, int i) throws SQLException {
        long operationId = rs.getLong(8);
        var op = snapshot.operation(operationId);
        return new UnitInfo(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5),
                rs.getLong(6), rs.getLong(7), operationId, op == null ? null : op.code(), (Long) rs.getObject(9),
                rs.getString(10), rs.getString(11), rs.getObject(12, OffsetDateTime.class),
                rs.getObject(13, OffsetDateTime.class));
    }
}
