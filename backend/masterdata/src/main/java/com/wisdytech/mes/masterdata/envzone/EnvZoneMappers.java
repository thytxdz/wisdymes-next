package com.wisdytech.mes.masterdata.envzone;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

final class EnvZoneMappers {

    private EnvZoneMappers() {
    }

    @Mapper
    interface EnvZoneMapper extends BaseMapper<EnvZone> {
    }

    @Mapper
    interface EnvZoneStationMapper extends BaseMapper<EnvZoneStation> {
    }
}
