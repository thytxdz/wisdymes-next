-- 设备运行状态与停机（2026-11-26 决策，2026-11-29 实现）。
--
-- 设备（上位机 / 采集网关）只报物理状态：RUN 运行、IDLE 待机、DOWN 停机（可带报警代码），定时重复发同样的状态当心跳。
-- 心跳超时（默认 120 秒）由 MES 改为 OFFLINE 通讯中断。没接采集的设备没有状态，停机靠人工补录。
-- 不是 RUN 的连续一段时间就是一条停机记录（待机→停机→待机还算同一次停机）；恢复 RUN 时结束：
--   短于短停阈值（默认 300 秒）的自动归为"短停"；开始时刻不在计划生产时间（生产日历）的自动归为"计划停机"；
--   其他的由班组长 / 维修工选原因。原因全厂统一，两级：大类（系统固定，决定怎么算 OEE）+ 原因（客户维护）。

-- ---------- 停机原因 ----------
create table equipment.downtime_reason (
    id          bigint primary key default platform.next_id(),
    code        varchar(64)  not null,
    names       jsonb        not null default '{}',
    category    varchar(16)  not null,
    system      boolean      not null default false,
    sort_order  int          not null default 0,
    status      varchar(16)  not null default 'ACTIVE',
    version     int          not null default 0,
    created_by  varchar(64)  not null,
    created_at  timestamptz  not null,
    updated_by  varchar(64)  not null,
    updated_at  timestamptz  not null,
    constraint ck_downtime_reason_category check (category in
        ('FAULT', 'CHANGEOVER', 'MATERIAL', 'PLANNED', 'MINOR_STOP', 'OTHER')),
    constraint ck_downtime_reason_status check (status in ('ACTIVE', 'INACTIVE'))
);
create unique index uk_downtime_reason_code on equipment.downtime_reason (code);
comment on table equipment.downtime_reason is '停机原因（全厂统一）：大类系统固定，原因客户维护；只能停用不能删除（停机记录在引用）';
comment on column equipment.downtime_reason.names is '各语言名称，例如 {"zh-CN": "设备故障", "en-US": "Equipment fault"}';
comment on column equipment.downtime_reason.category is
    '大类：FAULT 故障、CHANGEOVER 换型、MATERIAL 待料、PLANNED 计划停机、MINOR_STOP 短停、OTHER 其他。'
    '计划停机不算可用率损失；短停算性能损失，不算可用率损失';
comment on column equipment.downtime_reason.system is '系统预置（短停、计划停机）：自动归类要用，不能停用、不能改编码和大类';

insert into equipment.downtime_reason (code, names, category, system, sort_order, created_by, created_at, updated_by,
                                       updated_at)
values ('MINOR_STOP', '{"zh-CN": "短停", "en-US": "Minor stop"}', 'MINOR_STOP', true, 10, 'system', now(), 'system', now()),
       ('PLANNED', '{"zh-CN": "计划停机（日历）", "en-US": "Planned stop (calendar)"}', 'PLANNED', true, 20, 'system', now(),
        'system', now()),
       ('FAULT', '{"zh-CN": "设备故障", "en-US": "Equipment fault"}', 'FAULT', false, 30, 'system', now(), 'system', now()),
       ('CHANGEOVER', '{"zh-CN": "换型", "en-US": "Changeover"}', 'CHANGEOVER', false, 40, 'system', now(), 'system', now()),
       ('WAIT_MATERIAL', '{"zh-CN": "待料", "en-US": "Waiting for material"}', 'MATERIAL', false, 50, 'system', now(),
        'system', now()),
       ('PLANNED_MAINT', '{"zh-CN": "计划保养", "en-US": "Planned maintenance"}', 'PLANNED', false, 60, 'system', now(),
        'system', now()),
       ('OTHER', '{"zh-CN": "其他", "en-US": "Other"}', 'OTHER', false, 90, 'system', now(), 'system', now());

