/**
 * equipment：设备运维模块（2026-11-26 新建）。
 * <p>
 * 职责：设备和工装"用起来以后"的管理——工装台账与装机、点检 / 保养 / 校验（同一套"计划 → 任务 → 记录"模型）、
 * 维修工单、资产履历。以后还有停机记录、备件仓、生产联锁、工装寿命。
 * 设备本身（型号、台账、挂工位）是主数据，不在这里。
 * 依赖：platform、masterdata（设备只通过 {@code EquipmentDirectory}，工装型号物料只通过 {@code MaterialCatalog}，
 * 班次只通过 {@code ShiftCatalog} 读取）。
 * 数据库：只写 {@code equipment} schema。
 * <p>
 * 现在没有对其他模块公开的类型；以后 EIP 联锁要查"设备能不能生产"时在本包里加端口。
 */
@org.springframework.modulith.ApplicationModule(displayName = "设备运维",
        allowedDependencies = {"platform", "platform :: data", "masterdata"})
package com.wisdytech.mes.equipment;
