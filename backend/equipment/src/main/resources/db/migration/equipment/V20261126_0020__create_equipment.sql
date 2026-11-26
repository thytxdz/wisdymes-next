-- 设备运维模块（2026-11-26 新建）第 1 批：工装台账与装机、点检 / 保养 / 校验（一套模型）、维修工单、资产履历。
-- 设备本身（型号、台账、挂工位）在 masterdata；这里只记"设备和工装上发生了什么"。跨模块的 ID 不建外键。
create schema if not exists equipment;

-- ---------- 工装位置：挂在设备型号上的模板（一台设备的哪个位置装什么工装） ----------
create table equipment.tooling_position (
    id          bigint primary key default platform.next_id(),
    model_id    bigint       not null,
    code        varchar(64)  not null,
    name        varchar(200) not null,
    sort_order  int          not null default 0,
    remark      varchar(500),
    version     int          not null default 0,
    created_by  varchar(64)  not null,
    created_at  timestamptz  not null,
    updated_by  varchar(64)  not null,
    updated_at  timestamptz  not null
);
create unique index uk_tooling_position_code on equipment.tooling_position (model_id, code);
comment on table equipment.tooling_position is '工装位置模板：设备型号上的工装安装位置，同型号的每台设备都有这些位置';
comment on column equipment.tooling_position.model_id is '设备型号（masterdata.equipment_model）';

-- ---------- 工装台账：一件工装一条；型号用物料（物料类型"工装备件"） ----------
create table equipment.tooling (
    id            bigint primary key default platform.next_id(),
    code          varchar(64)  not null,
    material_id   bigint       not null,
    material_code varchar(64)  not null,
    name          varchar(200) not null,
    serial_no     varchar(64),
    state         varchar(16)  not null default 'IDLE',
    responsible   varchar(64),
    received_date date,
    remark        varchar(500),
    ext           jsonb        not null default '{}',
    version       int          not null default 0,
    deleted       boolean      not null default false,
    created_by    varchar(64)  not null,
    created_at    timestamptz  not null,
    updated_by    varchar(64)  not null,
    updated_at    timestamptz  not null,
    constraint ck_tooling_state check (state in ('IDLE', 'IN_USE', 'REPAIR', 'SCRAPPED'))
);
create unique index uk_tooling_code on equipment.tooling (code) where not deleted;
create index ix_tooling_material on equipment.tooling (material_id);
comment on table equipment.tooling is '工装台账：需要逐件跟踪装机位置、保养、校验的工装（模头、卷针、焊头、切刀……）';
comment on column equipment.tooling.material_id is '工装型号 = 物料（masterdata.material，物料类型 TOOLING_SPARE）';
comment on column equipment.tooling.state is '状态：IDLE 闲置、IN_USE 在用（装在设备上）、REPAIR 维修中、SCRAPPED 已报废';

-- ---------- 装机记录：没有拆下时间的行就是当前装机 ----------
create table equipment.tooling_installation (
    id             bigint primary key default platform.next_id(),
    tooling_id     bigint       not null references equipment.tooling (id),
    equipment_id   bigint       not null,
    equipment_code varchar(64)  not null,
    position_id    bigint       not null references equipment.tooling_position (id),
    installed_by   varchar(64)  not null,
    installed_at   timestamptz  not null,
    removed_by     varchar(64),
    removed_at     timestamptz,
    removed_to     varchar(16),
    remove_reason  varchar(500),
    constraint ck_tooling_installation_removed check ((removed_at is null) = (removed_to is null)
        and (removed_at is null) = (removed_by is null)),
    constraint ck_tooling_installation_to check (removed_to is null or removed_to in ('IDLE', 'REPAIR', 'SCRAPPED'))
);
create unique index uk_tooling_installation_tooling on equipment.tooling_installation (tooling_id)
    where removed_at is null;
create unique index uk_tooling_installation_position on equipment.tooling_installation (equipment_id, position_id)
    where removed_at is null;
create index ix_tooling_installation_equipment on equipment.tooling_installation (equipment_id, installed_at desc);
comment on table equipment.tooling_installation is '工装装机记录：removed_at 为空的是当前装着的；一件工装同时只装一个位置，一个位置同时只装一件';
comment on column equipment.tooling_installation.removed_to is '拆下后去向：IDLE 闲置、REPAIR 待修（自动建维修工单）、SCRAPPED 报废';

