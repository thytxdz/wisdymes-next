package com.wisdytech.mes.execution;

import com.wisdytech.mes.platform.PageResult;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 在制品处置端口（2026-11-26，质量模块第 1 批）：质量模块查询在制品、执行不良品处置。
 * execution 的表只由 execution 模块写（第 5.2 节），质量模块只能通过这个接口改在制品；
 * {@link #apply} 加入调用方的事务，处置单和在制品状态一起提交或一起回滚。
 */
public interface UnitDispositions {

    /** 按条码找在制品（不区分大小写以外的差异，条码原样匹配） */
    Optional<UnitInfo> find(String code);

    /** 按条码批量找，找不到的不返回 */
    List<UnitInfo> findAll(Collection<String> codes);

    /** 按 ID 批量找 */
    List<UnitInfo> findByIds(Collection<Long> ids);

    /** 出站 NG、等处置的在制品 */
    PageResult<UnitInfo> ngUnits(NgSearch search);

    /** 在这台设备上、这段时间里进过站的在制品（冻结时按"设备 + 时间段"圈定），最多 limit 个 */
    List<UnitInfo> passedAt(long equipmentId, OffsetDateTime from, OffsetDateTime to, int limit);

    /** 返工可以回到的步骤：同一段里不晚于当前步骤的，带复投次数和已经复投的次数 */
    List<StepOption> reworkTargets(String code);

    /**
     * 执行处置（加入调用方的事务）。规则：
     * <ul>
     *   <li>REWORK 返工：等处置或等下一道的在制品，回到同一段里不晚于当前的某一步（{@code targetStepId}），
     *       不能超过那一步的工序复投次数；</li>
     *   <li>RETEST 复测：回到当前这一步重做，同样受复投次数限制；</li>
     *   <li>CONCESSION 让步放行：只有等处置的在制品，继续走流程的下一步（没有下一步就是做完了）；</li>
     *   <li>SCRAP 报废：等处置或等下一道的在制品，状态改为已报废，不能再进站。</li>
     * </ul>
     * 不符合规则时抛 {@code BusinessException}。
     */
    UnitInfo apply(String code, Action action, Long targetStepId);

    enum Action { REWORK, RETEST, CONCESSION, SCRAP }

    /**
     * @param state      WAITING / IN_PROCESS / HOLD_NG / DONE / SCRAPPED
     * @param stepId     工单流程快照的步骤：进站中是正在做的，其他状态是最后做过的
     * @param lastResult 最后一次过站的结果（OK / NG），还没出站时为空
     */
    @Schema(name = "ExecutionUnitInfo")
    record UnitInfo(long id, String code, String state, long materialId, long batchId, long workOrderId, long stepId,
                    long operationId, String operationCode, Long equipmentId, String lastResult, String lastNgCode,
                    OffsetDateTime lastTime, OffsetDateTime updatedAt) {
    }

    /**
     * @param keyword 条码
     */
    @Schema(name = "ExecutionNgSearch")
    record NgSearch(Long operationId, Long batchId, String keyword, Integer page, Integer size) {
    }

    /**
     * @param maxRefeeds 工序复投次数，为空表示不限制
     * @param refeeds    这个在制品已经在这一步复投过几次
     */
    @Schema(name = "ExecutionStepOption")
    record StepOption(long stepId, int seq, long operationId, String operationCode, Integer maxRefeeds, int refeeds,
                      boolean current) {
    }
}
