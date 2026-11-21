package com.wisdytech.mes.masterdata.material;

import com.baomidou.mybatisplus.annotation.TableName;
import com.wisdytech.mes.platform.data.AuditableEntity;

/**
 * 物料的一个供应商，对应表 {@code masterdata.material_supplier}。随物料一起保存，没有自己的版本号。
 * 以后做合格供应商清单时在这张表上加审批、有效期等。
 */
@TableName("masterdata.material_supplier")
class MaterialSupplier extends AuditableEntity {

    private Long materialId;
    private Long supplierId;

    Long getMaterialId() {
        return materialId;
    }

    void setMaterialId(Long materialId) {
        this.materialId = materialId;
    }

    Long getSupplierId() {
        return supplierId;
    }

    void setSupplierId(Long supplierId) {
        this.supplierId = supplierId;
    }
}
