package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

import java.util.List;

/**
 * 工厂模型的公开查询接口（2026-11-26）：线边库绑定产线时用它选产线、显示产线名称，不能直接查主数据的表。
 */
public interface PlantDirectory {

    /** 全部产线（不含已删除的），按编码排序；草稿、停用的也返回（显示历史用），引用前要检查状态 */
    List<LineRef> lines();

    record LineRef(long id, String code, String name, DataStatus status) {
    }
}
