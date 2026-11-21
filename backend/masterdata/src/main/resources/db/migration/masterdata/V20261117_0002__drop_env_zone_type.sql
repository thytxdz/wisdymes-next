-- 区域不再分类型（2026-11-17 用户决定：区域类型没有业务价值）。业务字典 masterdata.envZoneType 也一起去掉。
alter table masterdata.env_zone drop column zone_type;
delete from platform.dict_value where dict_code = 'masterdata.envZoneType';
