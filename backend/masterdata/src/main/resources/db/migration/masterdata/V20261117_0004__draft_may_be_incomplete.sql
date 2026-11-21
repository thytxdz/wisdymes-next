-- 启用前必填（2026-11-17 决策）：草稿可以先不填完必填项，启用时必须填全。
-- 必填的列改成允许为空，但"不是草稿时不能为空"由约束保证。
alter table masterdata.material
    alter column name drop not null,
    alter column material_type drop not null,
    alter column unit drop not null,
    add constraint ck_material_complete
        check (status = 'DRAFT' or (name is not null and material_type is not null and unit is not null));

-- 工厂结构：名称；产线的产线类型、工位所在的车间。只对某种节点有意义的字段，其他节点仍然必须为空。
alter table masterdata.plant_unit
    alter column name drop not null,
    drop constraint ck_plant_unit_workshop,
    drop constraint ck_plant_unit_line_type,
    add constraint ck_plant_unit_workshop check (kind = 'STATION' or workshop_id is null),
    add constraint ck_plant_unit_line_type check (kind = 'LINE' or line_type is null),
    add constraint ck_plant_unit_complete check (status = 'DRAFT' or (name is not null
        and (kind <> 'LINE' or line_type is not null) and (kind <> 'STATION' or workshop_id is not null)));

alter table masterdata.env_zone
    alter column name drop not null,
    add constraint ck_env_zone_complete check (status = 'DRAFT' or name is not null);
