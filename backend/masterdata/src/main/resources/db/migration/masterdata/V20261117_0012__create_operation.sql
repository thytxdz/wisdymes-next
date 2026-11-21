-- 工序和工序参数（2026-11-19 决策，对齐 ISA-95 的 Process Segment / Process Segment Parameter）。
--
-- 工序只定义"这一步做什么、有哪些参数"，和产品无关；参数的上下限放在以后的工艺标准里（按产品 + 产线）。
-- 不同厂家设备对同一参数的编码不同，以后在设备模块按设备型号做参数映射，这里只放标准参数。
-- 旧系统的 OP_URL、下发工单、自动转交、按工序建表等都不迁移；断网时允许生产以后做生产执行时再定。
create table masterdata.operation (
    id           bigint primary key default platform.next_id(),
    code         varchar(64)  not null,
    names        jsonb        not null default '{}',
    area_id      bigint references masterdata.plant_unit (id),
    polarity     varchar(16)  not null default 'NONE',
    report_point boolean      not null default false,
    coding_point boolean      not null default false,
    sort_order   int          not null default 0,
    status       varchar(16)  not null default 'DRAFT',
    remark       varchar(500),
    ext          jsonb        not null default '{}',
    version      int          not null default 0,
    deleted      boolean      not null default false,
    created_by   varchar(64)  not null,
    created_at   timestamptz  not null,
    updated_by   varchar(64)  not null,
    updated_at   timestamptz  not null,
    constraint ck_operation_polarity check (polarity in ('CATHODE', 'ANODE', 'NONE')),
    constraint ck_operation_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    -- 启用前必填：名称
    constraint ck_operation_complete check (status = 'DRAFT' or names <> '{}'::jsonb)
);
create unique index uk_operation_code on masterdata.operation (code) where not deleted;
create index ix_operation_area on masterdata.operation (area_id);

comment on table masterdata.operation is '工序（ISA-95 Process Segment）：这一步做什么，和产品无关';
comment on column masterdata.operation.code is '工序编码，设备接口和条码规则会用到；启用后不能修改';
comment on column masterdata.operation.names is '各语言的名称，例如 {"zh-CN":"正极涂布","en-US":"Cathode coating"}';
comment on column masterdata.operation.area_id is '所属工段（plant_unit 里 kind = AREA 的节点），代替旧系统的工序类型 OP_TYPE；可以不填';
comment on column masterdata.operation.polarity is '极性：CATHODE 正极、ANODE 负极、NONE 不区分';
comment on column masterdata.operation.report_point is '报工工序：在这道工序报工（长期默认值，工艺流程里不再设置）';
comment on column masterdata.operation.coding_point is '赋码工序：在这道工序给产品赋码（喷码、刻码），长期默认值';
comment on column masterdata.operation.sort_order is '列表里的显示顺序；工艺流程里的工序顺序另外定';

