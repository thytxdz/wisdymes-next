-- 物料与线边第 1 批（2026-11-26）：领料、补料、退料单和线边收料记录。
-- 库存本身记在库存核心（inventory schema），这里只有单据。
create table production.material_request (
    id              bigint primary key default platform.next_id(),
    code            varchar(64)  not null,
    type            varchar(16)  not null,
    status          varchar(16)  not null default 'DRAFT',
    warehouse_id    bigint       not null,
    warehouse_code  varchar(64)  not null,
    work_order_id   bigint,
    work_order_code varchar(64),
    reason_code     varchar(64),
    remark          varchar(500),
    submitted_by    varchar(64),
    submitted_at    timestamptz,
    closed_by       varchar(64),
    closed_at       timestamptz,
    version         int          not null default 0,
    created_by      varchar(64)  not null,
    created_at      timestamptz  not null,
    updated_by      varchar(64)  not null,
    updated_at      timestamptz  not null,
    constraint ck_material_request_type check (type in ('PICK', 'SUPPLEMENT', 'RETURN')),
    constraint ck_material_request_status check (status in ('DRAFT', 'SUBMITTED', 'CLOSED', 'CANCELLED')),
    constraint ck_material_request_work_order check ((type = 'RETURN') = (work_order_id is null)),
    constraint ck_material_request_reason check (type = 'PICK' or status = 'DRAFT' or reason_code is not null)
);
create unique index uk_material_request_code on production.material_request (code);
create index ix_material_request_work_order on production.material_request (work_order_id, warehouse_id);
create index ix_material_request_created on production.material_request (created_at desc);
comment on table production.material_request is '线边物料单：PICK 领料、SUPPLEMENT 补料（到线边库），RETURN 退料（从线边库退回仓库）。草稿 → 已提交 → 已关闭，或作废';
comment on column production.material_request.warehouse_id is '线边库（inventory.warehouse，跨模块不建外键）';
comment on column production.material_request.work_order_id is '领料、补料的工单（planning.work_order，跨模块不建外键）；退料不按工单';
comment on column production.material_request.reason_code is '补料原因（字典 production.supplementReason）、退料原因（字典 production.returnReason）';

create table production.material_request_line (
    id           bigint primary key default platform.next_id(),
    request_id   bigint         not null references production.material_request (id) on delete cascade,
    line_no      int            not null,
    material_id  bigint         not null,
    material_code varchar(64)   not null,
    material_name varchar(200),
    unit         varchar(16)    not null,
    plan_qty     numeric(18, 6),
    request_qty  numeric(18, 6) not null,
    received_qty numeric(18, 6) not null default 0,
    lot_id       bigint,
    lot_no       varchar(100),
    constraint ck_material_request_line_qty check (request_qty > 0 and received_qty >= 0 and received_qty <= request_qty)
);
create index ix_material_request_line on production.material_request_line (request_id, line_no);
comment on table production.material_request_line is '线边物料单的行：数量是物料的基本单位。退料行带批次';
comment on column production.material_request_line.plan_qty is '领料、补料：工单 BOM 里这个线边库服务的工序的需求量（换算成基本单位）';
comment on column production.material_request_line.received_qty is '领料、补料：线边已经收到的数量';

create table production.material_receipt (
    id          bigint primary key default platform.next_id(),
    request_id  bigint         not null references production.material_request (id),
    line_id     bigint         not null references production.material_request_line (id),
    lot_id      bigint         not null,
    lot_no      varchar(100)   not null,
    qty         numeric(18, 6) not null,
    movement_id bigint         not null,
    created_by  varchar(64)    not null,
    created_at  timestamptz    not null,
    constraint ck_material_receipt_qty check (qty > 0)
);
create index ix_material_receipt_request on production.material_receipt (request_id);
comment on table production.material_receipt is '线边收料记录：领料、补料单的每次收料（批次、数量、对应的库存流水）';
