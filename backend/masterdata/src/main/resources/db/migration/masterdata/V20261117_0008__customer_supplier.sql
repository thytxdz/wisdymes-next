-- 客户和供应商（2026-11-17 决策）：分成两张表，因为 ERP 里客户编码和供应商编码通常是两套，可能重复。
-- 联系人只保留一个。旧系统的"标识符"和 6 个固定扩展字段不要了，统一用 ext。
-- 国家 / 地区用 ISO 3166-1 两位字母代码（例如 CN、DE、US），界面按用户语言显示名称。
create table masterdata.customer (
    id            bigint primary key default platform.next_id(),
    code          varchar(64)  not null,
    name          varchar(200),
    short_name    varchar(100),
    country       varchar(2),
    address       varchar(500),
    contact_name  varchar(100),
    contact_phone varchar(50),
    contact_email varchar(200),
    status        varchar(16)  not null default 'DRAFT',
    remark        varchar(500),
    ext           jsonb        not null default '{}',
    version       int          not null default 0,
    deleted       boolean      not null default false,
    created_by    varchar(64)  not null,
    created_at    timestamptz  not null,
    updated_by    varchar(64)  not null,
    updated_at    timestamptz  not null,
    constraint ck_customer_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_customer_complete check (status = 'DRAFT' or name is not null)
);
create unique index uk_customer_code on masterdata.customer (code) where not deleted;
comment on table masterdata.customer is '客户';
comment on column masterdata.customer.code is '客户编码，和 ERP 一致；启用后不能修改';
comment on column masterdata.customer.short_name is '简称，用在标签、看板这类地方';
comment on column masterdata.customer.country is '国家 / 地区，ISO 3166-1 两位字母代码';

create table masterdata.supplier (
    id            bigint primary key default platform.next_id(),
    code          varchar(64)  not null,
    name          varchar(200),
    short_name    varchar(100),
    supplier_type varchar(64),
    country       varchar(2),
    address       varchar(500),
    contact_name  varchar(100),
    contact_phone varchar(50),
    contact_email varchar(200),
    status        varchar(16)  not null default 'DRAFT',
    remark        varchar(500),
    ext           jsonb        not null default '{}',
    version       int          not null default 0,
    deleted       boolean      not null default false,
    created_by    varchar(64)  not null,
    created_at    timestamptz  not null,
    updated_by    varchar(64)  not null,
    updated_at    timestamptz  not null,
    constraint ck_supplier_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_supplier_complete check (status = 'DRAFT' or name is not null)
);
create unique index uk_supplier_code on masterdata.supplier (code) where not deleted;
comment on table masterdata.supplier is '供应商';
comment on column masterdata.supplier.code is '供应商编码，和 ERP 一致；启用后不能修改';
comment on column masterdata.supplier.supplier_type is '供应商类型，业务字典 masterdata.supplierType（原材料、设备、工装备件、辅材、劳保……）';
comment on column masterdata.supplier.country is '国家 / 地区，ISO 3166-1 两位字母代码';

-- 物料的供应商（可以有多个）。以后做合格供应商清单时在这张表上加审批、有效期等。
create table masterdata.material_supplier (
    id          bigint primary key default platform.next_id(),
    material_id bigint      not null references masterdata.material (id),
    supplier_id bigint      not null references masterdata.supplier (id),
    created_by  varchar(64) not null,
    created_at  timestamptz not null,
    updated_by  varchar(64) not null,
    updated_at  timestamptz not null
);
create unique index uk_material_supplier on masterdata.material_supplier (material_id, supplier_id);
create index ix_material_supplier_supplier on masterdata.material_supplier (supplier_id);
comment on table masterdata.material_supplier is '物料的供应商（多个）';
