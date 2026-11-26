-- 计划管理模块（2026-11-25 由"生产管理"改名）：生产计划 → 生产订单 → 生产工单（按 BOM 层级）→ 生产批次（2026-11-24 决策）。
-- 批次挂在订单下、跨工段（同一批次号从正负极贯穿到化成）；执行和统计的单位是"批次 × 工单"。
-- 工序实绩（批次 × 工序 × 生产日 × 班次）由生产执行模块写在它自己的 schema 里，这里只有计划。
create schema if not exists planning;

-- ---------- 生产计划：月度 / 季度，可以随时调整，只用来汇总进度 ----------
create table planning.plan (
    id          bigint primary key default platform.next_id(),
    code        varchar(64)  not null,
    name        varchar(200) not null,
    start_date  date         not null,
    end_date    date         not null,
    remark      varchar(500),
    ext         jsonb        not null default '{}',
    version     int          not null default 0,
    deleted     boolean      not null default false,
    created_by  varchar(64)  not null,
    created_at  timestamptz  not null,
    updated_by  varchar(64)  not null,
    updated_at  timestamptz  not null,
    constraint ck_plan_dates check (end_date >= start_date)
);
create unique index uk_plan_code on planning.plan (code) where not deleted;
comment on table planning.plan is '生产计划（ISA-95 Operations Schedule）：月度或季度的计划数量，可以随时调整，不直接生产';

create table planning.plan_item (
    id         bigint primary key default platform.next_id(),
    plan_id    bigint         not null references planning.plan (id),
    line_no    int            not null,
    product_id bigint         not null references masterdata.material (id),
    quantity   numeric(18, 6) not null,
    remark     varchar(500),
    constraint ck_plan_item_quantity check (quantity > 0)
);
create index ix_plan_item_plan on planning.plan_item (plan_id);
create unique index uk_plan_item_product on planning.plan_item (plan_id, product_id);
comment on table planning.plan_item is '生产计划的产品和数量（数量按产品的基本单位）';

-- ---------- 生产订单：近期确定的任务（产品 + 数量 + 计划起止；客户交期属于 ERP，不在 MES），可以是成品也可以是半成品 ----------
create table planning.production_order (
    id            bigint primary key default platform.next_id(),
    code          varchar(64)    not null,
    plan_id       bigint references planning.plan (id),
    product_id    bigint         not null references masterdata.material (id),
    quantity      numeric(18, 6) not null,
    plan_start    date,
    plan_end      date,
    source        varchar(8)     not null default 'MES',
    batch_mode    varchar(16)    not null default 'SINGLE',
    status        varchar(16)    not null default 'DRAFT',
    short_reason  varchar(500),
    released_by   varchar(64),
    released_at   timestamptz,
    completed_by  varchar(64),
    completed_at  timestamptz,
    remark        varchar(500),
    ext           jsonb          not null default '{}',
    version       int            not null default 0,
    deleted       boolean        not null default false,
    created_by    varchar(64)    not null,
    created_at    timestamptz    not null,
    updated_by    varchar(64)    not null,
    updated_at    timestamptz    not null,
    constraint ck_production_order_quantity check (quantity > 0),
    constraint ck_production_order_source check (source in ('MES', 'ERP')),
    constraint ck_production_order_batch_mode check (batch_mode in ('SINGLE', 'MANUAL')),
    constraint ck_production_order_status check (status in ('DRAFT', 'RELEASED', 'IN_PROGRESS', 'COMPLETED')),
    constraint ck_production_order_dates check (plan_start is null or plan_end is null or plan_end >= plan_start)
);
create unique index uk_production_order_code on planning.production_order (code) where not deleted;
create index ix_production_order_plan on planning.production_order (plan_id) where not deleted;
create index ix_production_order_product on planning.production_order (product_id) where not deleted;
comment on table planning.production_order is '生产订单：近期确定的生产任务。下达时按 BOM 层级拆成生产工单';
comment on column planning.production_order.code is '订单号：ERP 下发的用 ERP 订单号，MES 新建的按编码规则 planning.orderNo';
comment on column planning.production_order.batch_mode is '分批方式：SINGLE 整单一批（下达时自动建一个批次），MANUAL 手动分批';
comment on column planning.production_order.status is 'DRAFT 草稿、RELEASED 已下达、IN_PROGRESS 生产中、COMPLETED 已完工（最终状态）';
comment on column planning.production_order.short_reason is '完工时完成数量不够订单数量的原因（短交）';

