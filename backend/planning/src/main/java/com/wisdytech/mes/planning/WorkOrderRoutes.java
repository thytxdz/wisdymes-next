package com.wisdytech.mes.planning;

import java.util.List;
import java.util.Optional;

/**
 * 工单的工艺流程快照（下达时冻结）的公开查询接口（2026-11-25）：EIP 进出站时按它判断在制品下一道该做哪道工序。
 * 快照下达后不再改，调用方可以长期缓存。
 */
public interface WorkOrderRoutes {

    /** 工单的流程快照；工单不存在或已删除时为空 */
    Optional<WorkOrderRoute> route(long workOrderId);

    /**
     * @param materialId    工单生产的物料（在制品的物料）
     * @param routeRevision 下达时冻结的工艺流程版本（2026-11-29 加，追溯的工艺快照用）
     * @param bomRevision   下达时冻结的 BOM 版本（同上）
     * @param steps         全部步骤，按段号、步骤顺序排好
     */
    record WorkOrderRoute(long workOrderId, String code, long materialId, String routeRevision, String bomRevision,
                          List<RouteStep> steps) {
    }

    /**
     * 一个步骤。
     *
     * @param segmentKind   SEGMENT 正常段、NG 不良处理段
     * @param nextSegmentId 这一段做完后进入的段（为空表示本工单到此结束）
     * @param lineIds       这一段适用的产线，空表示不限
     * @param maxRefeeds    工序复投次数（返工回到这一步最多几次）；为空表示不限制（2026-11-26 加，之前下达的工单为空）
     */
    record RouteStep(long id, long workOrderId, long segmentId, String segmentKind, int segmentNo,
                     Long nextSegmentId, int seq, long operationId, String operationCode, List<Long> lineIds,
                     Integer maxRefeeds) {
    }
}
