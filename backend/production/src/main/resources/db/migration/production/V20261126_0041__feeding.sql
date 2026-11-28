-- 上料、下料、上料点库存调整、投料拦截（2026-11-26，物料与线边第 2 批）。
-- 上料点上的料记在库存核心的上料点位置上（一套账）；这里记上料的时间窗（追溯用）、调整记录、拦截记录和校验设置。

-- ---------- 上料记录：一次上料一行，下料时补上下料时间和剩余量 ----------
create table production.material_load (
    id               bigint primary key default platform.next_id(),
    feeding_point_id bigint         not null,
    point_code       varchar(100)   not null,
    location_id      bigint         not null,
    equipment_ids    jsonb          not null default '[]',
    equipment_codes  varchar(500),
    line_id          bigint,
    operation_id     bigint,
    warehouse_id     bigint         not null,
    lot_id           bigint         not null,
    lot_no           varchar(100)   not null,
    material_id      bigint         not null,
    loaded_qty       numeric(18, 6) not null,
    current_qty      numeric(18, 6) not null,
    remaining_qty    numeric(18, 6),
    consumed_qty     numeric(18, 6),
    batch_id         bigint,
    batch_code       varchar(64),
    work_order_id    bigint,
    status           varchar(16)    not null default 'LOADED',
    remark           varchar(500),
    version          int            not null default 0,
    loaded_by        varchar(64)    not null,
    loaded_at        timestamptz    not null,
    unloaded_by      varchar(64),
    unloaded_at      timestamptz,
    constraint ck_material_load_status check (status in ('LOADED', 'UNLOADED')),
    constraint ck_material_load_qty check (loaded_qty > 0 and current_qty >= 0)
);
-- 一个上料点同一时间只有一个在用的批次
create unique index uk_material_load_active on production.material_load (feeding_point_id) where status = 'LOADED';
create index ix_material_load_point on production.material_load (feeding_point_id, loaded_at desc);
create index ix_material_load_lot on production.material_load (lot_id);
create index ix_material_load_time on production.material_load (loaded_at desc);
comment on table production.material_load is '上料记录（时间窗）：批次在上料点上的起止时间，追溯时用"这段时间这台设备的产出用了这个批次"。数量是物料的基本单位';
comment on column production.material_load.location_id is '库存核心里上料点的库存位置（inventory.warehouse，类型 FEEDING_POINT）';
comment on column production.material_load.warehouse_id is '料从哪个线边库来（下料时剩余量退回这里）';
comment on column production.material_load.current_qty is '上料点上现在的数量（上料量 ± 调整）；下料时剩余量退回线边库，差额记为消耗';
comment on column production.material_load.batch_id is '上料时设备激活的批次（没激活时为空）';

-- ---------- 上料点库存调整 ----------
create table production.point_adjustment (
    id          bigint primary key default platform.next_id(),
    load_id     bigint         not null references production.material_load (id),
    mode        varchar(16)    not null,
    qty_before  numeric(18, 6) not null,
    qty_after   numeric(18, 6) not null,
    reason_code varchar(64)    not null,
    remark      varchar(500),
    created_by  varchar(64)    not null,
    created_at  timestamptz    not null,
    constraint ck_point_adjustment_mode check (mode in ('WRITE_OFF', 'TRANSFER'))
);
create index ix_point_adjustment_load on production.point_adjustment (load_id);
comment on table production.point_adjustment is '上料点库存调整：WRITE_OFF 平账（只改上料点，差额直接核销）、TRANSFER 正常调整（差额和线边库互相挪）';

-- ---------- 投料拦截记录 ----------
create table production.feed_check_record (
    id               bigint primary key default platform.next_id(),
    level            varchar(8)    not null,
    check_code       varchar(32)   not null,
    message          varchar(1000) not null,
    action           varchar(16)   not null,
    feeding_point_id bigint,
    point_code       varchar(100),
    equipment_id     bigint,
    equipment_code   varchar(64),
    line_id          bigint,
    operation_id     bigint,
    lot_id           bigint,
    lot_no           varchar(100),
    material_id      bigint,
    batch_code       varchar(64),
    work_order_id    bigint,
    created_by       varchar(64)   not null,
    created_at       timestamptz   not null,
    constraint ck_feed_check_record_level check (level in ('BLOCK', 'WARN'))
);
create index ix_feed_check_record_time on production.feed_check_record (created_at desc);
comment on table production.feed_check_record is '投料拦截记录：上料校验没通过的。BLOCK 拦下了（没上成），WARN 只提醒（上了）';

-- 投料校验设置（拦截 / 提醒 / 关闭）用系统配置（production.feeding.*），不单独建表

-- ---------- 防重复提交：客户端生成的请求号，重试时返回第一次的结果 ----------
create table production.request_log (
    idempotency_key varchar(100) primary key,
    endpoint        varchar(64)  not null,
    response        text,
    created_by      varchar(64)  not null,
    created_at      timestamptz  not null
);
comment on table production.request_log is '防重复提交（2026-11-26）：上料、下料、收料带请求头 Idempotency-Key，同一个请求号只处理一次';
