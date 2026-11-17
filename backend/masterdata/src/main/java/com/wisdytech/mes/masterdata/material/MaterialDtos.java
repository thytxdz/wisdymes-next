package com.wisdytech.mes.masterdata.material;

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

    record MaterialView(long id, String code, String name, String spec, MaterialType type, String unit,
                        DataStatus status, String remark, Map<String, Object> ext, int version,
                        String updatedBy, OffsetDateTime updatedAt) {

        static MaterialView of(Material m) {
            return new MaterialView(m.getId(), m.getCode(), m.getName(), m.getSpec(), m.getMaterialType(),
                    m.getUnit(), m.getStatus(), m.getRemark(), m.getExt(),
                    m.getVersion(), m.getUpdatedBy(), m.getUpdatedAt());
        }
    }

    /**
     * @param keyword 按编码或名称模糊查找
     * @param page    页码，从 1 开始
     */
    record MaterialSearch(String keyword, MaterialType type, DataStatus status,
                          @Min(1) Integer page, @Min(1) @Max(500) Integer size) {

        MaterialSearch {
            page = page == null ? 1 : page;
            size = size == null ? 20 : size;
        }
    }

    /**
     * @param activate 为真时"保存并启用"，否则保存为草稿
     */
    record CreateMaterial(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.material.codeInvalid}") String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 200) String spec,
            @NotNull MaterialType type,
            @NotBlank @Size(max = 16) String unit,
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
            @NotBlank @Size(max = 200) String name,
            @Size(max = 200) String spec,
            @NotNull MaterialType type,
            @NotBlank @Size(max = 16) String unit,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 导入结果。有任何一行出错时整批不导入，{@code created} 和 {@code updated} 都是 0。
     */
    record ImportResult(int created, int updated, List<String> errors) {
    }
}
