package com.wisdytech.mes.masterdata.bom;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * BOM 接口的入参和出参。
 */
final class BomDtos {

    /** 版本号只允许字母、数字、点、横线、下划线，例如 A01、V1.2。 */
    static final String REVISION_PATTERN = "^[A-Za-z0-9._-]+$";

    private BomDtos() {
    }

    /**
     * 列表里 {@code items} 为空，只有 {@code itemCount}；取单条时才带行。
     *
     * @param current 是不是"当前使用"的版本：同一产品 + 用途里，已启用、生效日期不晚于今天的版本中最新的那个
     * @param missing 启用前必填、但还没填的内容
     */
    record BomView(long id, long materialId, String materialCode, String materialName, String materialSpec,
                   BomUsage usage, String revision, BigDecimal baseQuantity, String baseUnit,
                   LocalDate effectiveDate, DataStatus status, BomSource source, boolean current,
                   List<String> missing, int itemCount, List<ItemView> items, String remark,
                   Map<String, Object> ext, int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * @param standardQuantity 标准用量 = 理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)，不含固定损耗；没填理论用量时为空
     */
    record ItemView(int lineNo, Long operationId, String operationCode, Map<String, String> operationNames,
                    DataStatus operationStatus, long materialId, String materialCode, String materialName,
                    String materialType, DataStatus materialStatus, BigDecimal quantity, String unit,
                    BigDecimal processLoss, BigDecimal operationalLoss, BigDecimal fixedLoss,
                    BigDecimal standardQuantity, boolean allowMix, String remark, List<AlternateView> alternates) {
    }

    /** @param priority 优先级，1 最先用（就是替代料在列表里的顺序） */
    record AlternateView(int priority, long materialId, String materialCode, String materialName,
                         DataStatus materialStatus, BigDecimal quantity, String unit, BigDecimal processLoss,
                         BigDecimal operationalLoss, BigDecimal fixedLoss, BigDecimal standardQuantity,
                         String remark) {
    }

