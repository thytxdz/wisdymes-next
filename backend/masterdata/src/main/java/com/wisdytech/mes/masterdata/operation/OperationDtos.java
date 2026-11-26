package com.wisdytech.mes.masterdata.operation;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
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
 * 工序接口的入参和出参。
 */
final class OperationDtos {

    /** 编码会出现在设备接口和条码规则里，只允许字母、数字、点、横线、下划线。 */
    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";
    static final String LOCALE_PATTERN = "^[a-z]{2}(-[A-Z]{2})?$";

    private OperationDtos() {
    }

    /**
     * 工序一般几十到两三百道，列表一次全部返回。列表里 {@code params}、{@code stations} 为空，
     * 只有 {@code paramCounts}（每类参数有几个）；取单条时才带参数和工位。
     *
     * @param areaId      所属工段
     * @param reportPoint 报工工序
     * @param codingPoint 赋码工序（喷码、刻码）
     * @param paramCounts 每类参数的个数
     * @param stations    做这道工序的工位
     * @param missing     启用前必填、但还没填的字段
     */
    record OperationView(long id, String code, Map<String, String> names, Long areaId, String areaCode,
                         String areaName, Polarity polarity, boolean reportPoint, boolean codingPoint, int sortOrder,
                         Map<ParamType, Integer> paramCounts, List<ParamView> params, List<StationRef> stations,
                         int ngCount, List<NgView> ngCodes, DataStatus status, List<String> missing, String remark, Map<String, Object> ext,
                         int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * @param judge       参与 OK/NG 判定（只有按产品采集的产品特性）
     * @param spc         做 SPC（只有按产品采集的产品特性）
     * @param source      数据来源（产品特性、过程特性）
     * @param collectMode 采集方式（产品特性、过程特性）
     * @param settingCode 对应的设定参数编码（只有过程特性）
     * @param special     特殊特性（客户特殊特性清单里的 ☆；产品特性、过程特性）
     */
    record ParamView(long id, ParamType paramType, String code, Map<String, String> names, ParamDataType dataType,
                     String unit, Integer decimals, boolean required, boolean judge, boolean spc, ParamSource source,
                     CollectMode collectMode, String settingCode, boolean special, int sortOrder, String remark) {
    }

    /**
     * 工序的 NG 代码（标准不良代码，各设备型号共用）。
     *
     * @param definition    不良定义：什么样算这个不良
     * @param handling      处理措施
     * @param guideDocument 指导文件：文件编号或链接
     */
    record NgView(long id, String code, Map<String, String> names, String definition, String handling,
                  String guideDocument, String remark) {
    }

    /** NG 代码随工序一起保存：带 {@code id} 的是改已有的，不带的是新增，请求里没有的删除。字段含义见 {@link NgView}。 */
    record NgInput(
            Long id,
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.operation.codeInvalid}") String code,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 100) String> names,
            @Size(max = 500) String definition,
            @Size(max = 500) String handling,
            @Size(max = 200) String guideDocument,
            @Size(max = 500) String remark) {
    }

    /** 做这道工序的工位（只读，在工厂结构里维护）。 */
    @Schema(name = "OperationStationRef")
    record StationRef(long id, String code, String name, String lineCode, String lineName, DataStatus status) {
    }

    /**
     * 参数随工序一起保存：带 {@code id} 的是改已有参数，不带的是新增，请求里没有的已有参数会被删除。
     * 同一类参数按请求里的先后排序。只对某类参数有意义的字段，其他类填了也不保存。
     *
     * @param unit 单位：业务字典 masterdata.paramUnit 的值，只有数值有
     */
    record ParamInput(
            Long id,
            @NotNull ParamType paramType,
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.operation.codeInvalid}") String code,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 100) String> names,
            @NotNull ParamDataType dataType,
            @Size(max = 64) String unit,
            @Min(0) @Max(6) Integer decimals,
            Boolean required,
            Boolean judge,
            Boolean spc,
            ParamSource source,
            CollectMode collectMode,
            @Size(max = 64) String settingCode,
            Boolean special,
            @Size(max = 500) String remark) {
    }

    /**
     * 名称是"启用前必填"（草稿可以先空着）。
     *
     * @param areaId   所属工段（可以不填）
     * @param polarity 极性，不填就是"不区分"
     * @param activate 为真时"保存并启用"，否则保存为草稿
     */
    record CreateOperation(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.operation.codeInvalid}") String code,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 100) String> names,
            Long areaId,
            Polarity polarity,
            Boolean reportPoint,
            Boolean codingPoint,
            @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) List<@Valid @NotNull ParamInput> params,
            @Size(max = 500) List<@Valid @NotNull NgInput> ngCodes,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 编码只有草稿能改；启用过的工序，已有参数的编码、类型、数据类型不能改（生产数据已经按它记录）。 */
    record UpdateOperation(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.operation.codeInvalid}") String code,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 100) String> names,
            Long areaId,
            Polarity polarity,
            Boolean reportPoint,
            Boolean codingPoint,
            @NotNull @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) List<@Valid @NotNull ParamInput> params,
            /** NG 代码；不传 = 不改 */
            @Size(max = 500) List<@Valid @NotNull NgInput> ngCodes,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /** 工序表单选工段用（不要求工厂结构的查看权限）：全部工段，草稿和停用的也返回，由前端标出状态。 */
    record AreaOption(long id, String code, String name, DataStatus status) {
    }

    /** 下拉框用（例如工位选工序）：启用的工序。 */
    record OperationOption(long id, String code, Map<String, String> names, Polarity polarity) {
    }

    /**
     * @param created 新增了几条（工序导入是工序，参数导入是参数）
     * @param updated 更新了几条
     * @param errors  校验错误；有错误时整批不导入
     */
    @Schema(name = "OperationImportResult")
    record ImportResult(int created, int updated, List<String> errors) {
    }
}
