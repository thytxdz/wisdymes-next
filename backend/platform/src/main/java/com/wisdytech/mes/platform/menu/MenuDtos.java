package com.wisdytech.mes.platform.menu;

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
 * 菜单定制接口的入参和出参。
 */
final class MenuDtos {

    static final String KEY_PATTERN = "^[a-z][a-zA-Z0-9._-]{0,99}$";

    private MenuDtos() {
    }

    /**
     * 一个菜单的定制。
     *
     * @param titles    改过的名称，键是语言（zh-CN、en-US），没改的语言不出现
     * @param sortOrder 改过的显示顺序（数字小的在前），为空表示用代码里的默认顺序
     * @param parentKey 移到哪个分组下，为空表示用代码里的默认分组（只对菜单项有效）
     */
    record MenuOverrideView(String menuKey, Map<String, String> titles, boolean hidden, Integer sortOrder,
                            String parentKey, int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * 行内编辑后一次保存的多行。
     *
     * @param version 打开页面时读到的版本号；之前没改过的菜单传 null
     */
    record MenuOverrideRow(
            @NotBlank @Pattern(regexp = KEY_PATTERN) String menuKey,
            @NotNull Map<String, @Size(max = 50) String> titles,
            boolean hidden,
            @Min(0) @Max(99999) Integer sortOrder,
            @Pattern(regexp = KEY_PATTERN) String parentKey,
            Integer version) {
    }

    record SaveMenuOverrides(@NotNull @Size(max = 500) List<@Valid MenuOverrideRow> rows) {
    }

    /** 恢复默认：删除这些菜单的定制；为空表示全部恢复。 */
    record ResetMenuOverrides(@NotNull List<@NotBlank String> keys) {
    }

    /** 导出文件的内容，导入时原样提交。 */
    record MenuOverrideFile(@NotNull Integer formatVersion, @NotNull @Size(max = 500) List<@Valid MenuOverrideRow> rows) {
    }
}
