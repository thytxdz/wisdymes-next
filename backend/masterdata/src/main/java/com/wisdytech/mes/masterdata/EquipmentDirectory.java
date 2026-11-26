package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

import java.util.Collection;
import java.util.List;
import java.util.Map;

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
}
