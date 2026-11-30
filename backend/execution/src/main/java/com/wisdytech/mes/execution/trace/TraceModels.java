package com.wisdytech.mes.execution.trace;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 产品全流程追溯的返回结构（2026-11-29，验证版）。ID 一律用字符串（前端 JavaScript 放不下 19 位整数）。
 */
public final class TraceModels {

    private TraceModels() {
    }

    /** 关系的确定程度：CONFIRMED 确定、POSSIBLE 可能（换卷边界）、TRANSITION 过渡（浆料换批） */
    public enum Certainty { CONFIRMED, POSSIBLE, TRANSITION }

    /**
     * 一次追溯的结果。
     *
     * @param queryKind UNIT 在制品（电芯、卷芯、极卷、浆料……）、LOT 原材料批次
     * @param routes    涉及的工单流程（按开工先后），每个流程一行步骤
     * @param steps     每个步骤的统计
     * @param wips      过站记录（一个在制品在一个步骤的一次过站一行）
     * @param recall    下游影响范围（正查、召回时看）；没有下游时为空
     */
    public record TraceResult(boolean found, String queryCode, String queryKind, String productCode,
                              String productName, int unitCount, boolean truncated, int upCount, int downCount,
                              List<TraceRoute> routes, List<TraceStep> steps, List<TraceWip> wips,
                              RecallSummary recall, List<TraceLotUse> lotUses) {

        static TraceResult notFound(String code) {
            return new TraceResult(false, code, null, null, null, 0, false, 0, 0, List.of(), List.of(), List.of(),
                    null, List.of());
        }
    }

    /** 一个工单的流程：步骤按顺序 */
    public record TraceRoute(String workOrderId, String workOrderCode, String materialCode, String materialName,
                             List<String> stepIds) {
    }

    /**
     * 流程上的一个步骤（工序）。
     *
     * @param status    query 被查询的在制品经过的、done 关联的在制品经过的、pending 还没有关联的在制品做到
     * @param outQty    产出数量合计（OK 的）
     * @param marking   这一步的在制品上有缺陷标记
     */
    public record TraceStep(String stepId, String workOrderId, String operationId, String operationCode,
                            Map<String, String> operationNames, String status, int wipCount, int okCount,
                            int ngCount, BigDecimal outQty, String uom, List<String> lineNames, boolean marking) {
    }

    /**
     * 一条过站记录。
     *
     * @param relation  self 被查询的、up 上游来源、down 下游去向
     * @param certainty 和被查询对象的关系有多确定（路径上最弱的一环；同一个在制品有多条路径时取最确定的）
     * @param unitState 在制品现在的状态
     */
    public record TraceWip(String passId, OffsetDateTime inTime, String unitId, String code, String stepId,
                           String operationCode, String relation, Certainty certainty, String unitState,
                           String result, String ngCode, BigDecimal outQty, String uom, String equipmentCode,
                           OffsetDateTime outTime, boolean marking) {
    }

    /**
     * 下游影响范围：最下游的在制品（没有再变成别的东西的），按确定程度和状态统计。
     */
    public record RecallSummary(int confirmed, int possible, int transition, int inProcess, int finished,
                                int scrapped, Map<String, Integer> byOperation) {
    }

    /** 原材料批次的一次上料（正查原材料批次时显示） */
    public record TraceLotUse(String pointCode, String equipmentCodes, String materialCode, String materialName,
                              BigDecimal loadedQty, BigDecimal consumedQty, String unit, OffsetDateTime loadedAt,
                              OffsetDateTime unloadedAt) {
    }

    // ---------- 节点详情 ----------

