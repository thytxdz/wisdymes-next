package com.wisdytech.mes.planning;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工单工艺快照（工艺标准的上下限 + 配方的设备设定）的公开接口（2026-11-29）。
 * 工单下达时复制成 v1；生产中变更就升版，新版立即生效、旧版失效。过站时记下当时的版本号，追溯按它还原工艺。
 */
public interface WorkOrderSpecs {

    /**
     * 工单现在生效的版本号。工单还没有快照时（2026-11-29 以前下达的）先从主数据复制出 v1 再返回；
     * 工单不存在时返回 0。
     */
    int currentRevision(long workOrderId);

    /** 工单某个版本在某道工序的快照；版本不存在时为空 */
    Optional<SpecSnapshot> snapshot(long workOrderId, int revision, long operationId);

    /**
     * 一个版本在一道工序上的快照。
     *
     * @param active         这个版本现在是不是生效的
     * @param reason         升版原因（v1 为空）
     * @param limits         工艺标准：产品特性的上下限
     * @param settings       配方：设备设定
     */
    record SpecSnapshot(long workOrderId, int revision, boolean active, String standardRevision, String reason,
                        String createdBy, OffsetDateTime createdAt, List<SpecItem> limits, List<SpecItem> settings) {
    }

    /**
     * 快照里的一项。
     *
     * @param recipeType 配方类型（PARAMETER、MIXING、FORMATION），工艺标准的项为空
     */
    record SpecItem(String id, long paramId, String paramCode, Map<String, String> names, String unit,
                    BigDecimal lower, BigDecimal target, BigDecimal upper, String targetText, String recipeType,
                    String recipeRevision, String equipmentModelCode, String equipmentRecipeCode) {
    }
}