-- ---------- 检查计划：点检、保养、校验共用 ----------
create table equipment.care_plan (
    id              bigint primary key default platform.next_id(),
    code            varchar(64)  not null,
    name            varchar(200),
    kind            varchar(16)  not null,
    target_type     varchar(16)  not null,
    target_class_id bigint,
    level           varchar(64),
    trigger_type    varchar(16)  not null,
    cycle_days      int,
    start_date      date,
    require_confirm boolean      not null default false,
    stop_required   boolean      not null default false,
    status          varchar(16)  not null default 'DRAFT',
    remark          varchar(500),
    version         int          not null default 0,
    deleted         boolean      not null default false,
    created_by      varchar(64)  not null,
    created_at      timestamptz  not null,
    updated_by      varchar(64)  not null,
    updated_at      timestamptz  not null,
    constraint ck_care_plan_kind check (kind in ('INSPECTION', 'MAINTENANCE', 'CALIBRATION')),
    constraint ck_care_plan_target check (target_type in ('EQUIPMENT', 'TOOLING')),
    constraint ck_care_plan_trigger check (trigger_type in ('SHIFT', 'CALENDAR')
        and (trigger_type = 'CALENDAR' or kind = 'INSPECTION')),
    constraint ck_care_plan_cycle check (cycle_days is null or cycle_days between 1 and 3660),
    constraint ck_care_plan_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    -- 启用前必填：名称、对象类别；按日历要有周期；保养要有级别
    constraint ck_care_plan_complete check (status = 'DRAFT' or (name is not null and target_class_id is not null
        and (trigger_type = 'SHIFT' or cycle_days is not null) and (kind <> 'MAINTENANCE' or level is not null)))
);
create unique index uk_care_plan_code on equipment.care_plan (code) where not deleted;
create index ix_care_plan_target on equipment.care_plan (target_type, target_class_id);
comment on table equipment.care_plan is '检查计划：点检、保养、校验用同一套模型。计划 = 对象类别（设备型号 / 工装型号）+ 级别（只有保养）+ 周期 + 项目';
comment on column equipment.care_plan.kind is 'INSPECTION 点检、MAINTENANCE 保养、CALIBRATION 校验';
comment on column equipment.care_plan.target_type is 'EQUIPMENT 设备（target_class_id = 设备型号）、TOOLING 工装（target_class_id = 工装型号物料）';
comment on column equipment.care_plan.level is '保养级别（业务字典 equipment.maintenanceLevel，全厂统一，表示深度 / 执行人，和周期无关）';
comment on column equipment.care_plan.trigger_type is 'SHIFT 每个班次（只有点检）、CALENDAR 按日历周期';
comment on column equipment.care_plan.start_date is '第一次到期日，不填就是启用当天';
comment on column equipment.care_plan.require_confirm is '执行后要不要确认（例如保养要组长确认）';

create table equipment.care_plan_item (
    id          bigint primary key default platform.next_id(),
    plan_id     bigint        not null references equipment.care_plan (id) on delete cascade,
    line_no     int           not null,
    name        varchar(200)  not null,
    method      varchar(200),
    standard    varchar(500),
    value_type  varchar(16)   not null,
    unit        varchar(32),
    lower_limit numeric(18, 6),
    upper_limit numeric(18, 6),
    constraint ck_care_plan_item_type check (value_type in ('CHECK', 'NUMBER')),
    constraint ck_care_plan_item_limit check (lower_limit is null or upper_limit is null or lower_limit <= upper_limit)
);
create unique index uk_care_plan_item_line on equipment.care_plan_item (plan_id, line_no);
comment on table equipment.care_plan_item is '计划的项目。CHECK 判断合格 / 不合格，NUMBER 填实测值、系统按上下限判定';

-- 单台设备（或工装）的例外：改周期、或者不做这个计划
create table equipment.care_plan_override (
    id         bigint primary key default platform.next_id(),
    plan_id    bigint      not null references equipment.care_plan (id) on delete cascade,
    asset_id   bigint      not null,
    asset_code varchar(64) not null,
    cycle_days int,
    excluded   boolean     not null default false,
    constraint ck_care_plan_override_cycle check (cycle_days is null or cycle_days between 1 and 3660)
);
create unique index uk_care_plan_override on equipment.care_plan_override (plan_id, asset_id);
comment on table equipment.care_plan_override is '单台设备 / 工装的例外：cycle_days 不为空时用它代替计划的周期；excluded 为真时这台不做';

