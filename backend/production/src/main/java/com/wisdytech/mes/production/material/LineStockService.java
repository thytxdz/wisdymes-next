package com.wisdytech.mes.production.material;

import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockPosting;
import com.wisdytech.mes.inventory.StockPosting.DocRef;
import com.wisdytech.mes.inventory.StockPosting.LotSpec;
import com.wisdytech.mes.inventory.StockPosting.Movement;
import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.inventory.Warehouses;
import com.wisdytech.mes.inventory.Warehouses.WarehouseView;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.production.material.MaterialDtos.ImportResult;
import com.wisdytech.mes.production.material.MaterialDtos.StockImportRow;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 线边库存的期初导入（2026-11-26）：从 Excel 粘贴，任何一行有错整批不导入，错误按行列出来。
 * 每行过账一笔"期初"（INIT）流水；同一批次导入两次会累加（期初只导一次，不做覆盖）。
 */
@Service
class LineStockService {

    private final Warehouses warehouses;
    private final MaterialCatalog materials;
    private final StockPosting posting;
    private final MessageSource messages;
    private final AuditLog audit;

    LineStockService(Warehouses warehouses, MaterialCatalog materials, StockPosting posting, MessageSource messages,
                     AuditLog audit) {
        this.warehouses = warehouses;
        this.materials = materials;
        this.posting = posting;
        this.messages = messages;
        this.audit = audit;
    }

    @Transactional
    ImportResult importRows(List<StockImportRow> rows) {
        List<String> errors = new ArrayList<>();
        List<Movement> movements = new ArrayList<>();
        Map<String, Optional<WarehouseView>> whCache = new HashMap<>();
        Map<String, Optional<MaterialInfo>> mCache = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            StockImportRow r = rows.get(i);
            int n = i + 1;
            String whCode = trim(r.warehouseCode());
            String materialCode = trim(r.materialCode());
            String lotNo = trim(r.lotNo());
            if (whCode == null || materialCode == null || lotNo == null || trim(r.quantity()) == null) {
                errors.add(error(n, "production.stockImport.missing"));
                continue;
            }
            Optional<WarehouseView> w = whCache.computeIfAbsent(whCode.toUpperCase(), k -> warehouses.findByCode(whCode));
            if (w.isEmpty() || w.get().kind() != WarehouseKind.LINE_SIDE || !w.get().status().isReferenceable()) {
                errors.add(error(n, "production.stockImport.warehouse", whCode));
                continue;
            }
            Optional<MaterialInfo> m = mCache.computeIfAbsent(materialCode, materials::findByCode);
            if (m.isEmpty() || !m.get().isReferenceable()) {
                errors.add(error(n, "production.stockImport.material", materialCode));
                continue;
            }
            if (lotNo.length() > 100) {
                errors.add(error(n, "production.stockImport.lotNo", lotNo));
                continue;
            }
            BigDecimal qty;
            try {
                qty = new BigDecimal(trim(r.quantity()).replace(",", ""));
            } catch (NumberFormatException e) {
                qty = null;
            }
            if (qty == null || qty.signum() <= 0) {
                errors.add(error(n, "production.stockImport.quantity", r.quantity()));
                continue;
            }
            LocalDate expiry = null;
            if (trim(r.expiryDate()) != null) {
                try {
                    expiry = LocalDate.parse(trim(r.expiryDate()).replace('/', '-'));
                } catch (DateTimeParseException e) {
                    errors.add(error(n, "production.stockImport.date", r.expiryDate()));
                    continue;
                }
            }
            String supplierLot = trim(r.supplierLot());
            if (supplierLot != null && supplierLot.length() > 100) {
                errors.add(error(n, "production.stockImport.lotNo", supplierLot));
                continue;
            }
            movements.add(new Movement(MovementType.INIT, w.get().id(), null,
                    new LotSpec(m.get().id(), lotNo, supplierLot, null, expiry), qty,
                    new DocRef("INIT_IMPORT", null, null, null), null, null));
        }
        if (!errors.isEmpty()) {
            return new ImportResult(0, 0, errors);
        }
        posting.post(movements);
        audit.record("production.lineStock", 0L, AuditLog.IMPORT, "INIT", Map.of("rows", rows.size()));
        return new ImportResult(movements.size(), 0, List.of());
    }

    private String error(int row, String code, Object... args) {
        String reason = messages.getMessage(code, args, code, LocaleContextHolder.getLocale());
        return messages.getMessage("production.stockImport.row", new Object[] {row, reason}, "#" + row + " " + reason,
                LocaleContextHolder.getLocale());
    }

    private static String trim(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
