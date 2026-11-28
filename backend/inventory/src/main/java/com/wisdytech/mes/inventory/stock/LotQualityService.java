package com.wisdytech.mes.inventory.stock;

import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.inventory.LotQualityControl;
import com.wisdytech.mes.inventory.StockPosting.DocRef;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link LotQualityControl} 的实现（2026-11-26）：锁住批次改质量状态，写审计日志。
 */
@Service
class LotQualityService implements LotQualityControl {

    private static final String ENTITY = "inventory.materialLot";

    private final JdbcClient jdbc;
    private final AuditLog audit;

    LotQualityService(JdbcClient jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Override
    @Transactional
    public LotQuality change(long lotId, LotQuality quality, DocRef ref, String remark) {
        Map<String, Object> lot = jdbc.sql("""
                        select lot_no, quality_status from inventory.material_lot where id = :id for update""")
                .param("id", lotId)
                .query((rs, i) -> Map.<String, Object>of("lotNo", rs.getString(1), "quality", rs.getString(2)))
                .optional()
                .orElseThrow(() -> BusinessException.notFound("inventory.lot.notFound", String.valueOf(lotId)));
        LotQuality before = LotQuality.valueOf((String) lot.get("quality"));
        if (before == quality) {
            return before;
        }
        jdbc.sql("update inventory.material_lot set quality_status = :q where id = :id")
                .param("q", quality.name()).param("id", lotId).update();
        Map<String, Object> detail = new HashMap<>();
        detail.put("action", "quality");
        detail.put("before", before.name());
        detail.put("after", quality.name());
        if (ref != null) {
            detail.put("refType", ref.type());
            detail.put("refCode", ref.code());
        }
        if (remark != null) {
            detail.put("remark", remark);
        }
        audit.record(ENTITY, lotId, AuditLog.UPDATE, (String) lot.get("lotNo"), detail);
        return before;
    }
}
