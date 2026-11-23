-- 工序参数改成三类，对齐客户的控制计划 / 特殊特性清单（2026-11-21 决策）：
--   PRODUCT 产品特性：已经产出的产品的性质（涂布出来的那一段也算已经产出，所以在线面密度是产品特性）。
--           采集方式：PER_UNIT 按产品（每卷 / 每颗一个值，可以判 OK/NG、做 SPC），
--                     SAMPLED 连续测（在线测已产出的部分，超限推送消息）；放在工艺标准里。
--   PROCESS 过程特性：还没产出、正在加工的状态，包括设备条件和物料的中间状态（例如浆料在整罐做完前的温度，是一条曲线）。
--           采集方式：PER_UNIT 按产品（每件一个值，例如焊接压力），SAMPLED 按时间采样（曲线）；放在配方里。
--   SETTING 设备设定：设定值，放在配方里。
-- 原来的四类：产品结果、产品过程 → 产品特性（按产品 / 连续测）；设备过程 → 过程特性；设备设定 → 设备设定。
-- 另外加"特殊特性"标记（客户特殊特性清单里的 ☆），只有产品特性和过程特性有。

alter table masterdata.operation_param
    drop constraint ck_operation_param_type,
    drop constraint ck_operation_param_result,
    drop constraint ck_operation_param_equipment;

update masterdata.operation_param
set collect_mode = case param_type
                       when 'PRODUCT_RESULT' then 'PER_UNIT'
                       when 'PRODUCT_PROCESS' then 'SAMPLED'
                       when 'EQUIPMENT_PROCESS' then coalesce(collect_mode, 'SAMPLED')
                   end,
    source       = case when param_type = 'EQUIPMENT_SETTING' then null else coalesce(source, 'EQUIPMENT') end,
    judge        = judge and param_type = 'PRODUCT_RESULT',
    spc          = spc and param_type = 'PRODUCT_RESULT',
    param_type   = case param_type
                       when 'PRODUCT_RESULT' then 'PRODUCT'
                       when 'PRODUCT_PROCESS' then 'PRODUCT'
                       when 'EQUIPMENT_PROCESS' then 'PROCESS'
                       else 'SETTING'
                   end;

alter table masterdata.operation_param
    add column special boolean not null default false,
    add constraint ck_operation_param_type check (param_type in ('PRODUCT', 'PROCESS', 'SETTING')),
    -- 产品特性、过程特性都要有采集方式和数据来源；设备设定没有
    add constraint ck_operation_param_mode check ((param_type = 'SETTING') = (collect_mode is null)),
    add constraint ck_operation_param_source_type check ((param_type = 'SETTING') = (source is null)),
    -- 判定、SPC 只有"按产品"采集的产品特性有
    add constraint ck_operation_param_judge check ((not judge and not spc)
        or (param_type = 'PRODUCT' and collect_mode = 'PER_UNIT')),
    -- 对应的设定参数只有过程特性有
    add constraint ck_operation_param_setting check (param_type = 'PROCESS' or setting_code is null),
    add constraint ck_operation_param_special check (param_type <> 'SETTING' or not special);

comment on table masterdata.operation_param is '工序参数（ISA-95 Process Segment Parameter）：产品特性、过程特性、设备设定；上下限放在工艺标准和配方里';
comment on column masterdata.operation_param.param_type is '参数类型：PRODUCT 产品特性、PROCESS 过程特性、SETTING 设备设定';
comment on column masterdata.operation_param.collect_mode is '采集方式：PER_UNIT 按产品（每卷 / 每颗 / 每件一个值）、SAMPLED 连续测 / 按时间采样；设备设定没有';
comment on column masterdata.operation_param.source is '数据来源：EQUIPMENT 设备采集、MANUAL 人工录入；设备设定没有';
comment on column masterdata.operation_param.judge is '参与 OK/NG 判定（只有按产品采集的产品特性）';
comment on column masterdata.operation_param.spc is '做 SPC（只有按产品采集的产品特性）';
comment on column masterdata.operation_param.setting_code is '对应的设定参数编码（只有过程特性）';
comment on column masterdata.operation_param.special is '特殊特性（客户特殊特性清单里的 ☆），只有产品特性、过程特性有';
