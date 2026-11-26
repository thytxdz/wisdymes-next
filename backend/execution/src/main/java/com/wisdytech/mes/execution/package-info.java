/**
 * execution：生产执行模块（2026-11-25 第一版）。
 * <p>
 * 职责：设备事件的进站校验、出站，在制品热状态，过站记录（第 6、7 章）。只有 eip 进程写入；
 * mes-server 也装这个模块，但不注册 EIP 接口（{@code wisdymes.eip.enabled} 没打开），只用来实现
 * 计划管理的 {@code ProductionActivity} 端口（撤回、完工前问"有没有在制品"）。
 * 依赖：platform、masterdata（设备、工位、工序、班次只通过公开接口读取）、planning（批次、工单流程快照、
 * 批次开工端口）、production（设备当前激活的批次）。
 * 数据库：只写 {@code execution} schema。
 */
@org.springframework.modulith.ApplicationModule(displayName = "生产执行",
        allowedDependencies = {"platform", "platform :: data", "masterdata", "planning", "production"})
package com.wisdytech.mes.execution;
