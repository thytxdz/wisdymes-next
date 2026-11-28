package com.wisdytech.mes.inventory.stock;

import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockPosting;
import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 过账和查询（2026-11-26）：见 {@link StockPosting}。
 * <p>
 * 并发：过账时先锁住库存行（没有就先插入一行 0），再算结存，所以两个人同时扣同一个批次也不会扣成负数。
 */
@Service
class StockService implements StockPosting, StockQueries {

    private final JdbcClient jdbc;
    private final MaterialCatalog materials;

    StockService(JdbcClient jdbc, MaterialCatalog materials) {
        this.jdbc = jdbc;
        this.materials = materials;
    }

    private record WarehouseRow(long id, String code, WarehouseKind kind, DataStatus status) {
    }

    private record LotRow(long id, long materialId, String lotNo) {
    }

    // ---------- 过账 ----------

    @Override
    @Transactional
    public List<Posted> post(List<Movement> movements) {
        String user = CurrentUser.username();
        Map<Long, WarehouseRow> warehouses = new HashMap<>();
        Map<Long, MaterialInfo> materialCache = new HashMap<>();
        List<Posted> result = new ArrayList<>();
        for (Movement m : movements) {
            if (m.qtyDelta() == null || m.qtyDelta().signum() == 0) {
                throw new BusinessException("inventory.stock.zeroQuantity");
            }
            WarehouseRow w = warehouses.computeIfAbsent(m.warehouseId(), this::warehouse);
            boolean inflow = m.qtyDelta().signum() > 0;
            if (w.status() == DataStatus.DRAFT || inflow && w.status() != DataStatus.ACTIVE) {
                throw new BusinessException("inventory.stock.warehouseNotActive", w.code());
            }
            LotRow lot = m.lotId() != null ? lot(m.lotId()) : findOrCreateLot(m.lot(), materialCache, user);
            if (inflow) {
                MaterialInfo material = materialCache.computeIfAbsent(lot.materialId(), this::material);
                if (!material.isReferenceable()) {
                    throw new BusinessException("inventory.stock.materialNotActive", material.code());
                }
            }
            jdbc.sql("""
                            insert into inventory.stock (warehouse_id, lot_id, material_id, qty, updated_at)
                            values (:w, :l, :m, 0, now()) on conflict (warehouse_id, lot_id) do nothing""")
                    .param("w", w.id()).param("l", lot.id()).param("m", lot.materialId()).update();
            BigDecimal current = jdbc.sql("""
                            select qty from inventory.stock where warehouse_id = :w and lot_id = :l for update""")
                    .param("w", w.id()).param("l", lot.id()).query(BigDecimal.class).single();
            BigDecimal after = current.add(m.qtyDelta());
            if (after.signum() < 0) {
                throw new BusinessException("inventory.insufficient", w.code(), lot.lotNo(),
                        current.stripTrailingZeros().toPlainString(),
                        m.qtyDelta().negate().stripTrailingZeros().toPlainString());
            }
            jdbc.sql("update inventory.stock set qty = :q, updated_at = now() where warehouse_id = :w and lot_id = :l")
                    .param("q", after).param("w", w.id()).param("l", lot.id()).update();
            DocRef ref = m.ref() == null ? new DocRef(null, null, null, null) : m.ref();
            long movementId = jdbc.sql("""
                            insert into inventory.stock_movement (movement_type, warehouse_id, lot_id, material_id,
                                qty_delta, qty_after, ref_doc_type, ref_doc_id, ref_doc_code, ref_line_id, reason_code,
                                remark, created_by, created_at)
                            values (:t, :w, :l, :m, :d, :a, :rt, :rid, :rc, :rl, :reason, :remark, :u, now())
                            returning id""")
                    .param("t", m.type().name()).param("w", w.id()).param("l", lot.id()).param("m", lot.materialId())
                    .param("d", m.qtyDelta()).param("a", after).param("rt", ref.type()).param("rid", ref.id())
                    .param("rc", ref.code()).param("rl", ref.lineId()).param("reason", text(m.reasonCode()))
                    .param("remark", text(m.remark())).param("u", user)
                    .query(Long.class).single();
            result.add(new Posted(movementId, w.id(), lot.id(), lot.lotNo(), after));
        }
        return result;
    }