-- 每个计划在每台设备上的进度（只有按日历的计划用）
create table equipment.care_schedule (
    plan_id      bigint      not null references equipment.care_plan (id) on delete cascade,
    asset_id     bigint      not null,
    last_done_at timestamptz,
    next_due     date        not null,
    primary key (plan_id, asset_id)
);
comment on table equipment.care_schedule is '按日历的计划在每台设备上的下次到期日。做完后从完成日顺延一个周期';

-- ---------- 任务：到期接近的多个计划合成一个任务 ----------
create table equipment.care_task (
    id              bigint primary key default platform.next_id(),
    code            varchar(64)  not null,
    kind            varchar(16)  not null,
    asset_type      varchar(16)  not null,
    asset_id        bigint       not null,
    asset_code      varchar(64)  not null,
    asset_name      varchar(200),
    due_date        date         not null,
    production_date date,
    shift_id        bigint,
    shift_code      varchar(64),
    status          varchar(16)  not null default 'OPEN',
    result          varchar(8),
    remark          varchar(500),
    executed_by     varchar(64),
    executed_at     timestamptz,
    confirmed_by    varchar(64),
    confirmed_at    timestamptz,
    confirm_remark  varchar(500),
    cancel_reason   varchar(500),
    repair_order_id bigint,
    version         int          not null default 0,
    created_by      varchar(64)  not null,
    created_at      timestamptz  not null,
    updated_by      varchar(64)  not null,
    updated_at      timestamptz  not null,
    constraint ck_care_task_kind check (kind in ('INSPECTION', 'MAINTENANCE', 'CALIBRATION')),
    constraint ck_care_task_asset check (asset_type in ('EQUIPMENT', 'TOOLING')),
    constraint ck_care_task_status check (status in ('OPEN', 'PENDING_CONFIRM', 'DONE', 'CANCELLED')),
    constraint ck_care_task_result check (result is null or result in ('PASS', 'FAIL'))
);
create unique index uk_care_task_code on equipment.care_task (code);
create index ix_care_task_asset on equipment.care_task (asset_type, asset_id, status);
create index ix_care_task_list on equipment.care_task (kind, status, due_date);
-- 同一台设备同一班次只有一个点检任务
create unique index uk_care_task_shift on equipment.care_task (kind, asset_type, asset_id, production_date, shift_id)
    where shift_id is not null and status <> 'CANCELLED';
comment on table equipment.care_task is '检查任务（点检 / 保养 / 校验）：OPEN 待执行 → PENDING_CONFIRM 待确认 → DONE 已完成；OPEN 可以取消。超期 = OPEN 且到期日已过（不单独存）';
comment on column equipment.care_task.production_date is '按班次的点检：生产日（班次开始那天）';

create table equipment.care_task_plan (
    task_id   bigint       not null references equipment.care_task (id) on delete cascade,
    plan_id   bigint       not null,
    plan_code varchar(64)  not null,
    plan_name varchar(200),
    level     varchar(64),
    due_date  date         not null,
    primary key (task_id, plan_id)
);
create index ix_care_task_plan_plan on equipment.care_task_plan (plan_id);
comment on table equipment.care_task_plan is '一个任务合并了哪些计划（各自的到期日）';

create table equipment.care_task_line (
    id          bigint primary key default platform.next_id(),
    task_id     bigint        not null references equipment.care_task (id) on delete cascade,
    plan_id     bigint        not null,
    line_no     int           not null,
    name        varchar(200)  not null,
    method      varchar(200),
    standard    varchar(500),
    value_type  varchar(16)   not null,
    unit        varchar(32),
    lower_limit numeric(18, 6),
    upper_limit numeric(18, 6),
    value_number numeric(18, 6),
    value_check boolean,
    judgement   varchar(8),
    remark      varchar(500),
    constraint ck_care_task_line_judgement check (judgement is null or judgement in ('PASS', 'FAIL'))
);
create index ix_care_task_line_task on equipment.care_task_line (task_id, line_no);
comment on table equipment.care_task_line is '任务的项目：生成任务时从计划复制一份（以后改计划不影响已经生成的任务和记录）';

