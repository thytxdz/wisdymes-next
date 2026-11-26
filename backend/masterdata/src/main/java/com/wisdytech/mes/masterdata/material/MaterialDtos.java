package com.wisdytech.mes.masterdata.material;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 物料接口的入参和出参。接口只收发这些记录类型，不直接暴露数据库实体。
 */
final class MaterialDtos {

    /**
     * 物料编码只允许字母、数字、点、横线、下划线，避免条码打印和设备对接时出问题。
     * 校验提示写成 {@code {翻译键}}，从模块的 messages 文件里按用户语言取，不要用默认的英文正则提示。
     */
    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private MaterialDtos() {
    }

    /**
     * @param groupId     物料组
     * @param type        物料类型，由物料组（顶层组）带出，不能直接改
     * @param unit        基本单位（计量单位编码）
     * @param revision    物料版本（ERP 物料 / 图纸版本），非必填
     * @param stockUnit   库存默认单位，为空表示用基本单位
     * @param bomUnit     BOM 默认单位，为空表示用基本单位
     * @param conversions 物料自己的换算（跨类别时）
     * @param missing     启用前必填、但还没填的字段（草稿才可能有），为空表示已经填全。前端据此显示"待补充"
     */
    record MaterialView(long id, String code, String name, String spec, String revision, Long groupId, String groupCode,
                        String groupName, MaterialType type, String unit,
                        String stockUnit, String bomUnit, List<Conversion> conversions,
                        List<MaterialSuppliers.SupplierRef> suppliers, DataStatus status,
                        List<String> missing, String remark, Map<String, Object> ext, int version,
                        String updatedBy, OffsetDateTime updatedAt) {

        static MaterialView of(Material m, MaterialGroups.GroupRef group, List<Conversion> conversions,
                               List<MaterialSuppliers.SupplierRef> suppliers) {
            return new MaterialView(m.getId(), m.getCode(), m.getName(), m.getSpec(), m.getRevision(), m.getGroupId(),
                    group == null ? null : group.code(), group == null ? null : group.name(), m.getMaterialType(),
                    m.getUnit(), m.getStockUnit(), m.getBomUnit(), conversions, suppliers, m.getStatus(),
                    MaterialService.completeness(m).missingFields(), m.getRemark(), m.getExt(), m.getVersion(),
                    m.getUpdatedBy(), m.getUpdatedAt());
        }
    }

    /**
     * 物料自己的单位换算：1 个 {@code unit} 等于 {@code factor} 个基本单位。例如铜箔基本单位是 m，1 卷 = 1200 m。
     */
    record Conversion(
            @NotBlank @Size(max = 16) String unit,
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 14, fraction = 10) BigDecimal factor) {
    }

    /**
     * @param keyword 按编码或名称模糊查找
     * @param groupId 只查这个物料组（含下级组）的物料
     * @param types   只查这几种类型。"产品"页面传产品，"物料"页面传物料和工装（2026-11-17 决策：数据是一张表，页面分两个入口）
     * @param page    页码，从 1 开始
     */
    record MaterialSearch(String keyword, MaterialType type, List<MaterialType> types, Long groupId, DataStatus status,
                          @Min(1) Integer page, @Min(1) @Max(500) Integer size) {

        MaterialSearch {
            page = page == null ? 1 : page;
            size = size == null ? 20 : size;
        }
    }

    /**
     * 名称、物料组、计量单位是"启用前必填"：草稿可以先空着，启用时必须填全（见 {@code Completeness}），
     * 所以这里不加 {@code @NotBlank}；编码任何时候都必填。
     *
     * @param groupId     物料组（物料类型由它的顶层组带出，不直接填）
     * @param unit        基本单位（启用的计量单位编码）
     * @param stockUnit   库存默认单位：和基本单位同类别的单位，或者在 conversions 里换算过的单位；不填就是基本单位
     * @param bomUnit     BOM 默认单位，规则同上
     * @param conversions 物料自己的换算，只填和基本单位不同类别的单位；为 null 表示不改（导入时）
     * @param supplierIds 物料的供应商（可以多个）；为 null 表示不改，空列表表示清空。新加的必须是启用的供应商
     * @param activate    为真时"保存并启用"，否则保存为草稿
     */
    record CreateMaterial(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.material.codeInvalid}") String code,
            @Size(max = 200) String name,
            @Size(max = 200) String spec,
            @Size(max = 16) String revision,
            Long groupId,
            @Size(max = 16) String unit,
            @Size(max = 16) String stockUnit,
            @Size(max = 16) String bomUnit,
            @Size(max = 50) List<@Valid Conversion> conversions,
            @Size(max = 50) List<@NotNull Long> supplierIds,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /**
     * @param code    只有草稿状态能改编码；启用后传原来的编码
     * @param version 打开编辑时读到的版本号。保存时如果别人已经改过，会提示刷新，而不是悄悄覆盖别人的修改
     */
    record UpdateMaterial(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.material.codeInvalid}") String code,
            @Size(max = 200) String name,
            @Size(max = 200) String spec,
            @Size(max = 16) String revision,
            Long groupId,
            @Size(max = 16) String unit,
            @Size(max = 16) String stockUnit,
            @Size(max = 16) String bomUnit,
            @Size(max = 50) List<@Valid Conversion> conversions,
            @Size(max = 50) List<@NotNull Long> supplierIds,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 导入结果。有任何一行出错时整批不导入，{@code created} 和 {@code updated} 都是 0。
     */
    @Schema(name = "MaterialImportResult")
    record ImportResult(int created, int updated, List<String> errors) {
    }
}