    private WarehouseRow warehouse(long id) {
        return jdbc.sql("select id, code, kind, status from inventory.warehouse where id = :id and not deleted")
                .param("id", id)
                .query((rs, i) -> new WarehouseRow(rs.getLong(1), rs.getString(2),
                        WarehouseKind.valueOf(rs.getString(3)), DataStatus.valueOf(rs.getString(4))))
                .optional()
                .orElseThrow(() -> BusinessException.notFound("inventory.warehouse.notFound", String.valueOf(id)));
    }

    private LotRow lot(long id) {
        return jdbc.sql("select id, material_id, lot_no from inventory.material_lot where id = :id")
                .param("id", id).query((rs, i) -> new LotRow(rs.getLong(1), rs.getLong(2), rs.getString(3)))
                .optional()
                .orElseThrow(() -> BusinessException.notFound("inventory.lot.notFound", String.valueOf(id)));
    }

    private MaterialInfo material(long id) {
        return materials.findById(id)
                .orElseThrow(() -> BusinessException.notFound("inventory.stock.materialNotFound", String.valueOf(id)));
    }

    private LotRow findOrCreateLot(LotSpec spec, Map<Long, MaterialInfo> cache, String user) {
        if (spec == null || !StringUtils.hasText(spec.lotNo())) {
            throw new BusinessException("inventory.lot.lotNoRequired");
        }
        String lotNo = spec.lotNo().strip();
        if (lotNo.length() > 100) {
            throw new BusinessException("inventory.lot.lotNoTooLong", lotNo);
        }
        MaterialInfo material = cache.computeIfAbsent(spec.materialId(), this::material);
        jdbc.sql("""
                        insert into inventory.material_lot (material_id, lot_no, supplier_lot, mfg_date, expiry_date,
                            created_by, created_at, updated_by, updated_at)
                        values (:m, :n, :sl, :mfg, :exp, :u, now(), :u, now())
                        on conflict (material_id, lot_no) do update set
                            supplier_lot = coalesce(inventory.material_lot.supplier_lot, excluded.supplier_lot),
                            mfg_date = coalesce(inventory.material_lot.mfg_date, excluded.mfg_date),
                            expiry_date = coalesce(inventory.material_lot.expiry_date, excluded.expiry_date)""")
                .param("m", material.id()).param("n", lotNo).param("sl", text(spec.supplierLot()))
                .param("mfg", spec.mfgDate()).param("exp", spec.expiryDate()).param("u", user).update();
        return jdbc.sql("select id, material_id, lot_no from inventory.material_lot where material_id = :m and lot_no = :n")
                .param("m", material.id()).param("n", lotNo)
                .query((rs, i) -> new LotRow(rs.getLong(1), rs.getLong(2), rs.getString(3))).single();
    }

    // ---------- 查询 ----------

    private static final String STOCK_SELECT = """
            select s.warehouse_id, w.code, w.name, s.lot_id, l.lot_no, s.material_id, l.supplier_lot, l.mfg_date,
                l.expiry_date, l.quality_status, s.qty, s.updated_at
            from inventory.stock s
            join inventory.warehouse w on w.id = s.warehouse_id
            join inventory.material_lot l on l.id = s.lot_id""";

    private record RawStock(long warehouseId, String warehouseCode, String warehouseName, long lotId, String lotNo,
                            long materialId, String supplierLot, LocalDate mfgDate, LocalDate expiryDate,
                            LotQuality quality, BigDecimal qty, OffsetDateTime updatedAt) {
    }

