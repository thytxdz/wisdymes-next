/**
 * platform：平台模块，所有业务模块的地基。
 * <p>
 * 职责：用户权限、组织、字典、编码规则、文件、审计、多语言、打印、通知、授权。
 * 依赖：不依赖任何其他业务模块。
 * 数据库：只写 {@code platform} schema。
 * <p>
 * 对其他模块公开的内容：本包里的类型，以及 {@code data}、{@code excel} 两个子包。其余子包都是内部实现。
 */
@org.springframework.modulith.ApplicationModule(displayName = "平台")
package com.wisdytech.mes.platform;
