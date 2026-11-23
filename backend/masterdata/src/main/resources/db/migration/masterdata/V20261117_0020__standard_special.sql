-- 特殊特性按产品定（2026-11-21 决策）：客户的特殊特性清单是按产品型号的，不同型号打 ☆ 的项目可能不一样。
-- 工序上的"特殊特性"只是默认值（新建工艺标准时带出来）；每个工艺标准版本自己存一份，产品特性和过程特性都可以标。
-- 过程特性的范围仍然在配方里维护，这里只标它是不是特殊特性。
create table masterdata.process_standard_special (
    standard_id bigint not null references masterdata.process_standard (id),
    param_id    bigint not null references masterdata.operation_param (id),
    primary key (standard_id, param_id)
);
create index ix_process_standard_special_param on masterdata.process_standard_special (param_id);
comment on table masterdata.process_standard_special is '工艺标准里标为特殊特性的参数（产品特性、过程特性）';

comment on column masterdata.operation_param.special is '默认特殊特性：新建工艺标准时带出来的默认值，工艺标准里按产品改';