-- ---------- 生产工单：订单按 BOM 层级拆出来，一个工单 = 一个物料；报工报料给 ERP 的单位 ----------
-- ERP 直接下发工单、又不带上级订单号时，工单不关联订单（order_id 为空），批次只对应这一个工单
create table planning.work_order (
    id              bigint primary key default platform.next_id(),
    code            varchar(64)    not null,
    order_id        bigint references planning.production_order (id),
    parent_id       bigint references planning.work_order (id),
    seq             int            not null default 1,
    bom_level       int            not null default 1,
    material_id     bigint         not null references masterdata.material (id),
    quantity        numeric(18, 6) not null,
    unit            varchar(16)    not null,
    bom_id          bigint,
    bom_revision    varchar(20),
    route_id        bigint,
    route_revision  varchar(20),
    plan_start      date,
    plan_end        date,
    source          varchar(8)     not null default 'MES',
    batch_mode      varchar(16)    not null default 'SINGLE',
    status          varchar(16)    not null default 'DRAFT',
    short_reason    varchar(500),
    released_by     varchar(64),
    released_at     timestamptz,
    completed_by    varchar(64),
    completed_at    timestamptz,
    remark          varchar(500),
    ext             jsonb          not null default '{}',
    version         int            not null default 0,
    deleted         boolean        not null default false,
    created_by      varchar(64)    not null,
    created_at      timestamptz    not null,
    updated_by      varchar(64)    not null,
    updated_at      timestamptz    not null,
    constraint ck_work_order_quantity check (quantity > 0),
    constraint ck_work_order_source check (source in ('MES', 'ERP')),
    constraint ck_work_order_batch_mode check (batch_mode in ('SINGLE', 'MANUAL')),
    constraint ck_work_order_status check (status in ('DRAFT', 'RELEASED', 'IN_PROGRESS', 'COMPLETED')),
    constraint ck_work_order_dates check (plan_start is null or plan_end is null or plan_end >= plan_start)
);
create unique index uk_work_order_code on planning.work_order (code) where not deleted;
create index ix_work_order_order on planning.work_order (order_id) where not deleted;
create index ix_work_order_material on planning.work_order (material_id) where not deleted;
comment on table planning.work_order is '生产工单（ISA-95 Operations Request）：一个物料（一个 BOM 层级）的生产任务，报工报料给 ERP 的单位';
comment on column planning.work_order.code is '工单号：订单拆出来的是"订单号-序号"；ERP 下发的用 ERP 工单号；单独新建的按编码规则 planning.workOrderNo';
comment on column planning.work_order.batch_mode is '分批方式，只对不属于订单的工单有用（属于订单的看订单的分批方式）';
comment on column planning.work_order.parent_id is 'BOM 上一层的工单（它投入本工单的产出）';
comment on column planning.work_order.status is 'DRAFT 草稿（只有单独新建的工单有）、RELEASED 已下达、IN_PROGRESS 生产中、COMPLETED 已完工；订单下的工单状态跟着批次和订单变';

-- BOM 快照：下达时冻结，之后不改（要换物料走批次裂变 + 偏差记录）
create table planning.work_order_bom (
    id                  bigint primary key default platform.next_id(),
    work_order_id       bigint         not null references planning.work_order (id),
    line_no             int            not null,
    operation_id        bigint,
    operation_code      varchar(64),
    material_id         bigint         not null,
    material_code       varchar(64)    not null,
    material_name       varchar(200),
    material_type       varchar(32),
    quantity            numeric(18, 6),
    unit                varchar(16),
    process_loss        numeric(5, 2),
    operational_loss    numeric(5, 2),
    fixed_loss          numeric(18, 6),
    standard_quantity   numeric(18, 6),
    required_quantity   numeric(18, 6),
    allow_mix           boolean        not null default false,
    alternates          jsonb          not null default '[]',
    child_work_order_id bigint references planning.work_order (id)
);
create index ix_work_order_bom_wo on planning.work_order_bom (work_order_id);
comment on table planning.work_order_bom is '工单 BOM 快照（下达时冻结）：标准用量 = 理论 ÷ (1 − 工艺损耗) ÷ (1 − 生产损耗)，需求量 = 工单数量 ÷ 基本数量 × 标准用量 + 固定损耗';
comment on column planning.work_order_bom.quantity is '每"BOM 基本数量"个工单产品的理论用量';
comment on column planning.work_order_bom.required_quantity is '这个工单的需求量（行上的单位）';
comment on column planning.work_order_bom.child_work_order_id is '这一行是半成品、由下层工单生产时，指向那个工单';

-- 工艺流程快照：下达时冻结，步骤按段、顺序排列
create table planning.work_order_step (
    id               bigint primary key default platform.next_id(),
    work_order_id    bigint         not null references planning.work_order (id),
    segment_id       bigint         not null,
    segment_kind     varchar(16)    not null,
    segment_no       int            not null,
    next_segment_id  bigint,
    output_material_id bigint,
    line_ids         jsonb          not null default '[]',
    seq              int            not null,
    operation_id     bigint         not null,
    operation_code   varchar(64)    not null,
    operation_names  jsonb          not null default '{}',
    yield_percent    numeric(5, 2),
    wip_unit         varchar(16),
    semi_unit        varchar(16),
    semi_factor      numeric(18, 6),
    finished_unit    varchar(16),
    finished_factor  numeric(18, 6),
    constraint ck_work_order_step_kind check (segment_kind in ('SEGMENT', 'NG'))
);
create index ix_work_order_step_wo on planning.work_order_step (work_order_id);
comment on table planning.work_order_step is '工单的工艺流程快照（下达时冻结）：段、步骤、合格率、单位折算';

