package com.wisdytech.mes.platform.coderule;

import com.wisdytech.mes.platform.CodeFormat;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 编码规则接口的入参和出参。
 */
final class CodeRuleDtos {

    private CodeRuleDtos() {
    }

    /**
     * @param overridden 客户改过格式（可以恢复默认）
     * @param preview    按当前格式，下一个编号会是什么（不占号）
     */
    record CodeRuleView(String code, String name, String hint, String module, String moduleName, boolean canEdit,
                        CodeFormat defaultFormat, CodeFormat format, boolean overridden, Integer version,
                        String preview, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * @param version 打开页面时读到的版本号；没改过时为 null
     */
    record SaveCodeFormat(@NotNull CodeFormat format, Integer version) {
    }

    record PreviewRequest(@NotNull CodeFormat format) {
    }

    record PreviewResult(String next, List<String> following) {
    }
}
