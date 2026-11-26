-- 生产管理模块（2026-11-25 新建）：旧系统"生产执行管理"和"生产现场管理"（线边库）合并而来。
-- 这一版只有设备激活批次；过站、在制品、谱系在 execution schema（只由 eip 进程写）。
create schema if not exists production;

-- ---------- 设备激活批次：设备当前做哪个批次；这张表本身就是激活历史 ----------
create table production.equipment_activation (
    id             bigint primary key default platform.next_id(),
    equipment_id   bigint       not null,
    equipment_code varchar(64)  not null,
    batch_id       bigint       not null,
    batch_code     varchar(64)  not null,
    work_order_id  bigint       not null,
    operation_id   bigint       not null,
    line_id        bigint       not null,
    remark         varchar(500),
    started_by     varchar(64)  not null,
    started_at     timestamptz  not null,
    ended_by       varchar(64),
    ended_at       timestamptz,
    end_reason     varchar(24),
    constraint ck_equipment_activation_end check ((ended_at is null) = (end_reason is null)
        and (ended_at is null) = (ended_by is null)),
    constraint ck_equipment_activation_reason check (end_reason is null or end_reason in
        ('REPLACED', 'CANCELLED', 'BATCH_WITHDRAWN', 'BATCH_COMPLETED', 'BATCH_DELETED'))
);
-- 一台设备同一时间只有一个激活
create unique index uk_equipment_activation_active on production.equipment_activation (equipment_id)
    where ended_at is null;
create index ix_equipment_activation_equipment on production.equipment_activation (equipment_id, started_at desc);
create index ix_equipment_activation_batch on production.equipment_activation (batch_id);

comment on table production.equipment_activation is '设备激活批次：设备当前做哪个批次（ended_at 为空的那一行）；结束了的行就是激活历史';
comment on column production.equipment_activation.equipment_id is '设备（masterdata.equipment，跨模块不建外键）';
comment on column production.equipment_activation.equipment_code is '激活时的设备编码（历史里显示用）';
comment on column production.equipment_activation.batch_id is '批次（planning.batch，跨模块不建外键；订单撤回时批次会被删掉）';
comment on column production.equipment_activation.batch_code is '激活时的批次号（批次被删掉后历史里还能看到）';
comment on column production.equipment_activation.work_order_id is '匹配上的工单：批次 × 工单里，工序是设备能做的、产线是设备所在的那一个';
comment on column production.equipment_activation.operation_id is '匹配上的工序';
comment on column production.equipment_activation.line_id is '设备所在的产线（匹配上的工位的产线）';
comment on column production.equipment_activation.end_reason is '结束原因：REPLACED 被新激活顶替、CANCELLED 取消激活、BATCH_WITHDRAWN 批次撤回、BATCH_COMPLETED 批次完工、BATCH_DELETED 批次删除';
