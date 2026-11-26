-- 库存核心（2026-11-26 新建）：仓库、物料批次、库存、库存流水。
-- 一套账：仓储（以后）和生产管理的线边库都在这里记账，所有库存变化都通过过账接口，每次过账写一条流水。
create schema if not exists inventory;

-- ---------- 仓库：线边库也是仓库的一种（kind = LINE_SIDE），页面在生产管理 ----------
create table inventory.warehouse (
    id         bigint primary key default platform.next_id(),
    code       varchar(64)  not null,
    name       varchar(200),
    kind       varchar(16)  not null,
    status     varchar(16)  not null default 'DRAFT',
    remark     varchar(500),
    version    int          not null default 0,
    deleted    boolean      not null default false,
    created_by varchar(64)  not null,
    created_at timestamptz  not null,
    updated_by varchar(64)  not null,
    updated_at timestamptz  not null,
    constraint ck_warehouse_kind check (kind in ('RAW', 'FINISHED', 'LINE_SIDE')),
    constraint ck_warehouse_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_warehouse_complete check (status = 'DRAFT' or name is not null)
);
create unique index uk_warehouse_code on inventory.warehouse (code) where not deleted;
comment on table inventory.warehouse is '仓库：原材料库、成品库（仓储管理）和线边库（生产管理）。还没有库区、库位';
comment on column inventory.warehouse.kind is 'RAW 原材料库、FINISHED 成品库、LINE_SIDE 线边库';

-- 线边库服务的产线和工序（关联表，不用逗号字符串）
create table inventory.warehouse_line (
    warehouse_id bigint not null references inventory.warehouse (id),
    line_id      bigint not null,
    primary key (warehouse_id, line_id)
);
comment on table inventory.warehouse_line is '线边库服务的产线（masterdata.plant_unit 的 LINE，跨模块不建外键）';

create table inventory.warehouse_operation (
    warehouse_id bigint not null references inventory.warehouse (id),
    operation_id bigint not null,
    primary key (warehouse_id, operation_id)
);
comment on table inventory.warehouse_operation is '线边库服务的工序（masterdata.operation，跨模块不建外键）：领料时只算这些工序的 BOM 需求';

-- ---------- 物料批次 ----------
create table inventory.material_lot (
    id             bigint primary key default platform.next_id(),
    material_id    bigint       not null,
    lot_no         varchar(100) not null,
    supplier_id    bigint,
    supplier_lot   varchar(100),
    mfg_date       date,
    expiry_date    date,
    quality_status varchar(16)  not null default 'RELEASED',
    remark         varchar(500),
    version        int          not null default 0,
    created_by     varchar(64)  not null,
    created_at     timestamptz  not null,
    updated_by     varchar(64)  not null,
    updated_at     timestamptz  not null,
    constraint ck_material_lot_quality check (quality_status in ('RELEASED', 'QUARANTINE', 'BLOCKED'))
);
create unique index uk_material_lot on inventory.material_lot (material_id, lot_no);
create index ix_material_lot_no on inventory.material_lot (lot_no);
comment on table inventory.material_lot is '物料批次（ISA-95 Material Lot）：同一物料的批次号不重复。数量的单位是物料的基本单位';
comment on column inventory.material_lot.quality_status is 'RELEASED 放行、QUARANTINE 待检、BLOCKED 冻结。还没有质量模块，收料时默认放行';

-- ---------- 库存：仓库 × 批次 ----------
create table inventory.stock (
    id           bigint primary key default platform.next_id(),
    warehouse_id bigint         not null references inventory.warehouse (id),
    lot_id       bigint         not null references inventory.material_lot (id),
    material_id  bigint         not null,
    qty          numeric(18, 6) not null,
    updated_at   timestamptz    not null,
    constraint ck_stock_qty check (qty >= 0)
);
create unique index uk_stock on inventory.stock (warehouse_id, lot_id);
create index ix_stock_material on inventory.stock (material_id);
create index ix_stock_lot on inventory.stock (lot_id);
comment on table inventory.stock is '库存：每个仓库里每个批次的数量（基本单位）。只能通过过账改，数量不能小于 0（不够就拒绝，不会悄悄扣到 0）';

-- ---------- 库存流水：只能新增 ----------
create table inventory.stock_movement (
    id            bigint primary key default platform.next_id(),
    movement_type varchar(24)    not null,
    warehouse_id  bigint         not null references inventory.warehouse (id),
    lot_id        bigint         not null references inventory.material_lot (id),
    material_id   bigint         not null,
    qty_delta     numeric(18, 6) not null,
    qty_after     numeric(18, 6) not null,
    ref_doc_type  varchar(32),
    ref_doc_id    bigint,
    ref_doc_code  varchar(64),
    ref_line_id   bigint,
    reason_code   varchar(64),
    remark        varchar(500),
    created_by    varchar(64)    not null,
    created_at    timestamptz    not null,
    constraint ck_stock_movement_delta check (qty_delta <> 0)
);
create index ix_stock_movement_lot on inventory.stock_movement (lot_id, created_at desc);
create index ix_stock_movement_warehouse on inventory.stock_movement (warehouse_id, created_at desc);
create index ix_stock_movement_doc on inventory.stock_movement (ref_doc_id);
comment on table inventory.stock_movement is '库存流水：每次过账一条，带过账后的结存。只能新增，不能修改和删除';
comment on column inventory.stock_movement.movement_type is 'INIT 期初、RECEIPT_TO_LINE 线边收料、RETURN_FROM_LINE 线边退料、ADJUST 调整；以后还有上料、下料、仓储收发';

create function inventory.reject_stock_movement_change() returns trigger
    language plpgsql as
$$
begin
    raise exception 'inventory.stock_movement 只允许新增，不能修改或删除';
end;
$$;

create trigger trg_stock_movement_append_only
    before update or delete on inventory.stock_movement
    for each row execute function inventory.reject_stock_movement_change();
