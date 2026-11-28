-- 质量管理第 1 批（2026-11-26，架构文档决策记录"质量模块框架"）：冻结与放行、不良品处置。
-- 质量模块只写 quality schema：在制品通过 execution 模块的公开接口改，物料批次的质量状态通过库存核心的接口改。
create schema if not exists quality;

-- ---------- 冻结单：代替旧系统的 MARKING。冻结立即生效，没有草稿 ----------
create table quality.hold (
    id                   bigint primary key default platform.next_id(),
    code                 varchar(64)  not null,
    status               varchar(16)  not null default 'OPEN',
    source               varchar(16)  not null default 'MANUAL',
    reason_code          varchar(64)  not null,
    description          varchar(1000),
    block_operation_id   bigint,
    block_operation_code varchar(64),
    scope_note           varchar(500),
    closed_at            timestamptz,
    version              int          not null default 0,
    created_by           varchar(64)  not null,
    created_at           timestamptz  not null,
    updated_by           varchar(64)  not null,
    updated_at           timestamptz  not null,
    constraint ck_hold_status check (status in ('OPEN', 'CLOSED')),
    constraint ck_hold_source check (source in ('MANUAL', 'INSPECTION', 'REACTION_PLAN', 'ISSUE'))
);
create unique index uk_hold_code on quality.hold (code);
create index ix_hold_created on quality.hold (created_at desc);
comment on table quality.hold is '冻结单：冻结在制品、生产批次、物料批次。所有对象都放行或处置完后自动关闭';
comment on column quality.hold.source is 'MANUAL 手工、INSPECTION 检验不合格、REACTION_PLAN 控制计划的反应计划、ISSUE 质量问题（后三种以后由其他功能调用）';
comment on column quality.hold.reason_code is '冻结原因（业务字典 quality.holdReason）';
comment on column quality.hold.block_operation_id is '到这道工序前才拦截（masterdata.operation，跨模块不建外键）；为空表示立即拦截（下一次进任何工序都拒绝）';
comment on column quality.hold.scope_note is '圈定方式的说明，例如"设备 COAT-01 2026-11-26 08:00～12:00"';

create table quality.hold_item (
    id               bigint primary key default platform.next_id(),
    hold_id          bigint       not null references quality.hold (id) on delete cascade,
    target_type      varchar(16)  not null,
    target_id        bigint       not null,
    target_code      varchar(128) not null,
    material_id      bigint,
    status           varchar(16)  not null default 'HELD',
    lot_quality_before varchar(16),
    released_by      varchar(64),
    released_at      timestamptz,
    release_remark   varchar(500),
    disposition_id   bigint,
    constraint ck_hold_item_type check (target_type in ('UNIT', 'BATCH', 'MATERIAL_LOT')),
    constraint ck_hold_item_status check (status in ('HELD', 'RELEASED', 'DISPOSED')),
    constraint ck_hold_item_release check (status = 'HELD' or released_at is not null)
);
create unique index uk_hold_item on quality.hold_item (hold_id, target_type, target_id);
create index ix_hold_item_active on quality.hold_item (target_type, target_id) where status = 'HELD';
comment on table quality.hold_item is '冻结对象。UNIT 在制品（execution.unit）、BATCH 生产批次（冻结期间这个批次新产生的在制品也拦截）、MATERIAL_LOT 物料批次（inventory.material_lot，状态改成冻结）';
comment on column quality.hold_item.status is 'HELD 冻结中、RELEASED 已放行、DISPOSED 已处置（转了不良品处置）';
comment on column quality.hold_item.lot_quality_before is '物料批次冻结前的质量状态，放行时恢复';

-- ---------- 不良品处置单：一次处置一种方式，可以一次处置多个对象。提交即生效 ----------
create table quality.disposition (
    id             bigint primary key default platform.next_id(),
    code           varchar(64)  not null,
    target_type    varchar(16)  not null,
    action         varchar(16)  not null,
    reason_code    varchar(64),
    remark         varchar(1000),
    hold_id        bigint references quality.hold (id),
    created_by     varchar(64)  not null,
    created_at     timestamptz  not null,
    constraint ck_disposition_type check (target_type in ('UNIT', 'MATERIAL_LOT')),
    constraint ck_disposition_action check (
        (target_type = 'UNIT' and action in ('REWORK', 'RETEST', 'CONCESSION', 'SCRAP'))
        or (target_type = 'MATERIAL_LOT' and action in ('CONCESSION', 'SCRAP'))),
    constraint ck_disposition_reason check (action not in ('CONCESSION', 'SCRAP') or reason_code is not null)
);
create unique index uk_disposition_code on quality.disposition (code);
create index ix_disposition_created on quality.disposition (created_at desc);
comment on table quality.disposition is '不良品处置单。在制品：REWORK 返工、RETEST 复测、CONCESSION 让步放行、SCRAP 报废；物料批次：CONCESSION 让步接收、SCRAP 报废';
comment on column quality.disposition.reason_code is '处置原因（业务字典 quality.dispositionReason），让步和报废必填';
comment on column quality.disposition.hold_id is '从冻结单转过来时的冻结单';

create table quality.disposition_item (
    id              bigint primary key default platform.next_id(),
    disposition_id  bigint       not null references quality.disposition (id) on delete cascade,
    target_id       bigint       not null,
    target_code     varchar(128) not null,
    material_id     bigint,
    batch_id        bigint,
    work_order_id   bigint,
    operation_id    bigint,
    operation_code  varchar(64),
    state_before    varchar(16),
    state_after     varchar(16),
    ng_code         varchar(64),
    target_step_id  bigint,
    target_operation_code varchar(64),
    scrap_qty       numeric(18, 6)
);
create index ix_disposition_item on quality.disposition_item (disposition_id);
create index ix_disposition_item_target on quality.disposition_item (target_id);
comment on table quality.disposition_item is '处置的对象：在制品记录处置前后的状态、NG 代码、返工回到的步骤；物料批次报废记录报废数量（基本单位）';
