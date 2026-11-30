/**
 * execution：生产执行模块（2026-11-25 第一版）。
 * <p>
 * 职责：进站校验、出站，在制品热状态，过站记录（第 6、7 章）。execution 的表只由本模块的代码写入，
 * 模块同时运行在两个进程里（2026-11-26，第 5.2 节）：eip 只处理设备事件（{@code /eip/v1/events}，
 * {@code wisdymes.eip.enabled}）；mes-server 处理手动的生产执行（工位终端 {@code /api/execution/terminal}、
 * 质量处置等，通过公开接口调用），并实现计划管理的 {@code ProductionActivity} 端口。
 * 依赖：platform、masterdata（设备、工位、工序、班次只通过公开接口读取）、planning（批次、工单流程快照、
 * 批次开工端口）、production（设备当前激活的批次）。
 * 追溯（2026-11-29，验证版）：谱系边 {@code genealogy_edge}、缺陷标记 {@code defect_mark}，查询在 {@code trace} 包；
 * 原材料的时间线索通过生产管理的 {@code MaterialLoadHistory} 读取上料时间窗。
 * 数据库：只写 {@code execution} schema。
 */
@org.springframework.modulith.ApplicationModule(displayName = "生产执行",
        allowedDependencies = {"platform", "platform :: data", "masterdata", "planning", "production"})
package com.wisdytech.mes.execution;
