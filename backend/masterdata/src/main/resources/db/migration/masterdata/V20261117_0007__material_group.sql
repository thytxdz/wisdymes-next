-- 物料类型和物料组（2026-11-17 决策，叫法参照 SAP 的 Material Type / Material Group）：
--   物料类型：系统固定，决定"系统怎么管它"——FINISHED 成品、SEMI_FINISHED 半成品、PURCHASED 物料（采购件，
--            原材料、辅料、包材、备件都是）、TOOLING 工装（到货后按个建工装台账）；
--   物料组：  客户自己维护的一棵树，用来分组（仓库能放哪些、查询筛选、以后挂管控规则），对应 ISA-95 的 Material Class。
-- 只有顶层物料组选物料类型，下面的子组继承；物料上只选物料组，物料类型自动带出（material.material_type 是冗余列，方便按类型查询）。

create table masterdata.material_group (
    id            bigint primary key default platform.next_id(),
    code          varchar(64)  not null,
    name          varchar(200),
    parent_id     bigint references masterdata.material_group (id),
    material_type varchar(32),
    sort_order    int          not null default 0,
    status        varchar(16)  not null default 'DRAFT',
    remark        varchar(500),
    ext           jsonb        not null default '{}',
    version       int          not null default 0,
    deleted       boolean      not null default false,
    created_by    varchar(64)  not null,
    created_at    timestamptz  not null,
    updated_by    varchar(64)  not null,
    updated_at    timestamptz  not null,
    constraint ck_material_group_type check (material_type in ('FINISHED', 'SEMI_FINISHED', 'PURCHASED', 'TOOLING')),
    constraint ck_material_group_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    -- 只有顶层组有物料类型，子组继承
    constraint ck_material_group_type_root check (parent_id is null or material_type is null),
    -- 启用前必填：名称；顶层组还要有物料类型
    constraint ck_material_group_complete check (status = 'DRAFT'
        or (name is not null and (parent_id is not null or material_type is not null)))
);
create unique index uk_material_group_code on masterdata.material_group (code) where not deleted;
create index ix_material_group_parent on masterdata.material_group (parent_id);

comment on table masterdata.material_group is '物料组（客户维护的分类树，对应 ISA-95 Material Class）';
comment on column masterdata.material_group.code is '编码，建议和 ERP 的物料组编码一致；启用后不能修改';
comment on column masterdata.material_group.material_type is '物料类型（只有顶层组填，子组继承）：FINISHED 成品、SEMI_FINISHED 半成品、PURCHASED 物料、TOOLING 工装';

-- 默认的顶层物料组，客户可以停用后建自己的
insert into masterdata.material_group (code, name, material_type, sort_order, status, created_by, created_at, updated_by, updated_at)
values ('FG',   '成品',   'FINISHED',      10, 'ACTIVE', 'system', now(), 'system', now()),
       ('SFG',  '半成品', 'SEMI_FINISHED', 20, 'ACTIVE', 'system', now(), 'system', now()),
       ('RAW',  '原材料', 'PURCHASED',     30, 'ACTIVE', 'system', now(), 'system', now()),
       ('AUX',  '辅料',   'PURCHASED',     40, 'ACTIVE', 'system', now(), 'system', now()),
       ('PKG',  '包材',   'PURCHASED',     50, 'ACTIVE', 'system', now(), 'system', now()),
       ('SPARE','备件',   'PURCHASED',     60, 'ACTIVE', 'system', now(), 'system', now()),
       ('TOOL', '工装',   'TOOLING',       70, 'ACTIVE', 'system', now(), 'system', now());

-- 物料：加物料组；物料类型改成四种，已有数据按原来的类型放进对应的默认物料组
alter table masterdata.material
    add column group_id bigint references masterdata.material_group (id),
    drop constraint ck_material_type,
    drop constraint ck_material_complete;
update masterdata.material m set group_id = g.id
from masterdata.material_group g
where g.code = case m.material_type when 'RAW' then 'RAW' when 'AUXILIARY' then 'AUX' when 'PACKAGING' then 'PKG'
                                    when 'FINISHED' then 'FG' when 'SEMI_FINISHED' then 'SFG' end;
update masterdata.material set material_type = 'PURCHASED' where material_type in ('RAW', 'AUXILIARY', 'PACKAGING');
alter table masterdata.material
    add constraint ck_material_type check (material_type in ('FINISHED', 'SEMI_FINISHED', 'PURCHASED', 'TOOLING')),
    add constraint ck_material_complete check (status = 'DRAFT'
        or (name is not null and group_id is not null and material_type is not null and unit is not null));
create index ix_material_group on masterdata.material (group_id);
comment on column masterdata.material.group_id is '物料组';
comment on column masterdata.material.material_type is '物料类型，由物料组（顶层组）自动带出：FINISHED 成品、SEMI_FINISHED 半成品、PURCHASED 物料、TOOLING 工装';

