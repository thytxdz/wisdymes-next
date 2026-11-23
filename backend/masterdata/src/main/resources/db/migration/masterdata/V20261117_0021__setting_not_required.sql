-- 设备设定没有"必采"（2026-11-21 决策）：必采是"生产时没采到这个值就提示"，设备设定是下发的设定值，不是采集来的。
update masterdata.operation_param set required = false where param_type = 'SETTING' and required;
alter table masterdata.operation_param
    add constraint ck_operation_param_required check (param_type <> 'SETTING' or not required);
comment on column masterdata.operation_param.required is '必采：生产时没有这个值就提示（产品特性、过程特性；设备设定没有）';
