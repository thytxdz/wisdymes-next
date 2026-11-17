-- 物料从"是否启用"改为数据状态（2026-11-16 决策）：草稿 DRAFT、启用 ACTIVE、停用 INACTIVE。
-- 已有数据：启用的算 ACTIVE，停用的算 INACTIVE（它们可能已经被引用，不能当草稿）。
alter table masterdata.material add column status varchar(16);
update masterdata.material set status = case when enabled then 'ACTIVE' else 'INACTIVE' end;
alter table masterdata.material
    alter column status set not null,
    alter column status set default 'DRAFT',
    add constraint ck_material_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    drop column enabled;
create index ix_material_status on masterdata.material (status);
comment on column masterdata.material.status is '数据状态：DRAFT 草稿（不能被引用，可以删除）、ACTIVE 启用（可以被引用，不能删除）、INACTIVE 停用';