-- ---------- 设备当前状态：一台设备一行（只有接了采集的设备才有） ----------
create table equipment.equipment_state (
    equipment_id     bigint primary key,
    equipment_code   varchar(64)  not null,
    state            varchar(16)  not null,
    since            timestamptz  not null,
    alarm_code       varchar(64),
    last_seen_at     timestamptz  not null,
    open_downtime_id bigint,
    constraint ck_equipment_state_state check (state in ('RUN', 'IDLE', 'DOWN', 'OFFLINE'))
);
comment on table equipment.equipment_state is '设备当前运行状态：设备上报 RUN / IDLE / DOWN，心跳超时由 MES 改为 OFFLINE';
comment on column equipment.equipment_state.since is '进入当前状态的时间';
comment on column equipment.equipment_state.last_seen_at is '最后一次收到这台设备的状态（心跳）';
comment on column equipment.equipment_state.open_downtime_id is '没结束的停机记录';

-- ---------- 状态变化记录：只能新增，一段一行 ----------
create table equipment.equipment_state_log (
    id           bigint primary key default platform.next_id(),
    equipment_id bigint       not null,
    state        varchar(16)  not null,
    start_at     timestamptz  not null,
    end_at       timestamptz,
    alarm_code   varchar(64),
    constraint ck_equipment_state_log_state check (state in ('RUN', 'IDLE', 'DOWN', 'OFFLINE'))
);
create index ix_equipment_state_log_equipment on equipment.equipment_state_log (equipment_id, start_at desc);
comment on table equipment.equipment_state_log is '设备状态时间线：每次状态变化一段（end_at 为空 = 当前这段）';

-- ---------- 停机记录 ----------
create table equipment.downtime (
    id              bigint primary key default platform.next_id(),
    equipment_id    bigint       not null,
    equipment_code  varchar(64)  not null,
    equipment_name  varchar(200),
    line_id         bigint,
    start_at        timestamptz  not null,
    end_at          timestamptz,
    production_date date         not null,
    shift_id        bigint,
    source          varchar(16)  not null,
    device_state    varchar(16),
    alarm_code      varchar(64),
    reason_id       bigint references equipment.downtime_reason (id),
    category        varchar(16),
    auto_classified boolean      not null default false,
    classified_by   varchar(64),
    classified_at   timestamptz,
    remark          varchar(500),
    repair_order_id bigint references equipment.repair_order (id),
    version         int          not null default 0,
    deleted         boolean      not null default false,
    created_by      varchar(64)  not null,
    created_at      timestamptz  not null,
    updated_by      varchar(64)  not null,
    updated_at      timestamptz  not null,
    constraint ck_downtime_source check (source in ('AUTO', 'MANUAL')),
    constraint ck_downtime_device_state check (device_state is null or device_state in ('IDLE', 'DOWN', 'OFFLINE')),
    constraint ck_downtime_category check (category is null or category in
        ('FAULT', 'CHANGEOVER', 'MATERIAL', 'PLANNED', 'MINOR_STOP', 'OTHER')),
    constraint ck_downtime_time check (end_at is null or end_at >= start_at),
    -- 人工补录的必须有结束时间和原因
    constraint ck_downtime_manual check (source = 'AUTO' or (end_at is not null and reason_id is not null))
);
create index ix_downtime_equipment on equipment.downtime (equipment_id, start_at desc) where not deleted;
create index ix_downtime_time on equipment.downtime (start_at desc) where not deleted;
create index ix_downtime_pending on equipment.downtime (start_at desc) where not deleted and reason_id is null;
comment on table equipment.downtime is '停机记录：设备不在运行的一段时间。自动的由设备状态生成（只能填原因），人工补录的给没接采集的设备';
comment on column equipment.downtime.line_id is '设备所在产线（挂多个工位时取第一个）；非生产设备为空，按全厂日历算';
comment on column equipment.downtime.production_date is '生产日（开始时刻所在班次开始的那一天，工厂时区）';
comment on column equipment.downtime.device_state is '停机期间设备报的最严重状态：IDLE 待机、DOWN 停机、OFFLINE 通讯中断';
comment on column equipment.downtime.category is '原因的大类（选原因时复制过来，统计用）';
comment on column equipment.downtime.auto_classified is '原因是系统自动归的（短停、计划停机）';

-- 维修工单可以从停机记录转过来
alter table equipment.repair_order drop constraint ck_repair_order_source;
alter table equipment.repair_order add constraint ck_repair_order_source
    check (source in ('MANUAL', 'CARE_TASK', 'TOOLING_REMOVAL', 'DOWNTIME'));
alter table equipment.repair_order add column source_downtime_id bigint;
comment on column equipment.repair_order.source_downtime_id is '从哪条停机记录转来的';