-- ---------- 维修工单：设备和工装共用 ----------
create table equipment.repair_order (
    id                 bigint primary key default platform.next_id(),
    code               varchar(64)  not null,
    asset_type         varchar(16)  not null,
    asset_id           bigint       not null,
    asset_code         varchar(64)  not null,
    asset_name         varchar(200),
    title              varchar(200) not null,
    description        varchar(1000),
    stopped            boolean      not null default false,
    urgency            varchar(8)   not null default 'NORMAL',
    source             varchar(16)  not null default 'MANUAL',
    source_task_id     bigint,
    status             varchar(16)  not null default 'REPORTED',
    reported_by        varchar(64)  not null,
    reported_at        timestamptz  not null,
    accepted_by        varchar(64),
    accepted_at        timestamptz,
    repair_started_at  timestamptz,
    repair_finished_at timestamptz,
    cause_code         varchar(64),
    cause              varchar(1000),
    solution           varchar(1000),
    vendor             varchar(200),
    outsourced_at      timestamptz,
    expected_return    date,
    returned_at        timestamptz,
    confirmed_by       varchar(64),
    confirmed_at       timestamptz,
    cancel_reason      varchar(500),
    version            int          not null default 0,
    created_by         varchar(64)  not null,
    created_at         timestamptz  not null,
    updated_by         varchar(64)  not null,
    updated_at         timestamptz  not null,
    constraint ck_repair_order_asset check (asset_type in ('EQUIPMENT', 'TOOLING')),
    constraint ck_repair_order_urgency check (urgency in ('LOW', 'NORMAL', 'HIGH')),
    constraint ck_repair_order_source check (source in ('MANUAL', 'CARE_TASK', 'TOOLING_REMOVAL')),
    constraint ck_repair_order_status check (status in
        ('REPORTED', 'IN_REPAIR', 'OUTSOURCED', 'PENDING_CONFIRM', 'CLOSED', 'CANCELLED'))
);
create unique index uk_repair_order_code on equipment.repair_order (code);
create index ix_repair_order_asset on equipment.repair_order (asset_type, asset_id, status);
create index ix_repair_order_status on equipment.repair_order (status, reported_at desc);
comment on table equipment.repair_order is '维修工单：REPORTED 待接单 → IN_REPAIR 维修中 ⇄ OUTSOURCED 委外中 → PENDING_CONFIRM 待确认 → CLOSED 已关闭；确认不通过回到维修中；待接单可以取消';
comment on column equipment.repair_order.stopped is '是否停机';
comment on column equipment.repair_order.cause_code is '故障原因分类（业务字典 equipment.faultCause）';

create table equipment.repair_order_log (
    id          bigint primary key default platform.next_id(),
    order_id    bigint       not null references equipment.repair_order (id) on delete cascade,
    action      varchar(16)  not null,
    from_status varchar(16),
    to_status   varchar(16)  not null,
    note        varchar(1000),
    actor       varchar(64)  not null,
    occurred_at timestamptz  not null
);
create index ix_repair_order_log_order on equipment.repair_order_log (order_id, occurred_at);
comment on table equipment.repair_order_log is '维修工单的时间轴：每次状态变化一条';

-- ---------- 资产履历：设备和工装上发生过的事，只能新增 ----------
create table equipment.asset_event (
    id          bigint primary key default platform.next_id(),
    asset_type  varchar(16)  not null,
    asset_id    bigint       not null,
    asset_code  varchar(64)  not null,
    event_type  varchar(32)  not null,
    ref_type    varchar(32),
    ref_id      bigint,
    ref_code    varchar(64),
    summary     varchar(500),
    actor       varchar(64)  not null,
    occurred_at timestamptz  not null,
    constraint ck_asset_event_asset check (asset_type in ('EQUIPMENT', 'TOOLING'))
);
create index ix_asset_event_asset on equipment.asset_event (asset_type, asset_id, occurred_at desc);
create index ix_asset_event_time on equipment.asset_event (occurred_at desc);
comment on table equipment.asset_event is '资产履历：装机、拆下、点检 / 保养 / 校验完成、报修、维修关闭、报废……只能新增';
