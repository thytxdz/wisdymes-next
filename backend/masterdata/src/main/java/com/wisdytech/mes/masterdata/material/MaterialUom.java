package com.wisdytech.mes.masterdata.material;

import com.baomidou.mybatisplus.annotation.TableName;
import com.wisdytech.mes.platform.data.AuditableEntity;

import java.math.BigDecimal;

/**
 * 物料自己的单位换算（跨类别时），对应表 {@code masterdata.material_uom}：1 个 {@code uomCode} = {@code factor} 个基本单位。
 * 随物料一起保存，没有自己的版本号。
 */
@TableName("masterdata.material_uom")
class MaterialUom extends AuditableEntity {

    private Long materialId;
    private String uomCode;
    private BigDecimal factor;

    Long getMaterialId() {
        return materialId;
    }

    void setMaterialId(Long materialId) {
        this.materialId = materialId;
    }

    String getUomCode() {
        return uomCode;
    }

    void setUomCode(String uomCode) {
        this.uomCode = uomCode;
    }

    BigDecimal getFactor() {
        return factor;
    }

    void setFactor(BigDecimal factor) {
        this.factor = factor;
    }
}
