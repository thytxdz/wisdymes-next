/**
 * quality：质量管理模块（2026-11-26 新建，架构文档决策记录"质量模块框架"）。
 * <p>
 * 框架：以控制计划为核心（A 控制计划、B 冻结与放行、C 不良品处置、D 来料检验、E 过程检验、F 质量问题、G 出货检验）。
 * 第 1 批做 B 和 C：
 * <ul>
 *   <li>冻结单（代替旧系统的 MARKING）：冻结在制品、生产批次、物料批次；可以到指定工序前才拦截；放行要写原因，
 *       不改任何数量。在制品和批次的拦截由本模块实现 execution 的 {@code UnitHolds} 端口（进站时问）；
 *       物料批次通过库存核心的 {@code LotQualityControl} 改成冻结，投料校验永远拦截。</li>
 *   <li>不良品处置单：在制品返工、复测、让步放行、报废（通过 execution 的 {@code UnitDispositions}，和处置单
 *       同一个事务）；物料批次让步接收、报废（库存过账）。</li>
 * </ul>
 * 依赖：platform、masterdata（工序、设备、物料只通过公开接口读）、planning（批次）、inventory（批次质量状态、库存）、
 * execution（在制品）。其他模块不依赖本模块；execution 只通过它自己定义的 {@code UnitHolds} 端口被本模块实现。
 * 数据库：只写 {@code quality} schema。
 */
@org.springframework.modulith.ApplicationModule(displayName = "质量管理",
        allowedDependencies = {"platform", "platform :: data", "masterdata", "planning", "inventory", "execution"})
package com.wisdytech.mes.quality;
