-- 上料点也是库存位置（2026-11-26）：上了料还没用完的料记在上料点上，一套账。
-- 第一次上料时由库存核心自动建，编码 = "@" + 上料点编码，不在仓库页面里出现。
alter table inventory.warehouse drop constraint ck_warehouse_kind;
alter table inventory.warehouse
    add constraint ck_warehouse_kind check (kind in ('RAW', 'FINISHED', 'LINE_SIDE', 'FEEDING_POINT'));
alter table inventory.warehouse add column feeding_point_id bigint;
create unique index uk_warehouse_feeding_point on inventory.warehouse (feeding_point_id)
    where feeding_point_id is not null and not deleted;
comment on column inventory.warehouse.feeding_point_id is '类型是 FEEDING_POINT 时对应的上料点（masterdata.feeding_point，跨模块不建外键）';
comment on column inventory.warehouse.kind is 'RAW 原材料库、FINISHED 成品库、LINE_SIDE 线边库、FEEDING_POINT 上料点';
comment on column inventory.stock_movement.movement_type is 'INIT 期初、RECEIPT_TO_LINE 线边收料、RETURN_FROM_LINE 线边退料、ADJUST 调整、LOAD_TO_POINT 上料、UNLOAD_FROM_POINT 下料、CONSUME_UNLOAD 下料消耗、ADJUST_POINT 上料点调整';
create index ix_material_lot_no_upper on inventory.material_lot (upper(lot_no));
