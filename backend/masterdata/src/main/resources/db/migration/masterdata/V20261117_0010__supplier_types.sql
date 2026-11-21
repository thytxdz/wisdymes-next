-- 供应商类型和物料类型对齐（2026-11-18 决策）：
--   物料类型 TOOLING 工装 改成 TOOLING_SPARE 工装备件，备件（预置物料组 SPARE）从"物料"搬到"工装备件"；
--   供应商类型改成系统字典，只有 MATERIAL 物料、EQUIPMENT 设备、TOOLING_SPARE 工装备件，一个供应商可以有多个；
--   物料只能新关联类型对得上的供应商（物料 → 物料类供应商，工装备件 → 工装备件类供应商），产品不关联供应商。
-- "要不要按个建台账"不再由物料类型决定，以后做设备模块时在物料组上加开关。

-- 1. 物料类型改名，备件搬到工装备件
alter table masterdata.material drop constraint ck_material_type;
alter table masterdata.material_group drop constraint ck_material_group_type;
update masterdata.material set material_type = 'TOOLING_SPARE' where material_type = 'TOOLING';
update masterdata.material_group set material_type = 'TOOLING_SPARE' where material_type = 'TOOLING';
update masterdata.material_group set material_type = 'TOOLING_SPARE' where code = 'SPARE' and parent_id is null;
-- SPARE 组和它下面所有子组里的物料，类型跟着改
with recursive tree as (
    select id from masterdata.material_group where code = 'SPARE' and parent_id is null
    union all
    select g.id from masterdata.material_group g join tree t on g.parent_id = t.id
)
update masterdata.material set material_type = 'TOOLING_SPARE' where group_id in (select id from tree);
alter table masterdata.material add constraint ck_material_type
    check (material_type in ('PRODUCT', 'PURCHASED', 'TOOLING_SPARE'));
alter table masterdata.material_group add constraint ck_material_group_type
    check (material_type in ('PRODUCT', 'PURCHASED', 'TOOLING_SPARE'));
comment on column masterdata.material.material_type is '物料类型，由物料组（顶层组）自动带出：PRODUCT 产品、PURCHASED 物料、TOOLING_SPARE 工装备件';
comment on column masterdata.material_group.material_type is '物料类型（只有顶层组填，子组继承）：PRODUCT 产品、PURCHASED 物料、TOOLING_SPARE 工装备件';

-- 2. 供应商类型：多选，单独一张表
create table masterdata.supplier_type (
    supplier_id   bigint      not null references masterdata.supplier (id),
    supplier_type varchar(32) not null,
    primary key (supplier_id, supplier_type),
    constraint ck_supplier_type check (supplier_type in ('MATERIAL', 'EQUIPMENT', 'TOOLING_SPARE'))
);
create index ix_supplier_type_type on masterdata.supplier_type (supplier_type);
comment on table masterdata.supplier_type is '供应商类型（一个供应商可以有多个）：MATERIAL 物料、EQUIPMENT 设备、TOOLING_SPARE 工装备件';

-- 旧的业务字典值合并：原材料、辅材、劳保 → 物料
insert into masterdata.supplier_type (supplier_id, supplier_type)
select id, case when supplier_type in ('EQUIPMENT', 'TOOLING_SPARE') then supplier_type else 'MATERIAL' end
from masterdata.supplier where supplier_type is not null;
alter table masterdata.supplier drop column supplier_type;