    private static RawStock raw(ResultSet rs, int i) throws SQLException {
        return new RawStock(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5),
                rs.getLong(6), rs.getString(7), rs.getObject(8, LocalDate.class), rs.getObject(9, LocalDate.class),
                LotQuality.valueOf(rs.getString(10)), rs.getBigDecimal(11), rs.getObject(12, OffsetDateTime.class));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<StockRow> search(StockSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        StringBuilder where = new StringBuilder(" where not w.deleted");
        Map<String, Object> params = new HashMap<>();
        if (s.kind() != null) {
            where.append(" and w.kind = :kind");
            params.put("kind", s.kind().name());
        }
        if (s.warehouseId() != null) {
            where.append(" and s.warehouse_id = :wid");
            params.put("wid", s.warehouseId());
        }
        if (!Boolean.TRUE.equals(s.includeZero())) {
            where.append(" and s.qty > 0");
        }
        if (StringUtils.hasText(s.keyword())) {
            String k = "%" + s.keyword().strip().toUpperCase() + "%";
            List<Long> materialIds = materials.searchActive(s.keyword().strip(), null, 200).stream()
                    .map(MaterialInfo::id).toList();
            where.append(" and (upper(l.lot_no) like :k or upper(coalesce(l.supplier_lot, '')) like :k");
            if (!materialIds.isEmpty()) {
                where.append(" or s.material_id in (:mids)");
                params.put("mids", materialIds);
            }
            where.append(")");
            params.put("k", k);
        }
        long total = jdbc.sql("select count(*) from inventory.stock s join inventory.warehouse w on w.id = s.warehouse_id"
                        + " join inventory.material_lot l on l.id = s.lot_id" + where)
                .params(params).query(Long.class).single();
        List<RawStock> rows = jdbc.sql(STOCK_SELECT + where + " order by w.code, l.lot_no limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(StockService::raw).list();
        return new PageResult<>(withMaterials(rows), total, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StockRow> find(long warehouseId, long lotId) {
        return jdbc.sql(STOCK_SELECT + " where s.warehouse_id = :w and s.lot_id = :l")
                .param("w", warehouseId).param("l", lotId).query(StockService::raw).optional()
                .map(r -> withMaterials(List.of(r)).getFirst());
    }

    @Override
    @Transactional(readOnly = true)
    public List<StockRow> stockOfLot(long lotId) {
        List<RawStock> rows = jdbc.sql(STOCK_SELECT + " where s.lot_id = :l and s.qty > 0 order by s.warehouse_id")
                .param("l", lotId).query(StockService::raw).list();
        return withMaterials(rows);
    }

    private List<StockRow> withMaterials(List<RawStock> rows) {
        Map<Long, Optional<MaterialInfo>> cache = new HashMap<>();
        return rows.stream().map(r -> {
            Optional<MaterialInfo> m = cache.computeIfAbsent(r.materialId(), materials::findById);
            return new StockRow(r.warehouseId(), r.warehouseCode(), r.warehouseName(), r.lotId(), r.lotNo(),
                    r.materialId(), m.map(MaterialInfo::code).orElse(null), m.map(MaterialInfo::name).orElse(null),
                    m.map(MaterialInfo::unit).orElse(null), r.supplierLot(), r.mfgDate(), r.expiryDate(), r.quality(),
                    r.qty(), r.updatedAt());
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<LotInfo> lots(Collection<Long> lotIds) {
        if (lotIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select id, material_id, lot_no, supplier_lot, mfg_date, expiry_date, quality_status
                        from inventory.material_lot where id in (:ids)""")
                .param("ids", lotIds)
                .query((rs, i) -> new LotInfo(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class),
                        LotQuality.valueOf(rs.getString(7))))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<LotInfo> lotsByNo(String lotNo) {
        if (!StringUtils.hasText(lotNo)) {
            return List.of();
        }
        return jdbc.sql("""
                        select id, material_id, lot_no, supplier_lot, mfg_date, expiry_date, quality_status
                        from inventory.material_lot where upper(lot_no) = upper(:n) order by material_id""")
                .param("n", lotNo.strip())
                .query((rs, i) -> new LotInfo(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class),
                        LotQuality.valueOf(rs.getString(7))))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MovementRow> movements(long lotId, Long warehouseId) {
        return jdbc.sql("""
                        select m.id, m.movement_type, m.warehouse_id, w.code, m.lot_id, l.lot_no, m.qty_delta,
                            m.qty_after, m.ref_doc_type, m.ref_doc_code, m.reason_code, m.remark, m.created_by,
                            m.created_at
                        from inventory.stock_movement m
                        join inventory.warehouse w on w.id = m.warehouse_id
                        join inventory.material_lot l on l.id = m.lot_id
                        where m.lot_id = :l and (cast(:w as bigint) is null or m.warehouse_id = :w)
                        order by m.created_at desc, m.id desc limit 500""")
                .param("l", lotId).param("w", warehouseId)
                .query((rs, i) -> new MovementRow(rs.getLong(1), MovementType.valueOf(rs.getString(2)), rs.getLong(3),
                        rs.getString(4), rs.getLong(5), rs.getString(6), rs.getBigDecimal(7), rs.getBigDecimal(8),
                        rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13),
                        rs.getObject(14, OffsetDateTime.class)))
                .list();
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
