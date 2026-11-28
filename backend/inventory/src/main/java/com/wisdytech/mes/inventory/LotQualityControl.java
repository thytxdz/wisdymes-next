package com.wisdytech.mes.inventory;

/**
 * 批次质量状态的修改（2026-11-26，质量模块第 1 批）。批次表只由库存核心写，质量模块冻结、放行批次时调用这里。
 * 每次修改写一条审计日志（谁、为什么、哪张质量单据）。
 */
public interface LotQualityControl {

    /**
     * @param lotId   批次
     * @param quality 新状态
     * @param ref     质量单据（冻结单、处置单）
     * @param remark  原因
     * @return 改之前的状态
     */
    LotQuality change(long lotId, LotQuality quality, StockPosting.DocRef ref, String remark);
}
