/**
 * production：生产管理模块（2026-11-25 新建；旧系统"生产执行管理"和"生产现场管理"合并而来）。
 * <p>
 * 职责：管理端在现场的操作——设备激活批次；线边库、领料 / 补料 / 退料、线边收料、线边库存（2026-11-26，
 * 库存记在库存核心 inventory，这里只有单据和页面）；上料、下料、上料点库存调整、投料拦截记录（2026-11-26，
 * 上料点是库存核心里的库存位置，这里记上料时间窗 {@code material_load}）；以后还有报工报料、返工。
 * 过站、在制品、谱系属于 execution 模块（只由 execution 模块的代码写入，2026-11-26 起 eip 和 mes-server 都运行它），不在这里。
 * 依赖：platform、masterdata（设备只通过 {@code EquipmentDirectory}、上料点只通过 {@code FeedingPointDirectory} 读取）、planning（批次只通过
 * {@code BatchDirectory} 读取，并监听它的 {@code BatchClosed} 事件；工单 BOM 通过 {@code WorkOrderMaterials}）、
 * inventory（仓库、批次、库存只通过它的端口读写）。计划管理、库存核心不能反过来依赖本模块。
 * 数据库：只写 {@code production} schema。
 * <p>
 * 对其他模块公开的内容只有本包里的类型，例如 {@link com.wisdytech.mes.production.EquipmentActivations}
 * （以后 EIP 进出站时查"这台设备现在做哪个批次"）。
 */
@org.springframework.modulith.ApplicationModule(displayName = "生产管理",
        allowedDependencies = {"platform", "platform :: data", "masterdata", "planning", "inventory"})
package com.wisdytech.mes.production;
