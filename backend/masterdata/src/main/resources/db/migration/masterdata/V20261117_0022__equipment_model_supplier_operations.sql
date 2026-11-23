-- 设备型号调整（2026-11-21 决策）：
--   1. 厂家从手填文字改成选供应商（类型含"设备"的）；
--   2. 一个型号可以做多道工序（例如同一型号的 OCV 测试仪做 OCV1 和 OCV2）。
-- 原来手填的厂家文字没有对应的供应商，直接去掉（只有开发库里的演示数据）。

create table masterdata.equipment_model_operation (
    model_id     bigint not null references masterdata.equipment_model (id),
    operation_id bigint not null references masterdata.operation (id),
    sort_order   int    not null default 0,
    primary key (model_id, operation_id)
);
create index ix_equipment_model_operation_op on masterdata.equipment_model_operation (operation_id);
comment on table masterdata.equipment_model_operation is '设备型号能做的工序（一个型号可以做多道工序）';

insert into masterdata.equipment_model_operation (model_id, operation_id)
select id, operation_id from masterdata.equipment_model where operation_id is not null;

alter table masterdata.equipment_model
    drop constraint ck_equipment_model_complete,
    drop column operation_id,
    drop column vendor,
    add column supplier_id bigint references masterdata.supplier (id),
    -- 启用前必填：名称（至少一道工序在服务里检查）
    add constraint ck_equipment_model_complete check (status = 'DRAFT' or name is not null);
create index ix_equipment_model_supplier on masterdata.equipment_model (supplier_id);
comment on column masterdata.equipment_model.supplier_id is '设备厂家：供应商类型里有"设备"的供应商';
comment on table masterdata.equipment_model is '设备型号：可以做多道工序；配方按"产品 + 工序 + 设备型号"维护';
