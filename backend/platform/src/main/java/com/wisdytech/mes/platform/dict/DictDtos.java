package com.wisdytech.mes.platform.dict;

import com.wisdytech.mes.platform.Dictionary;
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
 * 字典配置接口的入参和出参。
 */
final class DictDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private DictDtos() {
    }

    /**
     * @param valueCount 系统字典是值的个数；业务字典是未删除的值的个数
     * @param canEdit    当前用户能不能修改这个字典
     */
    record DictView(String code, String name, String hint, Dictionary.Kind kind, String module, String moduleName,
                    int valueCount, boolean canEdit) {
    }

    /**
     * 系统字典的一个值。
     *
     * @param defaultNames 代码里的默认名称（各语言）
     * @param names        客户改过的名称（各语言），没改过的语言不出现
     * @param version      改过时的版本号，没改过时为 null
     */
    record SystemValueView(String value, Map<String, String> defaultNames, Map<String, String> names,
                           Integer version) {
    }

    /** 行内编辑系统字典的显示名称：一次保存多行。名称都留空表示恢复默认。 */
    record SaveSystemLabels(@NotNull @Size(max = 500) List<@Valid SystemLabelRow> rows) {
    }

    record SystemLabelRow(@NotBlank String value, @NotNull Map<String, @Size(max = 100) String> names,
                          Integer version) {
    }

    /** @param missing 启用前必填、但还没填的字段（草稿才可能有） */
    record BusinessValueView(long id, String code, Map<String, String> names, int sortOrder, DataStatus status,
                             List<String> missing, String remark, int version, String updatedBy,
                             OffsetDateTime updatedAt) {
    }

    /**
     * @param names    各语言的名称；启用前至少要填一种（草稿可以先不填）
     * @param activate 为真时"保存并启用"，否则是草稿
     */
    record CreateBusinessValue(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.dict.codeInvalid}") String code,
            @NotNull Map<String, @Size(max = 100) String> names,
            @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) String remark,
            Boolean activate) {
    }

    record UpdateBusinessValue(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.dict.codeInvalid}") String code,
            @NotNull Map<String, @Size(max = 100) String> names,
            @NotNull @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) String remark,
            @NotNull Integer version) {
    }
}