-- ---------- 生产批次：挂在订单下、跨工段；由计划预先建好，设备激活后生产 ----------
create table planning.batch (
    id                 bigint primary key default platform.next_id(),
    code               varchar(64)    not null,
    order_id           bigint references planning.production_order (id),
    parent_id          bigint references planning.batch (id),
    start_operation_id bigint,
    quantity           numeric(18, 6) not null,
    plan_start         date,
    plan_end           date,
    status             varchar(16)    not null default 'DRAFT',
    split_reason       varchar(16),
    deviation          varchar(1000),
    started_at         timestamptz,
    released_by        varchar(64),
    released_at        timestamptz,
    completed_by       varchar(64),
    completed_at       timestamptz,
    remark             varchar(500),
    ext                jsonb          not null default '{}',
    version            int            not null default 0,
    deleted            boolean        not null default false,
    created_by         varchar(64)    not null,
    created_at         timestamptz    not null,
    updated_by         varchar(64)    not null,
    updated_at         timestamptz    not null,
    constraint ck_batch_quantity check (quantity > 0),
    constraint ck_batch_status check (status in ('DRAFT', 'RELEASED', 'IN_PROGRESS', 'PAUSED', 'COMPLETED')),
    constraint ck_batch_split check ((parent_id is null) = (split_reason is null)
        and (parent_id is null or start_operation_id is not null)),
    constraint ck_batch_split_reason check (split_reason is null or split_reason in ('PROCESS_CHANGE', 'MATERIAL_TRIAL', 'OTHER')),
    constraint ck_batch_dates check (plan_start is null or plan_end is null or plan_end >= plan_start)
);
create unique index uk_batch_code on planning.batch (code) where not deleted;
create index ix_batch_order on planning.batch (order_id) where not deleted;
create index ix_batch_parent on planning.batch (parent_id) where not deleted;
comment on table planning.batch is '生产批次：订单下的执行和追溯单位，跨工段（批号继承）；没有订单时只对应一个工单';
comment on column planning.batch.quantity is '计划数量：有订单时按订单产品的单位，没有订单时按工单的单位';
comment on column planning.batch.parent_id is '裂变批次的父批次（工艺变更、物料验证时从父批次分出来）';
comment on column planning.batch.start_operation_id is '裂变批次从哪道工序开始（之前的工序用父批次的产出）';
comment on column planning.batch.split_reason is '裂变原因：PROCESS_CHANGE 工艺变更、MATERIAL_TRIAL 物料验证、OTHER 其他';
comment on column planning.batch.deviation is '偏差内容：和父批次差在哪（例如隔膜 X 换成 Y）';
comment on column planning.batch.status is 'DRAFT 草稿、RELEASED 已下达（可以被设备激活）、IN_PROGRESS 生产中、PAUSED 暂停、COMPLETED 已完工';

-- 裂变批次换了哪些物料（从哪道工序开始，X 换成 Y）
create table planning.batch_material_change (
    id               bigint primary key default platform.next_id(),
    batch_id         bigint not null references planning.batch (id),
    operation_id     bigint,
    from_material_id bigint,
    to_material_id   bigint not null,
    remark           varchar(200)
);
create index ix_batch_material_change_batch on planning.batch_material_change (batch_id);
comment on table planning.batch_material_change is '裂变批次的物料变更（偏差记录的一部分）';

-- 批次 × 工单：这个批次在每个工段要做多少（按工单的单位）
create table planning.batch_work_order (
    batch_id      bigint         not null references planning.batch (id),
    work_order_id bigint         not null references planning.work_order (id),
    quantity      numeric(18, 6) not null,
    primary key (batch_id, work_order_id)
);
create index ix_batch_work_order_wo on planning.batch_work_order (work_order_id);
comment on table planning.batch_work_order is '批次 × 工单（例如 B01·正极）的计划数量：执行和统计的单位';

-- 工序计划：批次 × 工单步骤的目标合格产出（按合格率倒推，下达批次时算好）
create table planning.batch_step_plan (
    batch_id        bigint         not null references planning.batch (id),
    step_id         bigint         not null references planning.work_order_step (id),
    work_order_id   bigint         not null references planning.work_order (id),
    target_quantity numeric(18, 6) not null,
    unit            varchar(16)    not null,
    primary key (batch_id, step_id)
);
comment on table planning.batch_step_plan is '工序计划：批次在每道工序的目标合格产出（工序实绩由生产执行模块单独存）';
