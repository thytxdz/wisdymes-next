package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

/**
 * 其他模块看到的物料信息。这里只放别人需要的字段，内部字段增减不影响其他模块。
 *
 * @param type   物料类型编码，例如 PRODUCT、PURCHASED、TOOLING_SPARE
 * @param status 数据状态。引用前用 {@link #isReferenceable()} 检查
 */
public record MaterialInfo(long id, String code, String name, String spec, String type, String unit,
                           DataStatus status) {

    /** 新数据（工单、BOM……）只能引用启用的物料；停用和草稿的物料只用于显示历史数据。 */
    public boolean isReferenceable() {
        return status.isReferenceable();
    }
}
