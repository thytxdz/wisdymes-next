package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 设备型号接口的入参和出参。
 */
final class EquipmentModelDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";
    static final String LOCALE_PATTERN = "^[a-z]{2}(-[A-Z]{2})?$";

    private EquipmentModelDtos() {
    }

    /**
     * @param supplierId 设备厂家（供应商类型里有"设备"的）
     * @param operations 能做的工序（按选择的先后）
     * @param alarmCount 告警代码的个数
     * @param alarms     告警代码（列表里为空，取单条时才带）
     * @param missing    启用前必填、但还没填的字段
     */
    record EquipmentModelView(long id, String code, String name, EquipmentCategory category, Long supplierId,
                              String supplierCode,
                              String supplierName, List<ModelOperation> operations, int alarmCount,
                              List<AlarmView> alarms, DataStatus status,
                              List<String> missing, String remark, Map<String, Object> ext, int version,
                              String updatedBy, OffsetDateTime updatedAt) {
    }

    record ModelOperation(long id, String code, Map<String, String> names, DataStatus status) {
    }

    /**
     * 一个告警代码。
     *
     * @param names    各语言的告警内容
     * @param level    级别：INFO 提示、WARNING 告警（不停机）、FAULT 故障停机
     * @param handling 处理建议
     */
    record AlarmView(String code, Map<String, String> names, AlarmLevel level, String handling) {
    }

    /** 告警代码随型号一起整体保存；级别不填 = 告警。字段含义见 {@link AlarmView}。 */
    record AlarmInput(
            @NotBlank @Size(max = 64) String code,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 200) String> names,
            AlarmLevel level,
            @Size(max = 500) String handling) {
    }

    /** 弹窗里的选项：工序、设备厂家（草稿和停用的也返回，由前端标出状态；新选的要是启用的） */
    record ModelFormOptions(List<ModelOperation> operations, List<ModelSupplier> suppliers) {
    }

    record ModelSupplier(long id, String code, String name, DataStatus status) {
    }

    /**
     * 名称是"启用前必填"，生产类型号还要至少一道工序；草稿可以先空着；编码任何时候都必填。
     *
     * @param category     设备类别，不填 = 生产；只有生产类要求选工序
     * @param operationIds 能做的工序，可以多道（例如同一型号的 OCV 测试仪做 OCV1 和 OCV2）
     * @param activate     为真时"保存并启用"
     */
    record CreateEquipmentModel(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.equipmentModel.codeInvalid}") String code,
            @Size(max = 200) String name,
            EquipmentCategory category,
            Long supplierId,
            @Size(max = 100) List<@NotNull Long> operationIds,
            @Size(max = 5000) List<@Valid @NotNull AlarmInput> alarms,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 编码只有草稿能改；被配方用到的工序不能从型号上去掉。 */
    record UpdateEquipmentModel(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.equipmentModel.codeInvalid}") String code,
            @Size(max = 200) String name,
            EquipmentCategory category,
            Long supplierId,
            @Size(max = 100) List<@NotNull Long> operationIds,
            /** 告警代码；不传 = 不改 */
            @Size(max = 5000) List<@Valid @NotNull AlarmInput> alarms,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
