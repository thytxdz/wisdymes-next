package com.wisdytech.mes.planning;

import java.math.BigDecimal;
import java.util.List;

/**
 * 计划模块向下游要的信息（端口）：生产执行、仓储等模块实现它，计划模块在撤回、完工时问一遍所有实现。
 * 还没有实现方时，计划模块认为"没有任何生产和领料记录、完成数为 0"。
 * <p>
 * 返回的说明是给人看的文字（实现方按当前语言翻译好），例如"批次 B01 还有 120 个在制品"。
 */
public interface ProductionActivity {

    /**
     * 订单（或单独的工单）有没有生产记录、领料记录。有任何一条就不能撤回。
     *
     * @param workOrderIds 订单下的全部工单
     * @param batchIds     订单下的全部批次
     */
    default List<String> releasedActivities(List<Long> workOrderIds, List<Long> batchIds) {
        return List.of();
    }

    /** 批次完工前还没处理完的东西：在制品（要先转移到其他批次或报废）、没报工报料的产出 */
    default List<String> openItems(long batchId) {
        return List.of();
    }

    /** 工单的合格产出（工单的单位），用来算订单完成数；batchId 为空时是整个工单 */
    default BigDecimal goodQuantity(long workOrderId, Long batchId) {
        return BigDecimal.ZERO;
    }
}
