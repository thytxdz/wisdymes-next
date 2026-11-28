package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 产品定义（ISA-95 Product Definition：BOM + 工艺流程）的公开查询接口。
 * 计划管理下达订单时用它按 BOM 层级拆工单、冻结 BOM 和工艺流程快照，不能直接查主数据的表。
 */
public interface ProductDefinitions {

    /**
     * 产品"当前使用"的标准 BOM：已启用、生效日期不晚于今天的版本里生效日期最晚的那个（2026-11-21 决策）。
     * 没有就返回空。
     */
    Optional<BomDefinition> currentBom(long materialId);

    /** 产品已启用的工艺流程版本（可以同时有多个），按版本号倒序 */
    List<RouteSummary> activeRoutes(long productId);

    /** 工艺流程的段和步骤；已删除的查不到 */
    Optional<RouteDefinition> route(long routeId);

    /**
     * @param baseQuantity 用量是"每多少个父项"（基本数量，单位是 baseUnit）
     */
    record BomDefinition(long id, long materialId, String revision, BigDecimal baseQuantity, String baseUnit,
                         List<BomLine> lines) {
    }

    /**
     * BOM 行。
     *
     * @param standardQuantity 标准用量 = 理论 ÷ (1 − 工艺损耗) ÷ (1 − 生产损耗)，理论用量没填时为空
     * @param materialType     物料类型：PRODUCT（半成品，可能有自己的 BOM）、PURCHASED、TOOLING_SPARE
     */
    record BomLine(int lineNo, Long operationId, String operationCode, long materialId, String materialCode,
                   String materialName, String materialType, BigDecimal quantity, String unit,
                   BigDecimal processLoss, BigDecimal operationalLoss, BigDecimal fixedLoss,
                   BigDecimal standardQuantity, boolean allowMix, List<BomAlternate> alternates) {
    }

    record BomAlternate(int priority, long materialId, String materialCode, BigDecimal quantity, String unit,
                        BigDecimal processLoss, BigDecimal operationalLoss, BigDecimal fixedLoss) {
    }

    record RouteSummary(long id, long productId, String revision, Map<String, String> names, DataStatus status) {
    }

    record RouteDefinition(long id, long productId, String revision, Map<String, String> names, DataStatus status,
                           List<RouteSegment> segments) {
    }

    /**
     * 工艺流程的一段（同一组产线上连续的工序）或一条 NG 分支。
     *
     * @param kind             SEGMENT 段、NG 分支
     * @param nextSegmentId    这段做完流到哪一段（合并段）
     * @param outputMaterialId 这段的产出物料（合并前的支线段才有）
     * @param lineIds          这段适用的产线
     */
    record RouteSegment(long id, String kind, int sortOrder, Long nextSegmentId, Long outputMaterialId,
                        List<Long> lineIds, List<RouteStep> steps) {
    }

    /**
     * @param yieldPercent  标准合格率（%）
     * @param wipUnit       在制品主单位
     * @param semiUnit      折算成本段半成品的单位；1 个 wipUnit = semiFactor 个 semiUnit
     * @param finishedUnit  折算成成品的单位；1 个 wipUnit = finishedFactor 个 finishedUnit
     * @param maxRefeeds    工序复投次数：同一个在制品返工回到这一步最多几次；为空表示没有设置（不限制）
     */
    record RouteStep(long operationId, String operationCode, Map<String, String> operationNames, int seq,
                     BigDecimal yieldPercent, String wipUnit, String semiUnit, BigDecimal semiFactor,
                     String finishedUnit, BigDecimal finishedFactor, Integer maxRefeeds) {
    }
}
