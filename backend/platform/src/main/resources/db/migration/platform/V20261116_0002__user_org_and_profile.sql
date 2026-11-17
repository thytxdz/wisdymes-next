-- 用户的所属组织（非必填，不管理组织架构的客户可以不填）和联系方式。
alter table platform.user_account
    add column org_unit_id bigint references platform.org_unit (id),
    add column email       varchar(200),
    add column phone       varchar(50),
    add column remark      varchar(500),
    add column ext         jsonb not null default '{}';
create index ix_user_account_org_unit on platform.user_account (org_unit_id);
comment on column platform.user_account.org_unit_id is '所属组织，可以为空。一个用户只属于一个组织';

create index ix_user_role_role on platform.user_role (role_id);
