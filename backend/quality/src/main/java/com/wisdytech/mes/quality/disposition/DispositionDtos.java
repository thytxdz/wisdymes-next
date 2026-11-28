package com.wisdytech.mes.quality.disposition;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 不良品处置（2026-11-26，质量第 1 批）的入参和出参。
 */
public final class DispositionDtos {

    private DispositionDtos() {
    }

    public enum TargetType { UNIT, MATERIAL_LOT }

    /** 在制品：返工、复测、让步放行、报废；物料批次：让步接收（CONCESSION）、报废 */
    public enum Action { REWORK, RETEST, CONCESSION, SCRAP }

    /**
     * @param keyword 处置单号或对象条码 / 批次号
     */
    @Schema(name = "DispositionSearch")
    public record DispositionSearch(TargetType targetType, Action action, String keyword, Integer page,
                                    Integer size) {
    }

    /**
     * 一次处置：同一种方式处置多个对象，提交即生效；任何一个对象不符合规则，整单不生效。
     *
     * @param unitCodes         在制品条码（targetType = UNIT）
     * @param lotIds            物料批次（targetType = MATERIAL_LOT）
     * @param targetOperationId 返工回到哪道工序（每个在制品按自己工单的流程找到这道工序的步骤）
     * @param reasonCode        处置原因（字典 quality.dispositionReason），让步和报废必填
     * @param holdId            从冻结单转过来时的冻结单
     */
    @Schema(name = "DispositionCreateRequest")
    public record CreateDisposition(@NotNull TargetType targetType, @NotNull Action action,
                                    @Size(max = 2000) List<String> unitCodes, @Size(max = 200) List<Long> lotIds,
                                    Long targetOperationId, @Size(max = 64) String reasonCode,
                                    @Size(max = 1000) String remark, Long holdId) {
    }

    @Schema(name = "DispositionView")
    public record DispositionView(long id, String code, TargetType targetType, Action action, String reasonCode,
                                  String reasonLabel, String remark, Long holdId, String holdCode, int itemCount,
                                  String createdBy, OffsetDateTime createdAt) {
    }

    @Schema(name = "DispositionItemView")
    public record DispositionItemView(long id, long targetId, String targetCode, String materialCode,
                                      String materialName, String batchCode, String operationCode,
                                      String stateBefore, String stateAfter, String ngCode,
                                      String targetOperationCode, BigDecimal scrapQty) {
    }

    @Schema(name = "DispositionDetail")
    public record DispositionDetail(DispositionView disposition, List<DispositionItemView> items) {
    }

    /**
     * 待处置或要处置的在制品（带批次、物料，方便页面显示）。
     *
     * @param state     WAITING / IN_PROCESS / HOLD_NG / DONE / SCRAPPED
     * @param held      是否被冻结单冻着
     * @param actions   现在可以用的处置方式
     */
    @Schema(name = "DispositionUnit")
    public record UnitRow(long id, String code, String state, String materialCode, String materialName,
                          String batchCode, String operationCode, String lastResult, String ngCode,
                          OffsetDateTime lastTime, boolean held, List<Action> actions) {
    }

    @Schema(name = "DispositionUnitSearch")
    public record UnitSearch(Long operationId, Long batchId, String keyword, Integer page, Integer size) {
    }

    /** 返工可以回到的工序（同一段里不晚于当前工序），带复投次数 */
    @Schema(name = "DispositionReworkTarget")
    public record ReworkTarget(long operationId, String operationCode, int seq, Integer maxRefeeds, int refeeds,
                               boolean current) {
    }
}
