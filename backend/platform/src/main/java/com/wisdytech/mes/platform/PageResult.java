package com.wisdytech.mes.platform;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;
import java.util.function.Function;

/**
 * 分页查询的统一返回格式。页码从 1 开始。
 * <p>
 * 都用 int：long 在接口里会变成字符串（见 LongAsStringConfig），总数超过 int 上限时按上限显示。
 */
public record PageResult<T>(List<T> items, int total, int page, int size) {

    public PageResult(List<T> items, long total, long page, long size) {
        this(items, (int) Math.min(total, Integer.MAX_VALUE), (int) page, (int) size);
    }

    public static <E, T> PageResult<T> of(IPage<E> page, Function<E, T> mapper) {
        return new PageResult<>(page.getRecords().stream().map(mapper).toList(),
                page.getTotal(), page.getCurrent(), page.getSize());
    }
}
