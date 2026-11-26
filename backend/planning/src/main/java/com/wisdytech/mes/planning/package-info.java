/**
 * planning：计划管理模块（2026-11-25 由 production"生产管理"改名；"生产管理"改为指生产执行和线边库）。
 * <p>
 * 职责：生产计划、生产订单、生产工单（订单按 BOM 层级拆）、生产批次（跨工段，执行和追溯的单位）。
 * 依赖：platform（含 data、excel）和 masterdata（物料、BOM、工艺流程只通过它的公开接口读取）。
 * 数据库：只写 {@code planning} schema。
 * <p>
 * 对其他模块公开的内容只有本包里的类型，例如 {@link com.wisdytech.mes.planning.ProductionActivity}
 * （生产执行、仓储实现它，告诉计划"这个订单 / 批次有没有生产或领料记录"）。
 * 还有 {@link com.wisdytech.mes.planning.BatchDirectory}（查批次和工序计划）和事件
 * {@link com.wisdytech.mes.planning.BatchClosed}（批次撤回、完工、删除，生产管理据此取消设备激活）。
 */
@org.springframework.modulith.ApplicationModule(displayName = "计划管理",
        allowedDependencies = {"platform", "platform :: data", "platform :: excel", "masterdata"})
package com.wisdytech.mes.planning;
