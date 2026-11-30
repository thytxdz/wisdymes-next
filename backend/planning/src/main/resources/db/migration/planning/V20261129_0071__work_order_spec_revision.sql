-- 工单工艺快照的版本（2026-11-29，用户定）：工单下达时把工艺标准（产品特性的上下限）和配方（设备设定）复制成 v1，
-- 像从主线打出一个分支：之后主数据改了不影响工单，工单改了也不影响主数据。
-- 生产中要改工艺就给工单的快照升版：新版本立即生效，旧版本同时失效；不设生效时间。
-- 过站时系统自动记下当时的版本号（execution.pass_record.spec_revision），追溯能还原过站那一刻的工艺。
-- 工艺流程和 BOM 的快照仍在 work_order_step / work_order_bom（下达时冻结，这次不做升版）。

create table planning.work_order_spec_revision (
    id                bigint primary key default platform.next_id(),
    work_order_id     bigint       not null references planning.work_order (id),
    revision          int          not null,
    status            varchar(16)  not null,
    standard_id       bigint,
    standard_revision varchar(20),
    reason            varchar(500),
    created_by        varchar(64)  not null,
    created_at        timestamptz  not null,
    constraint ck_spec_revision_status check (status in ('ACTIVE', 'SUPERSEDED')),
    constraint ck_spec_revision_no check (revision > 0),
    constraint ck_spec_revision_reason check (revision = 1 or reason is not null)
);
create unique index uk_spec_revision on planning.work_order_spec_revision (work_order_id, revision);
-- 一个工单同一时间只有一个生效的版本
create unique index uk_spec_revision_active on planning.work_order_spec_revision (work_order_id)
    where status = 'ACTIVE';
comment on table planning.work_order_spec_revision is '工单工艺快照的版本：v1 是下达时从主数据复制的；之后每次变更升一版，新版立即生效，旧版失效';
comment on column planning.work_order_spec_revision.standard_revision is 'v1 复制时主数据工艺标准的版本（只作来源说明）';
comment on column planning.work_order_spec_revision.reason is '升版原因（v1 是下达时复制，为空）';

create table planning.work_order_spec_item (
    id                    bigint primary key default platform.next_id(),
    revision_id           bigint         not null references planning.work_order_spec_revision (id) on delete cascade,
    operation_id          bigint         not null,
    kind                  varchar(16)    not null,
    recipe_type           varchar(16),
    recipe_revision       varchar(20),
    equipment_model_code  varchar(64),
    equipment_recipe_code varchar(100),
    param_id              bigint         not null,
    param_code            varchar(64)    not null,
    param_names           jsonb          not null default '{}',
    unit                  varchar(64),
    lower_limit           numeric(18, 6),
    target                numeric(18, 6),
    upper_limit           numeric(18, 6),
    target_text           varchar(200),
    sort_order            int            not null default 0,
    constraint ck_spec_item_kind check (kind in ('LIMIT', 'SETTING'))
);
create index ix_spec_item_revision on planning.work_order_spec_item (revision_id, operation_id);
comment on table planning.work_order_spec_item is '工单工艺快照的内容：LIMIT 工艺标准里产品特性的上下限；SETTING 配方里的设备设定';
comment on column planning.work_order_spec_item.operation_id is '工序（masterdata.operation，跨模块不建外键）';
comment on column planning.work_order_spec_item.param_id is '工序参数（masterdata.operation_param），名称和单位复制过来，主数据改名不影响快照';