    /**
     * 一行主料。工序、理论用量、单位是"启用前必填"，草稿可以先空着。
     *
     * @param quantity        理论用量：每产出"基本数量"个父项需要多少（单位 {@code unit}）
     * @param processLoss     工艺损耗率（%），0 ≤ x &lt; 100
     * @param operationalLoss 生产损耗率（%），0 ≤ x &lt; 100
     * @param fixedLoss       固定损耗：每张工单一次，单位同 {@code unit}
     * @param allowMix        替代料能不能和主料（或替代料之间）在同一批里混用
     * @param alternates      替代料，按优先级排列（第一个优先级 1）
     */
    record ItemInput(
            Long operationId,
            @NotNull Long materialId,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 6) BigDecimal quantity,
            @Size(max = 16) String unit,
            @DecimalMin("0") @DecimalMax(value = "100", inclusive = false) @Digits(integer = 3, fraction = 2) BigDecimal processLoss,
            @DecimalMin("0") @DecimalMax(value = "100", inclusive = false) @Digits(integer = 3, fraction = 2) BigDecimal operationalLoss,
            @DecimalMin("0") @Digits(integer = 12, fraction = 6) BigDecimal fixedLoss,
            Boolean allowMix,
            @Size(max = 500) String remark,
            @Size(max = 20) List<@Valid @NotNull AlternateInput> alternates) {
    }

    /** 替代料，字段含义同 {@link ItemInput}。理论用量、单位启用前必填。 */
    record AlternateInput(
            @NotNull Long materialId,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 6) BigDecimal quantity,
            @Size(max = 16) String unit,
            @DecimalMin("0") @DecimalMax(value = "100", inclusive = false) @Digits(integer = 3, fraction = 2) BigDecimal processLoss,
            @DecimalMin("0") @DecimalMax(value = "100", inclusive = false) @Digits(integer = 3, fraction = 2) BigDecimal operationalLoss,
            @DecimalMin("0") @Digits(integer = 12, fraction = 6) BigDecimal fixedLoss,
            @Size(max = 500) String remark) {
    }

    /**
     * 行和替代料随表头整体保存。基本单位、生效日期、行的工序 / 用量 / 单位是"启用前必填"。
     *
     * @param baseQuantity 基本数量，不填等于 1
     * @param activate     为真时"保存并启用"
     */
    record CreateBom(
            @NotNull Long materialId,
            @NotNull BomUsage usage,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.bom.revisionInvalid}") String revision,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 6) BigDecimal baseQuantity,
            @Size(max = 16) String baseUnit,
            LocalDate effectiveDate,
            @NotNull @Size(max = 500) List<@Valid @NotNull ItemInput> items,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 草稿、启用、停用的都能改（2026-11-21 决策：和 ERP 同版本覆盖一致），改动记变更记录。产品和用途不能改。 */
    record UpdateBom(
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.bom.revisionInvalid}") String revision,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 6) BigDecimal baseQuantity,
            @Size(max = 16) String baseUnit,
            LocalDate effectiveDate,
            @NotNull @Size(max = 500) List<@Valid @NotNull ItemInput> items,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 复制为新版本（草稿），用途不变，生效日期是今天。
     *
     * @param materialId 复制给哪个产品，不填 = 同一个产品（例如新产品 B 照着产品 A 的 BOM 改）
     */
    record CopyBom(
            Long materialId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.bom.revisionInvalid}") String revision) {
    }

    /**
     * 编辑页面要选的东西。草稿和停用的也返回，由前端标出状态；启用时才要求都是启用的。
     * 物料一次全部返回（产品 + 采购件），以后物料很多时再改成按关键字查询。
     */
    @Schema(name = "BomFormOptions")
    record FormOptions(List<MaterialOption> materials, List<OperationOption> operations, List<UnitOption> units) {
    }

    /**
     * @param type       物料类型：PRODUCT 产品（成品、半成品）、PURCHASED 物料
     * @param unit       基本单位
     * @param bomUnit    BOM 默认单位，为空表示用基本单位
     * @param extraUnits 物料自己维护了换算的单位（跨类别，例如卷、桶）
     */
    @Schema(name = "BomMaterialOption")
    record MaterialOption(long id, String code, String name, String spec, String type, DataStatus status,
                          String unit, String bomUnit, List<String> extraUnits) {
    }

    @Schema(name = "BomOperationOption")
    record OperationOption(long id, String code, Map<String, String> names, DataStatus status) {
    }

    /** @param category 类别；同类别（不是包装类）的单位之间自动换算 */
    @Schema(name = "BomUnitOption")
    record UnitOption(String code, Map<String, String> names, String category, DataStatus status) {
    }

    /**
     * 多层展开的一个节点。
     *
     * @param quantity 做 1 个顶层产品（顶层 BOM 基本单位）需要多少（单位 {@code unit}），损耗一层层算进去，不含固定损耗
     * @param bomId    半成品当前使用的 BOM，没有时为空
     * @param noBom    产品类子项还没有当前使用的 BOM
     * @param error    算不出来的原因（例如单位换算不了），翻译键
     */
    record TreeNode(long materialId, String materialCode, String materialName, String materialType,
                    String operationCode, BigDecimal quantity, String unit, Long bomId, String bomRevision,
                    boolean noBom, String error, List<TreeNode> children) {
    }

    /**
     * 一条变更记录。
     *
     * @param action CREATE、COPY、UPDATE、ACTIVATE、DEACTIVATE
     */
    record ChangeView(String action, BomSource source, List<Change> changes, String changedBy,
                      OffsetDateTime changedAt) {
    }

    /**
     * 改了什么。
     *
     * @param target 改的是哪里：HEADER 表头，或 "行号/物料编码"、"行号/物料编码/替代料编码"
     * @param field  字段名（接口字段名）；ADDED / REMOVED 表示整行新增或删除
     */
    record Change(String target, String field, String before, String after) {
    }
}
