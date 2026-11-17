package com.wisdytech.mes.platform;

import java.util.List;

/**
 * 读取字典：显示名称（客户改过就用改过的）、能不能被新数据引用。语言取当前请求的语言。
 */
public interface Dictionaries {

    /** 值的显示名称；值不存在时原样返回值本身。 */
    String label(String dictCode, String value);

    /** 系统字典的值总是可以引用；业务字典只有启用的值可以引用。 */
    boolean isReferenceable(String dictCode, String value);

    /** 可以选择的值（下拉框用）：系统字典的全部值、业务字典启用的值，按显示顺序。 */
    List<Option> options(String dictCode);

    record Option(String value, String label) {
    }
}
