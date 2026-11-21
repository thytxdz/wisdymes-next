package com.wisdytech.mes.masterdata.materialgroup;

import com.wisdytech.mes.masterdata.material.MaterialType;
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
 * 物料组接口的入参和出参。
 */
final class MaterialGroupDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private MaterialGroupDtos() {
    }

    /**
     * 接口返回平铺的全部物料组，前端按 {@code parentId} 拼成树。
     *
     * @param materialType          只有顶层组有（自己填的）
     * @param effectiveMaterialType 实际的物料类型：顶层组是自己的，子组继承顶层组的
     * @param missing               启用前必填、但还没填的字段
     */
    record MaterialGroupView(long id, String code, String name, Long parentId, MaterialType materialType,
                             MaterialType effectiveMaterialType, int sortOrder, DataStatus status,
                             List<String> missing, String remark, Map<String, Object> ext, int version,
                             String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * 名称、顶层组的物料类型是"启用前必填"。
     *
     * @param parentId     上级物料组，为空表示顶层
     * @param materialType 物料类型，只有顶层组填（子组继承，填了也不保存）
     * @param activate     为真时"保存并启用"，否则保存为草稿
     */
    record CreateMaterialGroup(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.materialGroup.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long parentId,
            MaterialType materialType,
            @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 编码、上级、物料类型只有草稿能改：启用后物料已经按它带出了物料类型。 */
    record UpdateMaterialGroup(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.materialGroup.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long parentId,
            MaterialType materialType,
            @NotNull @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
