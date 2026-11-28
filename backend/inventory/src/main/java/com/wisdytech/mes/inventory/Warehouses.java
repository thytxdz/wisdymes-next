package com.wisdytech.mes.inventory;

import com.wisdytech.mes.platform.data.DataStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 仓库的维护和查询（2026-11-26）。仓库的数据只由库存核心写；线边库的页面在生产管理，通过这个端口维护。
 * 规则：编码不重复；草稿只要求编码，启用时名称必填，线边库还必须至少绑一条产线和一道工序；只有草稿能删除，
 * 只有草稿能改编码（{@link DataStatus} 的通用规则）。
 */
public interface Warehouses {

    /** 某类仓库（不含已删除的），按编码排序 */
    List<WarehouseView> list(WarehouseKind kind);

    /** 不含已删除的 */
    Optional<WarehouseView> find(long id);

    Optional<WarehouseView> findByCode(String code);

    /** @param activate true 保存并启用 */
    WarehouseView create(WarehouseKind kind, WarehouseInput input, Boolean activate);

    WarehouseView update(long id, WarehouseInput input, int version);

    void delete(long id);

    void changeStatus(List<Long> ids, DataStatus next);

    /**
     * 上料点对应的库存位置（2026-11-26）：没有就建一个（类型 {@link WarehouseKind#FEEDING_POINT}，启用状态，
     * 编码 = "@" + 上料点编码），返回仓库 ID。上料点改了编码、名称时同步过来。
     *
     * @param feedingPointId 主数据里上料点的 ID
     */
    long feedingPointLocation(long feedingPointId, String pointCode, String pointName);

    /**
     * @param lineIds      线边库服务的产线
     * @param operationIds 线边库服务的工序（领料时只算这些工序的 BOM 需求）
     */
    @Schema(name = "WarehouseInput")
    record WarehouseInput(String code, String name, List<Long> lineIds, List<Long> operationIds, String remark) {
    }

    /**
     * @param missingFields 启用前还要填的字段（为空表示已经填全）
     */
    @Schema(name = "WarehouseView")
    record WarehouseView(long id, String code, String name, WarehouseKind kind, DataStatus status,
                         List<Long> lineIds, List<Long> operationIds, String remark, List<String> missingFields,
                         int version, String updatedBy, OffsetDateTime updatedAt) {
    }
}
