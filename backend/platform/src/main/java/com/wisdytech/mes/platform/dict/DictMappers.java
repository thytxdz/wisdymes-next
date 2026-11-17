package com.wisdytech.mes.platform.dict;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 字典的两张表。 */
final class DictMappers {

    private DictMappers() {
    }

    @Mapper
    interface DictValueMapper extends BaseMapper<DictValue> {
    }

    @Mapper
    interface DictLabelOverrideMapper extends BaseMapper<DictLabelOverride> {
    }
}
