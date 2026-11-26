package com.wisdytech.mes.masterdata.feeding;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 上料点接口的入参和出参。
 */
final class FeedingPointDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private FeedingPointDtos() {
    }

    enum Kind { EQUIPMENT, PUBLIC }

    @Schema(name = "FeedingPointRef")
    record Ref(long id, String code, String name, DataStatus status) {
    }

    @Schema(name = "FeedingPointOperationRef")
    record OperationRef(long id, String code, Map<String, String> names, DataStatus status) {
    }

    /** 允许的物料或物料组（二选一） */
    record AllowedView(Long materialId, Long materialGroupId, String code, String name) {
    }

    record AllowedInput(Long materialId, Long materialGroupId) {
    }

    /**
     * @param equipment 设备上料点：所属设备；公共上料点：关联的设备
     * @param allowed   允许的物料或物料组（设备上料点取型号模板上的）
     */
    record FeedingPointView(long id, String code, String name, Kind kind, Long templateId, Long operationId,
                            String operationCode, Map<String, String> operationNames, Long lineId, String lineName,
                            List<Ref> equipment, List<AllowedView> allowed, DataStatus status, String remark,
                            int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    record CreatePublicPoint(
            @NotBlank @Size(max = 100) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.feedingPoint.codeInvalid}") String code,
            @NotBlank @Size(max = 200) String name,
            @NotNull Long operationId,
            Long lineId,
            @NotEmpty @Size(max = 200) List<@NotNull Long> equipmentIds,
            @Size(max = 500) List<@Valid @NotNull AllowedInput> allowed,
            @Size(max = 500) String remark) {
    }

    record UpdatePublicPoint(
            @NotBlank @Size(max = 100) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.feedingPoint.codeInvalid}") String code,
            @NotBlank @Size(max = 200) String name,
            @NotNull Long operationId,
            Long lineId,
            @NotEmpty @Size(max = 200) List<@NotNull Long> equipmentIds,
            @Size(max = 500) List<@Valid @NotNull AllowedInput> allowed,
            @Size(max = 500) String remark,
            @NotNull Integer version) {
    }

    /**
     * 型号上的一个上料点模板。id 为空 = 新增；保留 id 才能让已经带出的设备上料点不变。
     *
     * @param code 后缀，设备上料点编码 = 设备编码-后缀
     */
    record TemplateView(long id, String code, String name, Long operationId, List<AllowedView> allowed,
                        int equipmentCount) {
    }

    record TemplateInput(
            Long id,
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.feedingPoint.codeInvalid}") String code,
            @NotBlank @Size(max = 100) String name,
            Long operationId,
            @Size(max = 500) List<@Valid @NotNull AllowedInput> allowed) {
    }

    record SaveTemplates(@NotNull @Size(max = 50) List<@Valid @NotNull TemplateInput> templates) {
    }

    /** 型号（只列生产类）：能做的工序、有几台设备、有几个模板 */
    @Schema(name = "FeedingPointModelOption")
    record ModelOption(long id, String code, String name, List<Long> operationIds, int equipmentCount,
                       int templateCount, DataStatus status) {
    }

    /** 设备：型号能做的工序、挂在哪些产线上 */
    record EquipmentOption(long id, String code, String name, Long modelId, List<Long> operationIds, List<Long> lineIds,
                           DataStatus status) {
    }

    @Schema(name = "FeedingPointFormOptions")
    record FormOptions(List<ModelOption> models, List<EquipmentOption> equipment, List<OperationRef> operations,
                       List<Ref> lines, List<Ref> materials, List<Ref> materialGroups) {
    }
}
