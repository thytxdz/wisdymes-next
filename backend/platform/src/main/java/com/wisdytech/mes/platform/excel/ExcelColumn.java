package com.wisdytech.mes.platform.excel;

import java.util.function.Function;

/**
 * 导出时的一列：表头文字（已按用户语言翻译好）和取值方法。
 */
public record ExcelColumn<T>(String header, Function<T, ?> value) {
}
