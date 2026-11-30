package com.wisdytech.mes.production;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 上料时间窗的公开查询接口（2026-11-29，追溯）：追溯的"时间线索"。原材料等连续消耗的投入不逐颗写投料记录，
 * 查询时按"同一台设备、加工时段 [进站, 出站] 和上料时间窗重叠"关联（架构文档 7.2 节）。
 */
public interface MaterialLoadHistory {

    /**
     * 这些设备在 (from, to) 期间挂过的上料记录（上料时间窗和这个区间有重叠的，只碰到端点不算），按上料时间排序。
     */
    List<LoadWindow> loadsOnEquipment(Collection<Long> equipmentIds, OffsetDateTime from, OffsetDateTime to);

    /** 某个批次号（任意物料）的全部上料记录，按上料时间排序。正查（召回）从原材料批次出发时用 */
    List<LoadWindow> loadsOfLot(String lotNo);

    /**
     * 一次上料：批次在上料点上的时间窗。
     *
     * @param equipmentIds 上料点服务的设备（公共上料点可以服务多台）
     * @param unloadedAt   下料时间；还在上料点上时为空
     * @param consumedQty  下料时结算的消耗量（基本单位）；还没下料时为空
     */
    record LoadWindow(long loadId, String pointCode, List<Long> equipmentIds, long lotId, String lotNo,
                      long materialId, BigDecimal loadedQty, BigDecimal consumedQty, String loadedBy,
                      OffsetDateTime loadedAt, OffsetDateTime unloadedAt) {

        /** 某个时刻是否在这个时间窗内（上料时刻算在内，下料时刻不算） */
        public boolean covers(OffsetDateTime t) {
            return !t.isBefore(loadedAt) && (unloadedAt == null || t.isBefore(unloadedAt));
        }
    }
}
