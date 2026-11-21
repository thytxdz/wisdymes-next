-- 工艺流程（2026-11-20 决策，对齐 ISA-95 的 Product Segment 依赖关系）。
--
-- 一个流程 = 1 条主线 + 0～多条汇入支线 + 0～多条 NG 分支，每条线内部是按顺序排列的步骤：
--   MAIN 主线：必走的步骤，产出流程所属的产品（例如电芯）
--   FEED 汇入支线：并行生产，产出一个物料（例如正极卷），汇入主线的某一步（例如卷绕）。用来做 Y 型流程
--   NG   NG 分支：某一步判定 NG 时走的路径（例如 OCV 不合格 → 补电），走完回到这条线的某一步复测（有次数上限）
--        或者结束为"待处置"
-- 不支持任意图：主线和汇入支线没有环，汇合后不再分叉；只有 NG 分支能回到前面的步骤。
-- 所以执行层的"下一道工序"总是由"当前步骤 + 判定结果"唯一决定。
-- 同一道工序在一个流程里只出现一次，所以分支的汇入点、来源、返回点都用工序 ID 表示。
-- 流程按"产品 + 版本"维护；只有草稿能改，启用过的版本不能改（过站记录只记版本号），要改就复制为新版本。
create table masterdata.route (
    id          bigint primary key default platform.next_id(),
    product_id  bigint       not null references masterdata.material (id),
    revision    varchar(20)  not null,
    names       jsonb        not null default '{}',
    status      varchar(16)  not null default 'DRAFT',
    remark      varchar(500),
    ext         jsonb        not null default '{}',
    version     int          not null default 0,
    deleted     boolean      not null default false,
    created_by  varchar(64)  not null,
    created_at  timestamptz  not null,
    updated_by  varchar(64)  not null,
    updated_at  timestamptz  not null,
    constraint ck_route_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    -- 启用前必填：名称（步骤、产线等结构上的要求在程序里检查）
    constraint ck_route_complete check (status = 'DRAFT' or names <> '{}'::jsonb)
);
create unique index uk_route_revision on masterdata.route (product_id, revision) where not deleted;

comment on table masterdata.route is '工艺流程（产品 + 版本）：主线、汇入支线、NG 分支，每条线是一串步骤';
comment on column masterdata.route.product_id is '流程所属的产品（物料类型 PRODUCT），主线的产出';
comment on column masterdata.route.revision is '版本号，同一产品里唯一，例如 A01；启用过的版本不能修改';
comment on column masterdata.route.names is '各语言的名称';

create table masterdata.route_branch (
    id                  bigint primary key default platform.next_id(),
    route_id            bigint      not null references masterdata.route (id),
    kind                varchar(16) not null,
    sort_order          int         not null default 0,
    output_material_id  bigint references masterdata.material (id),
    polarity            varchar(16),
    target_operation_id bigint references masterdata.operation (id),
    end_type            varchar(16),
    return_operation_id bigint references masterdata.operation (id),
    max_loops           int,
    constraint ck_route_branch_kind check (kind in ('MAIN', 'FEED', 'NG')),
    constraint ck_route_branch_polarity check (polarity is null or polarity in ('CATHODE', 'ANODE', 'NONE')),
    constraint ck_route_branch_end check (end_type is null or end_type in ('RETURN', 'HOLD')),
    constraint ck_route_branch_loops check (max_loops is null or max_loops between 1 and 9),
    -- 主线没有这些字段；产出物料、极性只有汇入支线有；结束方式、返回点、次数只有 NG 分支有
    constraint ck_route_branch_main check (kind <> 'MAIN' or (output_material_id is null and polarity is null
        and target_operation_id is null and end_type is null and return_operation_id is null and max_loops is null)),
    constraint ck_route_branch_feed check (kind <> 'FEED' or (end_type is null and return_operation_id is null
        and max_loops is null)),
    constraint ck_route_branch_ng check (kind <> 'NG' or (output_material_id is null and polarity is null
        and end_type is not null and target_operation_id is not null)),
    constraint ck_route_branch_return check (end_type is distinct from 'RETURN'
        or (return_operation_id is not null and max_loops is not null)),
    constraint ck_route_branch_hold check (end_type is distinct from 'HOLD'
        or (return_operation_id is null and max_loops is null))
);
create index ix_route_branch_route on masterdata.route_branch (route_id);

comment on table masterdata.route_branch is '工艺流程里的一条线：MAIN 主线、FEED 汇入支线、NG 分支';
comment on column masterdata.route_branch.output_material_id is '汇入支线的产出物料（例如正极卷），启用前必填';
comment on column masterdata.route_branch.polarity is '汇入支线的极性：设了正极/负极，支线里只能放同极性或不区分的工序';
comment on column masterdata.route_branch.target_operation_id is '汇入支线：汇入主线的哪一步；NG 分支：从哪一步的 NG 出来（这一步的工序要有判定参数）';
comment on column masterdata.route_branch.end_type is 'NG 分支走完以后：RETURN 回到来源那条线的某一步复测，HOLD 结束为待处置';
comment on column masterdata.route_branch.return_operation_id is 'NG 分支回到哪一步（和来源步骤在同一条线，不能在来源步骤之后）';
comment on column masterdata.route_branch.max_loops is 'NG 分支最多走几次，超过就待处置';

create table masterdata.route_step (
    id               bigint primary key default platform.next_id(),
    route_id         bigint      not null references masterdata.route (id),
    branch_id        bigint      not null references masterdata.route_branch (id),
    operation_id     bigint      not null references masterdata.operation (id),
    seq              int         not null,
    optional         boolean     not null default false,
    min_wait_minutes int,
    max_wait_minutes int,
    cycle_seconds    numeric(12, 3),
    remark           varchar(500),
    constraint ck_route_step_wait check (min_wait_minutes is null or max_wait_minutes is null
        or min_wait_minutes <= max_wait_minutes)
);
create unique index uk_route_step_operation on masterdata.route_step (route_id, operation_id);
create index ix_route_step_branch on masterdata.route_step (branch_id);
create index ix_route_step_op on masterdata.route_step (operation_id);

comment on table masterdata.route_step is '工艺流程的步骤：同一道工序在一个流程里只出现一次';
comment on column masterdata.route_step.seq is '在这条线里的顺序，从 1 开始';
comment on column masterdata.route_step.optional is '可选：工单下达时可以去掉这一步';
comment on column masterdata.route_step.min_wait_minutes is '最短等待（分钟）：前一步完成后至少等多久才能进站，例如搁置';
comment on column masterdata.route_step.max_wait_minutes is '最长等待（分钟）：前一步完成后必须在多久内进站，超时拒绝进站';
comment on column masterdata.route_step.cycle_seconds is '标准节拍（秒/件），给排产用';

create table masterdata.route_line (
    branch_id bigint not null references masterdata.route_branch (id),
    line_id   bigint not null references masterdata.plant_unit (id),
    route_id  bigint not null references masterdata.route (id),
    primary key (branch_id, line_id)
);
create index ix_route_line_line on masterdata.route_line (line_id);

comment on table masterdata.route_line is '适用产线：主线和每条汇入支线分别选（NG 分支跟着来源那条线）';
