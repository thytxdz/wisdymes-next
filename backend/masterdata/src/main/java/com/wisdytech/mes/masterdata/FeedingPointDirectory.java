package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 上料点的公开查询接口（2026-11-26）：生产管理上料、下料时用它查上料点在哪台设备、给哪道工序上料、允许上什么料，
 * 不能直接查主数据的表。
 */
public interface FeedingPointDirectory {

    /** 按编码查（不区分大小写；已删除的查不到，草稿、停用的也能查到，使用前要检查状态） */
    Optional<FeedingPoint> findByCode(String code);

    /** 按 ID 查（已删除的查不到） */
    Optional<FeedingPoint> findById(long id);

    /** 给这台设备上料的上料点（设备自己的 + 关联了这台设备的公共上料点），只要启用的，按编码排序 */
    List<FeedingPoint> forEquipment(long equipmentId);

    /**
     * 物料能不能上到这个上料点：上料点没有配置允许的物料时返回 true；
     * 配置了物料组时，物料在这个组或它的下级组里也算允许。
     */
    boolean allows(long pointId, long materialId);

    /**
     * 上料点。
     *
     * @param kind        EQUIPMENT（设备型号模板带出的）或 PUBLIC（公共上料点）
     * @param operationId 给哪道工序上料；没填时为空（设备只做一道工序时由使用方从设备推出）
     * @param lineId      公共上料点限定的产线；设备上料点为空（从设备推出）
     * @param equipment   上料点的设备（设备上料点只有一台）
     * @param allowed     允许的物料、物料组；为空表示不限
     */
    record FeedingPoint(long id, String code, String name, String kind, DataStatus status, Long operationId,
                        String operationCode, Map<String, String> operationNames, Long lineId,
                        List<EquipmentRef> equipment, List<AllowedMaterial> allowed) {
    }

    record EquipmentRef(long id, String code, String name) {
    }

    /** 允许的物料（materialId 有值）或物料组（groupId 有值） */
    record AllowedMaterial(Long materialId, String materialCode, String materialName, Long groupId, String groupCode,
                           String groupName) {
    }
}
