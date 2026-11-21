package com.wisdytech.mes.platform.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 启用前必填（2026-11-17 决策）：草稿可以先不填完必填项，启用时（以及修改启用、停用的数据时）必须填全。
 * <ul>
 *   <li>编码、类型、树上的上级这些"身份和位置"字段任何时候都必填，由接口的校验注解检查；</li>
 *   <li>其他必填项（名称、计量单位……）在入参上不加 {@code @NotBlank}，改由业务代码用本类检查；</li>
 *   <li>填了的内容任何时候都要对（长度、格式、范围照常检查）。</li>
 * </ul>
 * 草稿不能被引用，所以草稿不完整不影响任何业务。数据库里也有约束："不是草稿时不能为空"。
 * <p>
 * 用法：每个功能写一个静态方法列出"启用前必填"的字段，保存、启用时调用：
 * <pre>{@code
 * static Completeness completeness(Material m) {
 *     return Completeness.check()
 *             .require("name", "masterdata.material.field.name", m.getName())
 *             .require("unit", "masterdata.material.field.unit", m.getUnit());
 * }
 * }</pre>
 * 查看接口返回 {@link #missingFields()}，前端据此显示"待补充"。
 */
public final class Completeness {

    /**
     * 缺少的一个字段。
     *
     * @param field    字段名，和接口入参的字段名一致，前端把提示显示在对应输入框下面
     * @param labelKey 字段名称的翻译键，批量启用时拼进提示里
     */
    public record Missing(String field, String labelKey) {
    }

    private final List<Missing> missing = new ArrayList<>();

    private Completeness() {
    }

    public static Completeness check() {
        return new Completeness();
    }

    /** 值为 null、空白字符串、空集合时算没填。 */
    public Completeness require(String field, String labelKey, Object value) {
        boolean empty = value == null
                || value instanceof CharSequence s && s.toString().isBlank()
                || value instanceof Collection<?> c && c.isEmpty()
                || value instanceof Map<?, ?> m && m.isEmpty();
        if (empty) {
            missing.add(new Missing(field, labelKey));
        }
        return this;
    }

    public boolean complete() {
        return missing.isEmpty();
    }

    public List<Missing> missing() {
        return List.copyOf(missing);
    }

    /** 缺少的字段名，查看接口返回给前端（为空表示已经填全）。 */
    public List<String> missingFields() {
        return missing.stream().map(Missing::field).toList();
    }

    /**
     * 单条保存时检查：不是草稿就必须填全，否则接口返回 400，逐个字段提示"启用前必须填写"。
     *
     * @param status 保存后的状态
     */
    public void requireIfNotDraft(DataStatus status) {
        if (status != DataStatus.DRAFT && !complete()) {
            throw new IncompleteException(List.of(new IncompleteException.Record(null, missing())));
        }
    }

    /**
     * 批量启用时收集每一条的检查结果：只要有一条不完整，整批都不启用，并逐条列出缺什么。
     */
    public static Batch batch() {
        return new Batch();
    }

    public static final class Batch {

        private final List<IncompleteException.Record> records = new ArrayList<>();

        private Batch() {
        }

        /** @param code 这条数据的编码，提示里用它指出是哪一条 */
        public Batch add(String code, Completeness completeness) {
            if (!completeness.complete()) {
                records.add(new IncompleteException.Record(code, completeness.missing()));
            }
            return this;
        }

        public void orThrow() {
            if (!records.isEmpty()) {
                throw new IncompleteException(records);
            }
        }
    }
}
