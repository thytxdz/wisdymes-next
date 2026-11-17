-- 1. 权限的标准动作从 read/write 改为 查看、新增、编辑、删除、导出、导入（2026-11-16 决策）。
--    已经授予的 write 拆成 create、edit、delete，保证升级后用户能做的事不变。
-- 2. 角色增加启用标志、内置标志、备注和扩展字段。

insert into platform.role_permission (role_id, permission)
select rp.role_id, left(rp.permission, length(rp.permission) - length('write')) || a.action
from platform.role_permission rp
cross join (values ('create'), ('edit'), ('delete')) as a (action)
where rp.permission in ('masterdata.material.write', 'platform.org.write')
on conflict do nothing;

insert into platform.role_permission (role_id, permission)
select role_id, 'platform.site.edit' from platform.role_permission where permission = 'platform.site.write'
on conflict do nothing;

delete from platform.role_permission where permission like '%.write';

alter table platform.role
    add column enabled  boolean      not null default true,
    add column built_in boolean      not null default false,
    add column remark   varchar(500),
    add column ext      jsonb        not null default '{}';
comment on column platform.role.enabled is '停用的角色不再给用户带来任何权限，但用户和权限的配置保留';
comment on column platform.role.built_in is '系统内置角色（管理员）：不能删除、停用，也不能修改权限';

update platform.role set built_in = true where code = 'admin';
