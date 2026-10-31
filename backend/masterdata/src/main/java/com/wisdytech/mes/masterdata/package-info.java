/**
 * masterdata：主数据模块。
 * <p>
 * 职责：工厂建模、物料、BOM、工艺路线、客户供应商、班次、参数模板。
 * 依赖：只能依赖 platform（含它公开的 data、excel 两部分）。
 * 数据库：只写 {@code masterdata} schema。
 * <p>
 * 对其他模块公开的内容只有本包里的类型（例如 {@link com.wisdytech.mes.masterdata.MaterialCatalog}），
 * 子包都是内部实现。
 */
@org.springframework.modulith.ApplicationModule(displayName = "主数据",
        allowedDependencies = {"platform", "platform :: data", "platform :: excel"})
package com.wisdytech.mes.masterdata;
