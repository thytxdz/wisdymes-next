package com.wisdytech.mes.inventory.warehouse;

import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.inventory.Warehouses;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.PlantDirectory;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 仓库的业务规则（2026-11-26）：见 {@link Warehouses}。线边库绑定的产线、工序必须存在；
 * 启用时绑定的产线、工序也要是启用的。
 */
@Service
class WarehouseService implements Warehouses {

    static final String ENTITY = "inventory.warehouse";
    private static final String COLUMNS = """
            id, code, name, kind, status, remark, version, updated_by, updated_at""";

    private final JdbcClient jdbc;
    private final PlantDirectory plants;
    private final OperationCatalog operations;
    private final AuditLog audit;

    WarehouseService(JdbcClient jdbc, PlantDirectory plants, OperationCatalog operations, AuditLog audit) {
        this.jdbc = jdbc;
        this.plants = plants;
        this.operations = operations;
        this.audit = audit;
    }

    private record Row(long id, String code, String name, WarehouseKind kind, DataStatus status, String remark,
                       int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getString(2), rs.getString(3), WarehouseKind.valueOf(rs.getString(4)),
                DataStatus.valueOf(rs.getString(5)), rs.getString(6), rs.getInt(7), rs.getString(8),
                rs.getObject(9, OffsetDateTime.class));
    }

    // ---------- 查询 ----------

    @Override
    @Transactional(readOnly = true)
    public List<WarehouseView> list(WarehouseKind kind) {
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from inventory.warehouse where not deleted and kind = :k"
                        + " order by code")
                .param("k", kind.name()).query(WarehouseService::row).list();
        return views(rows);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WarehouseView> find(long id) {
        return jdbc.sql("select " + COLUMNS + " from inventory.warehouse where id = :id and not deleted")
                .param("id", id).query(WarehouseService::row).optional().map(r -> views(List.of(r)).getFirst());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WarehouseView> findByCode(String code) {
        return jdbc.sql("select " + COLUMNS + " from inventory.warehouse where upper(code) = upper(:c) and not deleted")
                .param("c", code.strip()).query(WarehouseService::row).optional()
                .map(r -> views(List.of(r)).getFirst());
    }

    private List<WarehouseView> views(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(Row::id).toList();
        Map<Long, List<Long>> lines = links("warehouse_line", "line_id", ids);
        Map<Long, List<Long>> ops = links("warehouse_operation", "operation_id", ids);
        return rows.stream().map(r -> {
            List<Long> l = lines.getOrDefault(r.id(), List.of());
            List<Long> o = ops.getOrDefault(r.id(), List.of());
            return new WarehouseView(r.id(), r.code(), r.name(), r.kind(), r.status(), l, o, r.remark(),
                    completeness(r.kind(), r.name(), l, o).missingFields(), r.version(), r.updatedBy(), r.updatedAt());
        }).toList();
    }

    private Map<Long, List<Long>> links(String table, String column, List<Long> ids) {
        Map<Long, List<Long>> result = new HashMap<>();
        jdbc.sql("select warehouse_id, " + column + " from inventory." + table + " where warehouse_id in (:ids)"
                        + " order by " + column)
                .param("ids", ids)
                .query((rs, i) -> result.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        return result;
    }

    static Completeness completeness(WarehouseKind kind, String name, List<Long> lineIds, List<Long> operationIds) {
        Completeness c = Completeness.check().require("name", "inventory.warehouse.field.name", name);
        if (kind == WarehouseKind.LINE_SIDE) {
            c.require("lineIds", "inventory.warehouse.field.lines", lineIds)
                    .require("operationIds", "inventory.warehouse.field.operations", operationIds);
        }
        return c;
    }

    // ---------- 维护 ----------

    @Override
    @Transactional
    public WarehouseView create(WarehouseKind kind, WarehouseInput in, Boolean activate) {
        String code = code(in.code());
        DataStatus status = DataStatus.initial(activate);
        List<Long> lineIds = distinct(in.lineIds());
        List<Long> opIds = distinct(in.operationIds());
        checkCode(code, null);
        checkLinks(lineIds, opIds, status);
        completeness(kind, text(in.name()), lineIds, opIds).requireIfNotDraft(status);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into inventory.warehouse (code, name, kind, status, remark, created_by, created_at,
                            updated_by, updated_at)
                        values (:code, :name, :kind, :status, :remark, :u, now(), :u, now()) returning id""")
                .param("code", code).param("name", text(in.name())).param("kind", kind.name())
                .param("status", status.name()).param("remark", text(in.remark())).param("u", user)
                .query(Long.class).single();
        saveLinks(id, lineIds, opIds);
        WarehouseView created = find(id).orElseThrow();
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", created));
        return created;
    }

    @Override
    @Transactional
    public WarehouseView update(long id, WarehouseInput in, int version) {
        WarehouseView before = load(id);
        if (before.version() != version) {
            throw BusinessException.staleVersion();
        }
        String code = code(in.code());
        if (!code.equals(before.code())) {
            before.status().checkCodeChangeable();
        }
        List<Long> lineIds = distinct(in.lineIds());
        List<Long> opIds = distinct(in.operationIds());
        checkCode(code, id);
        checkLinks(lineIds, opIds, before.status());
        completeness(before.kind(), text(in.name()), lineIds, opIds).requireIfNotDraft(before.status());
        int updated = jdbc.sql("""
                        update inventory.warehouse set code = :code, name = :name, remark = :remark,
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("code", code).param("name", text(in.name())).param("remark", text(in.remark()))
                .param("u", CurrentUser.username()).param("id", id).param("v", version).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        saveLinks(id, lineIds, opIds);
        WarehouseView after = find(id).orElseThrow();
        audit.record(ENTITY, id, AuditLog.UPDATE, code, Map.of("before", before, "after", after));
        return after;
    }

    @Override
    @Transactional
    public void delete(long id) {
        WarehouseView before = load(id);
        before.status().checkDeletable();
        jdbc.sql("delete from inventory.warehouse_line where warehouse_id = :id").param("id", id).update();
        jdbc.sql("delete from inventory.warehouse_operation where warehouse_id = :id").param("id", id).update();
        jdbc.sql("update inventory.warehouse set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    @Override
    @Transactional
    public void changeStatus(List<Long> ids, DataStatus next) {
        List<WarehouseView> targets = ids.stream().distinct().map(this::load).toList();
        if (next == DataStatus.ACTIVE) {
            Completeness.Batch batch = Completeness.batch();
            for (WarehouseView w : targets) {
                batch.add(w.code(), completeness(w.kind(), w.name(), w.lineIds(), w.operationIds()));
            }
            batch.orThrow();
            for (WarehouseView w : targets) {
                checkLinks(w.lineIds(), w.operationIds(), DataStatus.ACTIVE);
            }
        }
        for (WarehouseView w : targets) {
            DataStatus target = next == DataStatus.ACTIVE ? w.status().activate() : w.status().deactivate();
            if (target == w.status()) {
                continue;
            }
            jdbc.sql("""
                            update inventory.warehouse set status = :s, version = version + 1, updated_by = :u,
                                updated_at = now() where id = :id""")
                    .param("s", target.name()).param("u", CurrentUser.username()).param("id", w.id()).update();
            audit.record(ENTITY, w.id(), AuditLog.UPDATE, w.code(),
                    Map.of("before", Map.of("status", w.status()), "after", Map.of("status", target)));
        }
    }

    @Override
    @Transactional
    public long feedingPointLocation(long feedingPointId, String pointCode, String pointName) {
        String code = "@" + pointCode.strip();
        Optional<Long> existing = jdbc.sql("""
                        select id from inventory.warehouse where feeding_point_id = :p and not deleted""")
                .param("p", feedingPointId).query(Long.class).optional();
        String user = CurrentUser.username();
        if (existing.isPresent()) {
            jdbc.sql("""
                            update inventory.warehouse set code = :c, name = :n, updated_by = :u, updated_at = now()
                            where id = :id and (code <> :c or coalesce(name, '') <> coalesce(:n, ''))""")
                    .param("c", code).param("n", text(pointName)).param("u", user).param("id", existing.get())
                    .update();
            return existing.get();
        }
        return jdbc.sql("""
                        insert into inventory.warehouse (code, name, kind, status, feeding_point_id, created_by,
                            created_at, updated_by, updated_at)
                        values (:c, :n, 'FEEDING_POINT', 'ACTIVE', :p, :u, now(), :u, now())
                        on conflict (feeding_point_id) where feeding_point_id is not null and not deleted
                        do update set updated_at = inventory.warehouse.updated_at
                        returning id""")
                .param("c", code).param("n", text(pointName)).param("p", feedingPointId).param("u", user)
                .query(Long.class).single();
    }

    // ---------- 校验 ----------

    private WarehouseView load(long id) {
        return find(id).orElseThrow(() -> BusinessException.notFound("inventory.warehouse.notFound",
                String.valueOf(id)));
    }

    private void checkCode(String code, Long self) {
        boolean taken = jdbc.sql("""
                        select exists (select 1 from inventory.warehouse
                        where upper(code) = upper(:c) and not deleted and (cast(:self as bigint) is null or id <> :self))""")
                .param("c", code).param("self", self).query(Boolean.class).single();
        if (taken) {
            throw BusinessException.conflict("inventory.warehouse.codeDuplicated", code);
        }
    }

    /** 产线、工序要存在；保存后的状态不是草稿时还要是启用的 */
    private void checkLinks(List<Long> lineIds, List<Long> opIds, DataStatus status) {
        if (!lineIds.isEmpty()) {
            Map<Long, PlantDirectory.LineRef> lines = plants.lines().stream()
                    .collect(Collectors.toMap(PlantDirectory.LineRef::id, l -> l));
            for (Long id : lineIds) {
                PlantDirectory.LineRef l = lines.get(id);
                if (l == null) {
                    throw new BusinessException("inventory.warehouse.lineNotFound", String.valueOf(id));
                }
                if (status != DataStatus.DRAFT && !l.status().isReferenceable()) {
                    throw new BusinessException("inventory.warehouse.lineNotActive", l.code());
                }
            }
        }
        if (!opIds.isEmpty()) {
            Map<Long, OperationCatalog.OperationRef> ops = operations.refs().stream()
                    .collect(Collectors.toMap(OperationCatalog.OperationRef::id, o -> o));
            for (Long id : opIds) {
                OperationCatalog.OperationRef o = ops.get(id);
                if (o == null) {
                    throw new BusinessException("inventory.warehouse.operationNotFound", String.valueOf(id));
                }
                if (status != DataStatus.DRAFT && !o.status().isReferenceable()) {
                    throw new BusinessException("inventory.warehouse.operationNotActive", o.code());
                }
            }
        }
    }

    private void saveLinks(long id, List<Long> lineIds, List<Long> opIds) {
        jdbc.sql("delete from inventory.warehouse_line where warehouse_id = :id").param("id", id).update();
        jdbc.sql("delete from inventory.warehouse_operation where warehouse_id = :id").param("id", id).update();
        for (Long l : lineIds) {
            jdbc.sql("insert into inventory.warehouse_line (warehouse_id, line_id) values (:w, :l)")
                    .param("w", id).param("l", l).update();
        }
        for (Long o : opIds) {
            jdbc.sql("insert into inventory.warehouse_operation (warehouse_id, operation_id) values (:w, :o)")
                    .param("w", id).param("o", o).update();
        }
    }

    private static String code(String code) {
        if (!StringUtils.hasText(code)) {
            throw new BusinessException("inventory.warehouse.codeRequired");
        }
        if (code.strip().length() > 64) {
            throw new BusinessException("inventory.warehouse.codeTooLong");
        }
        return code.strip();
    }

    private static List<Long> distinct(List<Long> ids) {
        if (ids == null) {
            return List.of();
        }
        Set<Long> set = new LinkedHashSet<>(ids);
        set.remove(null);
        return List.copyOf(set);
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
