/**
 * inventory：库存核心（2026-11-26 新建）。
 * <p>
 * 一套账（2026-11-26 用户决策）：仓库、物料批次、库存、库存流水只有一套。仓储管理（原材料库、成品库）和
 * 生产管理（线边库）都通过本模块的端口记账，页面在各自的模块里。客户不用我们的仓储模块时，也可以只用库存核心 + 线边库。
 * <p>
 * 依赖：platform、masterdata（物料只通过 {@code MaterialCatalog} 读取，产线、工序通过 {@code PlantDirectory}、
 * {@code OperationCatalog}）。仓储管理、生产管理依赖本模块，本模块不能反过来依赖它们。
 * 数据库：只写 {@code inventory} schema。
 * <p>
 * 对其他模块公开的内容只有本包里的类型：{@link com.wisdytech.mes.inventory.Warehouses}（仓库维护）、
 * {@link com.wisdytech.mes.inventory.StockPosting}（过账）、{@link com.wisdytech.mes.inventory.StockQueries}（查询）、
 * {@link com.wisdytech.mes.inventory.LotQualityControl}（批次质量状态，只给质量模块用，2026-11-26）。
 */
@org.springframework.modulith.ApplicationModule(displayName = "库存核心",
        allowedDependencies = {"platform", "platform :: data", "masterdata"})
package com.wisdytech.mes.inventory;
