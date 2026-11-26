package com.wisdytech.mes.masterdata.equipment;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设备台账接口的入参和出参（2026-11-21 决策）。
 */
final class EquipmentDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private EquipmentDtos() {
    }

    /**
     * @param category     设备类别（跟着型号）
     * @param supplierName 设备厂家（跟着型号）
     * @param grade        设备等级（业务字典 masterdata.equipmentGrade）
     * @param assetStatus  资产状态
     * @param stations     挂在哪些工位上；产线、车间、工序从工位推出来
     * @param workshopId   所在车间（非生产设备填）
     * @param missing      启用前必填、但还没填的字段
     */
    record EquipmentView(long id, String code, String name, Long modelId, String modelCode, String modelName,
                         EquipmentCategory category, String supplierName, String grade, AssetStatus assetStatus,
                         String assetNo, String serialNo, LocalDate manufactureDate, LocalDate arrivalDate,
                         LocalDate acceptanceDate, List<StationRef> stations, Long workshopId, String workshopName,
                         Long envZoneId, String envZoneName, Long responsibleUserId, String responsibleUserName,
                         Long departmentId, String departmentName, DataStatus status, List<String> missing,
                         String remark, Map<String, Object> ext, int version, String updatedBy,
                         OffsetDateTime updatedAt) {
    }

    /** 工位，带它所在的产线、车间和做的工序 */
    @Schema(name = "EquipmentStationRef")
    record StationRef(long id, String code, String name, String lineCode, String lineName, String workshopName,
                      Long operationId, String operationCode, Map<String, String> operationNames,
                      DataStatus status) {
    }

    /**
     * 名称、型号是"启用前必填"，草稿可以先空着；编码任何时候都必填。
     *
     * @param assetStatus 新建时的资产状态，不填 = 安装调试（已经在用的老设备补录时可以直接选在用）；
     *                    以后改资产状态走单独的接口，会记变化记录
     * @param stationIds  挂在哪些工位上：只能选"型号能做的工序"对应的工位
     * @param activate    为真时"保存并启用"
     */
    record CreateEquipment(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.equipment.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long modelId,
            @Size(max = 64) String grade,
            AssetStatus assetStatus,
            @Size(max = 64) String assetNo,
            @Size(max = 64) String serialNo,
            LocalDate manufactureDate,
            LocalDate arrivalDate,
            LocalDate acceptanceDate,
            @Size(max = 200) List<@NotNull Long> stationIds,
            Long workshopId,
            Long envZoneId,
            Long responsibleUserId,
            Long departmentId,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 编码只有草稿能改；资产状态不在这里改。 */
    record UpdateEquipment(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.equipment.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long modelId,
            @Size(max = 64) String grade,
            @Size(max = 64) String assetNo,
            @Size(max = 64) String serialNo,
            LocalDate manufactureDate,
            LocalDate arrivalDate,
            LocalDate acceptanceDate,
            @Size(max = 200) List<@NotNull Long> stationIds,
            Long workshopId,
            Long envZoneId,
            Long responsibleUserId,
            Long departmentId,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 手动改资产状态（以后由到货、验收、报废、处置这些业务操作来改）。
     *
     * @param changedOn 业务日期（例如哪天验收、哪天报废），不填 = 今天
     */
    record ChangeAssetStatus(@NotNull AssetStatus assetStatus, LocalDate changedOn, @Size(max = 500) String remark) {
    }

    record AssetLogView(AssetStatus fromStatus, AssetStatus toStatus, LocalDate changedOn, String remark,
                        String changedBy, OffsetDateTime changedAt) {
    }

    /** 编辑弹窗的选项（草稿和停用的也返回，由前端标出状态；新选的要是启用的） */
    record EquipmentFormOptions(List<ModelOption> models, List<StationRef> stations, List<PlaceOption> workshops,
                                List<PlaceOption> envZones, List<PlaceOption> users, List<PlaceOption> departments) {
    }

    /** @param operationIds 型号能做的工序（只能挂做这些工序的工位） */
    @Schema(name = "EquipmentModelOption")
    record ModelOption(long id, String code, String name, EquipmentCategory category, String supplierName,
                       List<Long> operationIds, DataStatus status) {
    }

    /** 车间、环境区、用户、部门：编码 + 名称 + 状态 */
    record PlaceOption(long id, String code, String name, DataStatus status) {
    }

    /**
     * 批量修改：只改 {@code fields} 里列出的字段，其他字段保持原样；列出了但值为空 = 清空这个字段。
     * 规则和单条保存一样（新选的要是启用的、换型号后已挂的工位要对得上、启用的设备不能清空型号），
     * 有一台不满足就整批不改。
     */
    record BatchUpdateEquipment(
            @NotEmpty @Size(max = 1000) List<@NotNull Long> ids,
            @NotEmpty Set<@NotNull BatchField> fields,
            Long modelId,
            @Size(max = 64) String grade,
            Long workshopId,
            Long envZoneId,
            Long responsibleUserId,
            Long departmentId) {
    }

    /** 可以批量修改的字段：一批设备通常相同的信息 */
    enum BatchField {
        MODEL, GRADE, WORKSHOP, ENV_ZONE, RESPONSIBLE_USER, DEPARTMENT
    }

    @Schema(name = "EquipmentImportResult")
    record ImportResult(int created, int updated, List<String> errors) {
    }
}
