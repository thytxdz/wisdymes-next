package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 设备的公开查询接口（2026-11-25）：生产管理激活批次、以后 EIP 进出站时用它查设备在哪条产线、做哪道工序，
 * 不能直接查主数据的表。产线和工序从设备挂的工位推出来（一台设备可以挂多个工位）。
 */
public interface EquipmentDirectory {

    /**
     * 查启用的设备（生产现场用），按编码排序。
     *
     * @param lineId      只要挂在这条产线的工位上的，为空不限
     * @param operationId 只要能做这道工序的（挂的工位做这道工序），为空不限
     * @param keyword     设备编码或名称，为空不限
     */
    List<EquipmentPlacement> searchActive(Long lineId, Long operationId, String keyword);

    /** 按 ID 查（已删除的查不到；草稿、停用的也能查到，引用前要检查状态） */
    List<EquipmentPlacement> findByIds(Collection<Long> ids);

    /**
     * 设备和它挂的工位。
     *
     * @param placements 挂在哪些工位上（每个工位一条，带产线和工序）
     */
    record EquipmentPlacement(long id, String code, String name, DataStatus status, List<Placement> placements) {
    }

    /**
     * 一个工位：所在产线和做的工序（工位还没选工序时 operationId 为空）。
     */
    record Placement(long stationId, String stationCode, long lineId, String lineCode, String lineName,
                     Long operationId, String operationCode, Map<String, String> operationNames) {
    }

    // ---------- 设备运维用（2026-11-26）：按设备型号找设备 ----------

    /** 启用的设备型号，按编码排序；keyword 匹配编码或名称，为空不限 */
    List<ModelRef> activeModels(String keyword);

    /** 按 ID 查设备型号（已删除的查不到，草稿、停用的也能查到） */
    Optional<ModelRef> findModel(long id);

    /**
     * 可以做点检、保养、报修的设备：启用的、资产状态不是报废和已处置的，按编码排序。
     *
     * @param modelId 只要这个型号的，为空不限
     * @param keyword 编码或名称，为空不限
     */
    List<EquipmentAsset> serviceableAssets(Long modelId, String keyword, int limit);

    /** 按 ID 查设备（已删除的查不到） */
    Optional<EquipmentAsset> findAsset(long id);

    record ModelRef(long id, String code, String name, DataStatus status) {
    }

    /**
     * @param assetStatus 资产状态：COMMISSIONING、IN_USE、IDLE、SCRAPPED、DISPOSED
     */
    record EquipmentAsset(long id, String code, String name, Long modelId, String modelCode, String assetStatus,
                          DataStatus status) {
        /** 报废、已处置的设备不再做点检保养，也不能报修 */
        public boolean isServiceable() {
            return status == DataStatus.ACTIVE && !"SCRAPPED".equals(assetStatus) && !"DISPOSED".equals(assetStatus);
        }
    }
}
