package com.wisdytech.mes.masterdata;

/**
 * 其他模块看到的物料信息。这里只放别人需要的字段，内部字段增减不影响其他模块。
 *
 * @param type 物料类型编码，例如 RAW、FINISHED
 */
public record MaterialInfo(long id, String code, String name, String spec, String type, String unit,
                           boolean enabled) {
}
