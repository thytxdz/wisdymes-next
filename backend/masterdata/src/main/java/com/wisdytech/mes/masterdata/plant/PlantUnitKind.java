package com.wisdytech.mes.masterdata.plant;

/**
 * 工厂结构的节点类型（对齐 ISA-95 / IEC 62264 的设备层级，2026-11-17 决策）。
 * <p>
 * 厂区 → 工段 → 产线 → 工位 是 ISA-95 的 Site → Area → Work Center → Work Unit；
 * 车间是物理位置，不在这条层级里，和工段平行挂在厂区下，工位通过"所在车间"和它关联。
 */
enum PlantUnitKind {

    SITE(null, 0),
    AREA(SITE, 1),
    WORKSHOP(SITE, 1),
    LINE(AREA, 2),
    STATION(LINE, 3);

    private final PlantUnitKind parentKind;
    private final int depth;

    PlantUnitKind(PlantUnitKind parentKind, int depth) {
        this.parentKind = parentKind;
        this.depth = depth;
    }

    /** 上级必须是哪种节点；厂区为 null（没有上级）。 */
    PlantUnitKind parentKind() {
        return parentKind;
    }

    /** 层级深度：批量启用时先处理浅的（上级、车间），批量停用时先处理深的。 */
    int depth() {
        return depth;
    }
}