    /**
     * 一条过站记录的详情（人、机、料、测）。
     *
     * @param inputs  投入：在制品（谱系边）和原材料（上料时间窗）
     * @param productChars 产品特性（按产品采集的，带工艺标准的上下限和判定）
     * @param processChars 过程特性里按产品采集的（每件一个值，例如焊接压力）
     * @param sampled      按时间采样的特性（曲线），只列出有哪些，值以后从时序数据查
     * @param marks   这个在制品上的缺陷标记（贴标）
     */
    public record PassDetail(TraceWip wip, String workOrderCode, String batchCode, String productionDay,
                             String shiftCode, String operatorName, String lineName, List<TraceInput> inputs,
                             List<TraceChar> productChars, List<TraceChar> processChars, List<TraceChar> sampled,
                             TraceEnv env, TraceSnapshot snapshot, List<TraceMark> marks, List<TraceChild> outputs) {
    }

    /**
     * 一个特性（按工序参数定义分类：产品特性 / 过程特性）。
     *
     * @param value  设备上报的值；按时间采样的特性（曲线）为空，以后从时序数据查
     * @param judge  OK / NG（有上下限且是数字时才判定）；为空表示不判定
     * @param defined 是不是工序参数里定义过的（没定义的原样显示，提醒补主数据）
     */
    public record TraceChar(String code, Map<String, String> names, String unit, String value, BigDecimal lower,
                            BigDecimal target, BigDecimal upper, String judge, boolean special, String collectMode,
                            boolean defined) {
    }

    /** 环境区（"环"）：区的控制范围。测点数据在时序数据里，以后补 */
    public record TraceEnv(String zoneCode, String zoneName, BigDecimal temperatureMin, BigDecimal temperatureMax,
                           BigDecimal humidityMin, BigDecimal humidityMax, BigDecimal dewPointMin,
                           BigDecimal dewPointMax, BigDecimal particleMax) {
    }

    /**
     * 工艺快照（"法"）：工单下达时冻结的工艺流程、BOM 版本，以及这道工序的工艺标准和配方。
     *
     * @param versionAtPass 工艺标准、配方取的是不是过站时记下的工单快照版本；false 表示过站时还没记版本（以前的过站），
     *                      显示的是主数据现在生效的版本
     * @param specRevision  过站时工单工艺快照的版本号
     * @param specActive    这个版本现在是否还生效（升过版的就不生效了）
     */
    public record TraceSnapshot(String workOrderCode, String routeRevision, String bomRevision,
                                String standardRevision, String standardEffective, List<TraceRecipe> recipes,
                                boolean versionAtPass, Integer specRevision, boolean specActive, String specReason,
                                String specBy, OffsetDateTime specAt) {
    }

    public record TraceRecipe(String recipeType, String revision, String effectiveDate, String equipmentRecipeCode,
                              String equipmentModelCode, List<TraceChar> settings) {
    }

    /**
     * 一项投入。
     *
     * @param kind      WIP 在制品（前工序的在制品、半成品，在当前流程图上定位，不再下探）、MATERIAL 原材料批次（点开看批次履历）
     * @param lotId     原材料批次 ID（库存核心的批次），在制品为空
     * @param relation  谱系关系（CONSUME、SPLIT、MERGE、RENAME），原材料为空
     */
    public record TraceInput(String kind, String code, String lotId, String materialCode, String materialName,
                             String relation,
                             Certainty certainty, BigDecimal qty, String uom, String sourceOperation,
                             String pointCode, OffsetDateTime from, OffsetDateTime to) {
    }

    /** 这个在制品变成了哪些下游在制品 */
    public record TraceChild(String code, String relation, Certainty certainty, String operationCode,
                             OffsetDateTime at) {
    }

    /**
     * 缺陷标记。
     *
     * @param removedAt 被剔除的时间；为空表示还没剔除（还在卷上往下流）
     */
    public record TraceMark(String defectCode, String operationCode, String equipmentCode, BigDecimal positionM,
                            BigDecimal lengthMm, OffsetDateTime markedAt, OffsetDateTime removedAt,
                            String removedOperationCode, String removedUnitCode, BigDecimal wasteQty,
                            String wasteUom) {
    }
}
