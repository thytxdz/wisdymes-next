package com.wisdytech.mes.masterdata.material;

/**
 * 物料类型（2026-11-17 决策，叫法参照 SAP 的 Material Type）：系统固定，决定"系统怎么管它"。
 * 客户不直接选物料类型，而是选物料组，由顶层物料组带出。
 * 是系统字典 {@code masterdata.materialType}：界面上的名称取自字典（客户可以在"字典配置"里改），
 * 默认名称的翻译键是 {@code dict.value.masterdata.materialType.<编码>}。
 */
public enum MaterialType {
    /**
     * 产品：自己生产的，有产品定义（BOM、工艺流程）。成品和半成品不再区分（2026-11-17 决策）：
     * 同一个东西在不同工段身份不同，例如电芯是电芯段的产出，又投入模组线。
     */
    PRODUCT,
    /** 物料：采购件，原材料、辅料、包材都是（靠物料组区分）。只能关联"物料"类供应商 */
    PURCHASED,
    /**
     * 工装备件（2026-11-18 决策）：工装（夹具、模具、治具）和设备备件，入设备的备件库。只能关联"工装备件"类供应商。
     * 要不要按个建台账（工装要、密封圈这类备件不要）以后在物料组上加开关决定，不靠物料类型。
     */
    TOOLING_SPARE;

    /** 这类物料能关联的供应商类型（{@code masterdata.supplierType} 的值）；产品不关联供应商，返回 null。 */
    String supplierType() {
        return switch (this) {
            case PRODUCT -> null;
            case PURCHASED -> "MATERIAL";
            case TOOLING_SPARE -> "TOOLING_SPARE";
        };
    }
}
