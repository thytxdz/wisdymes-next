package com.wisdytech.mes.masterdata.plant;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 工厂结构接口的入参和出参。
 */
final class PlantDtos {

    /** 编码会出现在设备接口和条码里，只允许字母、数字、点、横线、下划线。 */
    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private PlantDtos() {
    }

    /**
     * 接口返回平铺的全部节点（按显示顺序、编码排好），前端按 {@code parentId} 拼成树。
     * 一个工厂的工位一般是几百到一两千个，一次全部返回。
     *
     * @param workshopId 工位所在的车间（只有工位有）
     * @param lineType   产线类型（只有产线有）
     * @param address    厂区地址（只有厂区有）
     * @param operationId 工位做的工序（只有工位有）
     */
    record PlantUnitView(long id, PlantUnitKind kind, String code, String name, Long parentId, Long workshopId,
                         Long operationId, int sortOrder, LineType lineType, String address, DataStatus status, List<String> missing,
                         String remark, Map<String, Object> ext, int version, String updatedBy,
                         OffsetDateTime updatedAt) {

        static PlantUnitView of(PlantUnit u) {
            return new PlantUnitView(u.getId(), u.getKind(), u.getCode(), u.getName(), u.getParentId(),
                    u.getWorkshopId(), u.getOperationId(), u.getSortOrder(), u.getLineType(), u.getAddress(), u.getStatus(),
                    PlantService.completeness(u).missingFields(), u.getRemark(), u.getExt(), u.getVersion(),
                    u.getUpdatedBy(), u.getUpdatedAt());
        }
    }

    /**
     * @param parentId   上级：工段和车间填厂区，产线填工段，工位填产线；厂区不填
     * @param workshopId 工位所在的车间（工位启用前必填，必须和工位在同一个厂区）
     * @param operationId 工位做的工序（只有工位用；一个工位只做一道工序，启用的工位只能选启用的工序）
     * @param lineType   产线类型（产线启用前必填）
     * @param address    厂区地址（只有厂区用）
     * @param sortOrder  同一个上级下的显示顺序，数字小的在前；工位按它表示在产线上的先后
     * @param activate   为真时"保存并启用"，否则保存为草稿
     */
    record CreatePlantUnit(
            @NotNull PlantUnitKind kind,
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.plant.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long parentId,
            Long workshopId,
            Long operationId,
            @Min(0) @Max(99999) Integer sortOrder,
            LineType lineType,
            @Size(max = 500) String address,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /**
     * 节点类型不能改。编码、上级、所在车间只有草稿能改：启用后可能已经有生产记录用到它，
     * 改了会让历史记录对不上（例如工位换到别的产线后，以前的过站记录就算错了产线）。
     */
    record UpdatePlantUnit(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.plant.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long parentId,
            Long workshopId,
            Long operationId,
            @NotNull @Min(0) @Max(99999) Integer sortOrder,
            LineType lineType,
            @Size(max = 500) String address,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
