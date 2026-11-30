package com.wisdytech.mes.production.feeding;

import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.StockQueries.LotInfo;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.platform.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 原材料批次履历（2026-11-29，追溯的投料信息里点原材料批次打开）：批次信息、IQC 记录、出入库流水、投料（上料）记录。
 * IQC 等质量模块的来料检验做好以后接上；仓库收货等 WMS 做好以后出现在出入库流水里。
 */
@RestController
@RequestMapping("/api/production/lot-history")
@PreAuthorize("hasAnyAuthority('execution.trace.read', 'production.feeding.read')")
class LotHistoryController {

    private final StockQueries stock;
    private final MaterialCatalog materials;
    private final EquipmentDirectory equipment;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    LotHistoryController(StockQueries stock, MaterialCatalog materials, EquipmentDirectory equipment, JdbcClient jdbc,
                         JsonMapper json) {
        this.stock = stock;
        this.materials = materials;
        this.equipment = equipment;
        this.jdbc = jdbc;
        this.json = json;
    }

    @GetMapping("/{lotId}")
    LotHistory history(@PathVariable long lotId) {
        LotInfo lot = stock.lots(List.of(lotId)).stream().findFirst()
                .orElseThrow(() -> BusinessException.notFound("production.lotHistory.notFound"));
        Optional<MaterialInfo> m = materials.findById(lot.materialId());
        List<LotMovement> movements = stock.movements(lotId, null).stream()
                .map(r -> new LotMovement(r.type(), r.warehouseCode(), r.qtyDelta(), r.qtyAfter(), r.refDocType(),
                        r.refDocCode(), r.reasonCode(), r.createdBy(), r.createdAt()))
                .toList();
        List<Object[]> rows = jdbc.sql("""
                        select point_code, equipment_ids::text, loaded_qty, consumed_qty, remaining_qty, batch_code,
                               status, loaded_by, loaded_at, unloaded_by, unloaded_at
                          from production.material_load where lot_id = :lot order by loaded_at""")
                .param("lot", lotId)
                .query((rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getString(6), rs.getString(7), rs.getString(8),
                        rs.getObject(9, OffsetDateTime.class), rs.getString(10), rs.getObject(11, OffsetDateTime.class)})
                .list();
        Set<Long> eqIds = new HashSet<>();
        List<List<Long>> eqPerRow = new ArrayList<>();
        for (Object[] r : rows) {
            List<Long> ids = new ArrayList<>();
            json.readTree((String) r[1]).forEach(n -> ids.add(n.asLong()));
            eqIds.addAll(ids);
            eqPerRow.add(ids);
        }
        Map<Long, String> codes = eqIds.isEmpty() ? Map.of() : equipment.findByIds(eqIds).stream()
                .collect(Collectors.toMap(EquipmentPlacement::id, EquipmentPlacement::code));
        List<LotLoad> loadList = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Object[] r = rows.get(i);
            loadList.add(new LotLoad((String) r[0], eqPerRow.get(i).stream().map(codes::get)
                    .filter(java.util.Objects::nonNull).collect(Collectors.joining(",")),
                    (BigDecimal) r[2], (BigDecimal) r[3], (BigDecimal) r[4], (String) r[5], (String) r[6],
                    (String) r[7], (OffsetDateTime) r[8], (String) r[9], (OffsetDateTime) r[10]));
        }
        return new LotHistory(String.valueOf(lot.id()), lot.lotNo(), m.map(MaterialInfo::code).orElse(null),
                m.map(MaterialInfo::name).orElse(null), m.map(MaterialInfo::unit).orElse(null), lot.supplierLot(),
                lot.mfgDate(), lot.expiryDate(), lot.quality(), List.of(), movements, loadList);
    }

    /**
     * @param iqc 来料检验记录（质量模块的检验功能还没做，现在总是空）
     */
    record LotHistory(String lotId, String lotNo, String materialCode, String materialName, String unit,
                      String supplierLot, LocalDate mfgDate, LocalDate expiryDate, LotQuality quality,
                      List<LotInspection> iqc, List<LotMovement> movements, List<LotLoad> loads) {
    }

    record LotInspection(String code, String result, String inspectedBy, OffsetDateTime inspectedAt) {
    }

    record LotMovement(MovementType type, String warehouseCode, BigDecimal qtyDelta, BigDecimal qtyAfter,
                       String refDocType, String refDocCode, String reasonCode, String createdBy,
                       OffsetDateTime createdAt) {
    }

    record LotLoad(String pointCode, String equipmentCodes, BigDecimal loadedQty, BigDecimal consumedQty,
                   BigDecimal remainingQty, String batchCode, String status, String loadedBy, OffsetDateTime loadedAt,
                   String unloadedBy, OffsetDateTime unloadedAt) {
    }
}
