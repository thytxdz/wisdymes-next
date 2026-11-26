-- 生产执行模块（2026-11-25，第一版）：在制品热状态、过站记录（按月分区）、设备事件（去重）。
-- 只有 eip 进程写入这个 schema；mes-server 只读（第 5.2 节）。
create schema if not exists execution;

-- ---------- 在制品热状态：每个在制品一行，进出站时按主键或条码一次查到（第 6.3、7.1 节） ----------
create table execution.unit (
    id             bigint primary key default platform.next_id(),
    code           varchar(128) not null,
    material_id    bigint       not null,
    batch_id       bigint       not null,
    work_order_id  bigint       not null,
    step_id        bigint       not null,
    operation_id   bigint       not null,
    state          varchar(16)  not null,
    line_id        bigint,
    station_id     bigint,
    equipment_id   bigint,
    pass_id        bigint,
    pass_in_time   timestamptz,
    created_event  uuid         not null,
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    version        int          not null default 0,
    constraint ck_unit_state check (state in ('WAITING', 'IN_PROCESS', 'HOLD_NG', 'DONE'))
);
create unique index uk_unit_code on execution.unit (code);
create index ix_unit_batch on execution.unit (batch_id, state);
create index ix_unit_work_order on execution.unit (work_order_id, state);
comment on table execution.unit is '在制品热状态（单颗：裸电芯、电芯……）：现在在哪道工序、什么状态。过站历史在 pass_record';
comment on column execution.unit.code is '条码（在赋码工序或段的第一道工序诞生）';
comment on column execution.unit.step_id is '工单工艺流程快照的步骤：IN_PROCESS 时是正在做的，其他状态是最后做过的';
comment on column execution.unit.state is 'WAITING 等下一道工序、IN_PROCESS 进站了还没出站、HOLD_NG 出站 NG 等处置、DONE 本工单的流程做完了';
comment on column execution.unit.pass_id is '当前（或最后一次）过站记录，出站时用 pass_id + pass_in_time 直接定位分区';

-- ---------- 过站记录：一个在制品在一道工序的一次过站一行，按进站时间按月分区（第 7.3 节） ----------
create table execution.pass_record (
    id             bigint       not null default platform.next_id(),
    in_time        timestamptz  not null,
    unit_id        bigint       not null,
    unit_code      varchar(128) not null,
    work_order_id  bigint       not null,
    batch_id       bigint       not null,
    step_id        bigint       not null,
    operation_id   bigint       not null,
    line_id        bigint,
    station_id     bigint       not null,
    equipment_id   bigint       not null,
    production_day date         not null,
    shift_id       bigint,
    out_time       timestamptz,
    result         varchar(8),
    ng_code        varchar(64),
    params         jsonb,
    in_event       uuid         not null,
    out_event      uuid,
    offline        boolean      not null default false,
    primary key (id, in_time),
    constraint ck_pass_result check (result is null or result in ('OK', 'NG'))
) partition by range (in_time);
create index ix_pass_unit on execution.pass_record (unit_id, in_time);
create index ix_pass_batch_op on execution.pass_record (batch_id, operation_id, production_day);
create index ix_pass_work_order on execution.pass_record (work_order_id, production_day);
comment on table execution.pass_record is '过站记录（按进站时间按月分区；分区由定时任务提前建好，兜底的 default 分区一般是空的）';
comment on column execution.pass_record.production_day is '生产日：班次开始的那一天（夜班过了零点还算前一天），按工厂时区';
comment on column execution.pass_record.params is '出站时设备上报的结果参数（原样保存，参数模板校验以后做）';

create table execution.pass_record_default partition of execution.pass_record default;

-- 建好从本月开始的若干个月的分区（已经有的跳过）。定时任务每天调用一次
create or replace function execution.ensure_pass_partitions(months_ahead int) returns void
language plpgsql as $$
declare
    m date := date_trunc('month', now())::date;
    i int;
    part text;
begin
    for i in 0..months_ahead loop
        part := 'pass_record_' || to_char(m, 'YYYYMM');
        execute format('create table if not exists execution.%I partition of execution.pass_record '
                       'for values from (%L) to (%L)', part, m, (m + interval '1 month')::date);
        m := (m + interval '1 month')::date;
    end loop;
end $$;

select execution.ensure_pass_partitions(1);

-- ---------- 设备事件：同一个 event_id 只处理一次，重复提交返回第一次的结果（第 6.2 节、C16 第 4 条） ----------
create table execution.device_event (
    event_id       uuid         primary key,
    event_type     varchar(16)  not null,
    source         varchar(32),
    line_code      varchar(64),
    equipment_code varchar(64)  not null,
    station_code   varchar(64),
    device_time    timestamptz,
    received_at    timestamptz  not null,
    offline        boolean      not null default false,
    payload        jsonb        not null,
    result         jsonb
);
create index ix_device_event_received on execution.device_event (received_at);
comment on table execution.device_event is '收到的设备事件和处理结果（去重用；以后按时间分区并定期清理）';
