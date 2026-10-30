/**
 * masterdata：主数据模块。
 * <p>
 * 职责：工厂建模、物料、BOM、工艺路线、客户供应商、班次、参数模板。
 * 依赖：只能依赖 platform。
 * 数据库：只写 {@code masterdata} schema。
 */
@org.springframework.modulith.ApplicationModule(displayName = "主数据", allowedDependencies = "platform")
package com.wisdytech.mes.masterdata;
