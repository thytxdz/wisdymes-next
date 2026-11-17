-- 组织从"是否启用"改为数据状态（2026-11-16 决策），规则同物料。
alter table platform.org_unit add column status varchar(16);
update platform.org_unit set status = case when enabled then 'ACTIVE' else 'INACTIVE' end;
alter table platform.org_unit
    alter column status set not null,
    alter column status set default 'DRAFT',
    add constraint ck_org_unit_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    drop column enabled;
comment on column platform.org_unit.status is '数据状态：DRAFT 草稿、ACTIVE 启用、INACTIVE 停用。只有启用的组织能被选作用户的所属组织';
