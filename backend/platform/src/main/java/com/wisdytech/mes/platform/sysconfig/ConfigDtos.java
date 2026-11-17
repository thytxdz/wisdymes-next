package com.wisdytech.mes.platform.sysconfig;

import com.wisdytech.mes.platform.ConfigItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 系统配置接口的入参和出参。
 */
final class ConfigDtos {

    private ConfigDtos() {
    }

    /**
     * 一组配置，名称都已按用户语言翻译。
     *
     * @param canEdit 当前用户能不能修改这组配置
     */
    record ConfigGroupView(String code, String label, boolean standalone, boolean canEdit,
                           List<ConfigSectionView> sections) {
    }

    record ConfigSectionView(String code, String label, List<ConfigItemView> items) {
    }

    /**
     * @param value      当前值（改过就是改过的值，否则是默认值）
     * @param overridden 是否改过（改过的可以"恢复默认"）
     * @param version    改过时是数据库里的版本号，保存时带回来；没改过时为 null
     */
    record ConfigItemView(String key, String label, String hint, ConfigItem.Type type, Object value,
                          Object defaultValue, Integer min, Integer max, List<OptionView> options,
                          boolean overridden, Integer version, String updatedBy, OffsetDateTime updatedAt) {
    }

    record OptionView(String value, String label) {
    }

    /**
     * 保存一组配置里改动的项。
     */
    record UpdateConfig(@NotEmpty List<@Valid ChangedItem> items) {
    }

    /**
     * @param version 打开页面时读到的版本号；没改过的配置项传 null
     */
    record ChangedItem(@NotBlank String key, Object value, Integer version) {
    }

    /** 恢复默认：删除这些配置项改过的值。 */
    record ResetConfig(@NotEmpty List<@NotBlank String> keys) {
    }
}
