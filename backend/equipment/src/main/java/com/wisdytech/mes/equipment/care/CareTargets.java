package com.wisdytech.mes.equipment.care;

import com.wisdytech.mes.equipment.care.CareDtos.AssetOption;
import com.wisdytech.mes.equipment.care.CareDtos.TargetClassOption;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 检查计划的对象：设备（类别 = 设备型号）或工装（类别 = 工装型号物料）。
 */
@Component
class CareTargets {

    static final String TOOLING_TYPE = "TOOLING_SPARE";

    private final JdbcClient jdbc;
    private final EquipmentDirectory equipment;
    private final MaterialCatalog materials;

    CareTargets(JdbcClient jdbc, EquipmentDirectory equipment, MaterialCatalog materials) {
        this.jdbc = jdbc;
        this.equipment = equipment;
        this.materials = materials;
    }

    /** 可以选的类别：启用的设备型号 / 启用的工装型号 */
    List<TargetClassOption> classes(AssetType type, String keyword) {
        if (type == AssetType.EQUIPMENT) {
            return equipment.activeModels(keyword).stream()
                    .map(m -> new TargetClassOption(m.id(), m.code(), m.name())).toList();
        }
        return materials.searchActive(keyword, TOOLING_TYPE, 50).stream()
                .map(m -> new TargetClassOption(m.id(), m.code(), m.name())).toList();
    }

    /** 按 ID 查类别（停用的也能查到，用于显示）；为空表示不存在或类型不对 */
    Optional<TargetClassOption> findClass(AssetType type, long id) {
        if (type == AssetType.EQUIPMENT) {
            return equipment.findModel(id).map(m -> new TargetClassOption(m.id(), m.code(), m.name()));
        }
        return materials.findById(id).filter(m -> TOOLING_TYPE.equals(m.type()))
                .map(m -> new TargetClassOption(m.id(), m.code(), m.name()));
    }

    /** 类别是不是启用的（新计划只能选启用的） */
    boolean isActiveClass(AssetType type, long id) {
        if (type == AssetType.EQUIPMENT) {
            return equipment.findModel(id).map(m -> m.status().isReferenceable()).orElse(false);
        }
        return materials.findById(id).filter(m -> TOOLING_TYPE.equals(m.type())).map(m -> m.isReferenceable())
                .orElse(false);
    }

    /** 这个类别下要做检查的资产：启用且没报废的设备 / 没报废的工装 */
    List<AssetOption> assets(AssetType type, long classId) {
        if (type == AssetType.EQUIPMENT) {
            return equipment.serviceableAssets(classId, null, 5000).stream()
                    .map(e -> new AssetOption(e.id(), e.code(), e.name())).toList();
        }
        return jdbc.sql("""
                        select id, code, name from equipment.tooling
                        where not deleted and state <> 'SCRAPPED' and material_id = :m order by code""")
                .param("m", classId)
                .query((rs, i) -> new AssetOption(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .list();
    }
}