-- 工序参数：一张表，按参数类型分 4 类（页面上 4 个页签）。
--   PRODUCT_RESULT    产品结果参数：工序完成后对产品的测量/检验结果，可以参与 OK/NG 判定、做 SPC
--   PRODUCT_PROCESS   产品过程参数：生产中在线连续测量的产品特性（在线面密度、在线厚度），只按时间记录、
--                     不对应位置（米数）；不参与判定，超限推送消息
--   EQUIPMENT_PROCESS 设备过程参数：设备施加条件的实际值（焊接压力、张力、烘箱温度）；不参与判定，超限推送消息
--   EQUIPMENT_SETTING 设备设定参数：配方 / 设定值
-- 同一个物理量在过程和结果里都出现时，定义成两个参数（例如在线面密度和平均面密度）。
create table masterdata.operation_param (
    id            bigint primary key default platform.next_id(),
    operation_id  bigint       not null references masterdata.operation (id),
    param_type    varchar(32)  not null,
    code          varchar(64)  not null,
    names         jsonb        not null default '{}',
    data_type     varchar(16)  not null,
    unit          varchar(64),
    decimals      int,
    required      boolean      not null default false,
    judge         boolean      not null default false,
    spc           boolean      not null default false,
    source        varchar(16),
    collect_mode  varchar(16),
    setting_code  varchar(64),
    sort_order    int          not null default 0,
    remark        varchar(500),
    created_by    varchar(64)  not null,
    created_at    timestamptz  not null,
    updated_by    varchar(64)  not null,
    updated_at    timestamptz  not null,
    constraint ck_operation_param_type check (param_type in
        ('PRODUCT_RESULT', 'PRODUCT_PROCESS', 'EQUIPMENT_PROCESS', 'EQUIPMENT_SETTING')),
    constraint ck_operation_param_data_type check (data_type in ('NUMBER', 'TEXT', 'BOOLEAN')),
    constraint ck_operation_param_decimals check (decimals is null or decimals between 0 and 6),
    -- 单位、小数位只对数值有意义
    constraint ck_operation_param_number check (data_type = 'NUMBER' or (unit is null and decimals is null)),
    -- 判定、SPC、数据来源只有产品结果参数有
    constraint ck_operation_param_result check (param_type = 'PRODUCT_RESULT' or (not judge and not spc and source is null)),
    constraint ck_operation_param_source check (source is null or source in ('EQUIPMENT', 'MANUAL')),
    -- 采集方式、对应的设定参数只有设备过程参数有
    constraint ck_operation_param_equipment check (param_type = 'EQUIPMENT_PROCESS'
        or (collect_mode is null and setting_code is null)),
    constraint ck_operation_param_collect check (collect_mode is null or collect_mode in ('PER_UNIT', 'SAMPLED'))
);
create unique index uk_operation_param_code on masterdata.operation_param (operation_id, code);

comment on table masterdata.operation_param is '工序参数（ISA-95 Process Segment Parameter），随工序一起保存；上下限放在工艺标准里';
comment on column masterdata.operation_param.param_type is '参数类型：PRODUCT_RESULT 产品结果、PRODUCT_PROCESS 产品过程、EQUIPMENT_PROCESS 设备过程、EQUIPMENT_SETTING 设备设定';
comment on column masterdata.operation_param.code is '参数编码，同一道工序里唯一；各厂家设备自己的编码以后在设备型号上映射';
comment on column masterdata.operation_param.data_type is '数据类型：NUMBER 数值、TEXT 文本、BOOLEAN 是否';
comment on column masterdata.operation_param.unit is '单位，业务字典 masterdata.paramUnit 的值（只有数值有）';
comment on column masterdata.operation_param.required is '必采：生产时没有这个值就提示';
comment on column masterdata.operation_param.judge is '参与 OK/NG 判定（只有产品结果参数）';
comment on column masterdata.operation_param.spc is '做 SPC（只有产品结果参数）';
comment on column masterdata.operation_param.source is '数据来源（只有产品结果参数）：EQUIPMENT 设备采集、MANUAL 人工录入';
comment on column masterdata.operation_param.collect_mode is '采集方式（只有设备过程参数）：PER_UNIT 按产品上报、SAMPLED 按时间采样';
comment on column masterdata.operation_param.setting_code is '对应的设定参数编码（只有设备过程参数，同一工序里的设备设定参数），用来比较实际值和设定值';

-- 工位做哪道工序：一个工位只做一道工序，一道工序在一条线上可以有多个工位。产线有哪些工序由工位推出来。
alter table masterdata.plant_unit add column operation_id bigint references masterdata.operation (id);
alter table masterdata.plant_unit add constraint ck_plant_unit_operation check (kind = 'STATION' or operation_id is null);
create index ix_plant_unit_operation on masterdata.plant_unit (operation_id);
comment on column masterdata.plant_unit.operation_id is '工位做的工序（只有工位有）';
