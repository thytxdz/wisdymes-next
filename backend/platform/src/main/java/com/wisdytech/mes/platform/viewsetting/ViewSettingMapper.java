package com.wisdytech.mes.platform.viewsetting;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface ViewSettingMapper extends BaseMapper<ViewSetting> {

    /**
     * 有就更新，没有就新增（SQL 见 mapper/platform/ViewSettingMapper.xml）。
     * 用数据库的 on conflict 一步完成，多个实例同时保存也不会冲突。
     */
    void upsert(@Param("s") ViewSetting setting, @Param("json") String settingsJson);
}
