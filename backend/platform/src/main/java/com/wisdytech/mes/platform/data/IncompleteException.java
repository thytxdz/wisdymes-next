package com.wisdytech.mes.platform.data;

import com.wisdytech.mes.platform.BusinessException;

import java.util.List;

/**
 * 数据没有填完，不能启用（见 {@link Completeness}）。由统一的错误处理翻译：
 * 单条时错误码 {@code platform.data.incomplete}，逐个字段提示"启用前必须填写"；
 * 多条时错误码 {@code platform.data.incompleteBatch}，提示里逐条列出缺少的字段名称。
 */
public class IncompleteException extends BusinessException {

    /**
     * @param code 数据的编码；单条保存时为 null
     */
    public record Record(String code, List<Completeness.Missing> missing) {
    }

    private final transient List<Record> records;

    IncompleteException(List<Record> records) {
        super(records.size() == 1 && records.getFirst().code() == null
                ? "platform.data.incomplete" : "platform.data.incompleteBatch");
        this.records = List.copyOf(records);
    }

    public List<Record> getRecords() {
        return records;
    }
}
