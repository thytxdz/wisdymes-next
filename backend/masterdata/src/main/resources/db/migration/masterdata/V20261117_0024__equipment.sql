-- 设备台账（2026-11-21 决策，第 1 批：基本信息、设备类别、位置、资产状态）。
--
-- 设备类别放在设备型号上：PRODUCTION 生产、INSPECTION 检测、ENVIRONMENT 环境、ENERGY 能源、AUXILIARY 辅助。
-- 只有生产类型号要求选工序；非生产设备（除湿机、冷水机、电表、实验室仪器）也进台账，位置选车间或环境区。
--
-- 设备的位置不再存厂区、车间、产线、工序（旧系统重复存，容易对不上）：
--   生产设备挂在工位上（多对多：一台设备可以挂多个工位，例如 OCV1、OCV2 是同一台测试仪；
--   一个工位也可以挂多台设备，例如一个化成工位挂 20 台化成柜），产线、车间、工序都从工位推出来；
--   设备只能挂"型号能做的工序"对应的工位。
--
-- 资产状态（全生命周期）：COMMISSIONING 安装调试 → IN_USE 在用 ⇄ IDLE 闲置 → SCRAPPED 报废 → DISPOSED 已处置。
-- 到货、验收、报废、处置是业务操作（节点），以后做成正式的操作；现在先手动改状态，每次改动记一条记录。
-- 安装调试的设备可以生产（试产数据和量产数据系统里不分开）。

alter table masterdata.equipment_model
    add column category varchar(16) not null default 'PRODUCTION',
    add constraint ck_equipment_model_category check (category in
        ('PRODUCTION', 'INSPECTION', 'ENVIRONMENT', 'ENERGY', 'AUXILIARY'));
comment on column masterdata.equipment_model.category is
    '设备类别：PRODUCTION 生产、INSPECTION 检测、ENVIRONMENT 环境、ENERGY 能源、AUXILIARY 辅助；只有生产类要求选工序';

create table masterdata.equipment (
    id                  bigint primary key default platform.next_id(),
    code                varchar(64)  not null,
    name                varchar(200),
    model_id            bigint references masterdata.equipment_model (id),
    grade               varchar(64),
    asset_status        varchar(16)  not null default 'COMMISSIONING',
    asset_no            varchar(64),
    serial_no           varchar(64),
    manufacture_date    date,
    arrival_date        date,
    acceptance_date     date,
    workshop_id         bigint references masterdata.plant_unit (id),
    env_zone_id         bigint references masterdata.env_zone (id),
    responsible_user_id bigint references platform.user_account (id),
    department_id       bigint references platform.org_unit (id),
    status              varchar(16)  not null default 'DRAFT',
    remark              varchar(500),
    ext                 jsonb        not null default '{}',
    version             int          not null default 0,
    deleted             boolean      not null default false,
    created_by          varchar(64)  not null,
    created_at          timestamptz  not null,
    updated_by          varchar(64)  not null,
    updated_at          timestamptz  not null,
    constraint ck_equipment_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_equipment_asset_status check (asset_status in
        ('COMMISSIONING', 'IN_USE', 'IDLE', 'SCRAPPED', 'DISPOSED')),
    -- 启用前必填：名称、型号
    constraint ck_equipment_complete check (status = 'DRAFT' or (name is not null and model_id is not null))
);
create unique index uk_equipment_code on masterdata.equipment (code) where not deleted;
create index ix_equipment_model on masterdata.equipment (model_id);
create index ix_equipment_workshop on masterdata.equipment (workshop_id);
create index ix_equipment_env_zone on masterdata.equipment (env_zone_id);
comment on table masterdata.equipment is '设备台账：一台设备一条；厂家、能做的工序、告警代码跟着设备型号';
comment on column masterdata.equipment.code is '设备编码，设备接口要用；启用后不能修改';
comment on column masterdata.equipment.grade is '设备等级，业务字典 masterdata.equipmentGrade（预置：关键、一般、特种）';
comment on column masterdata.equipment.asset_status is '资产状态：COMMISSIONING 安装调试、IN_USE 在用、IDLE 闲置、SCRAPPED 报废、DISPOSED 已处置';
comment on column masterdata.equipment.asset_no is '资产编号（财务固定资产号）';
comment on column masterdata.equipment.serial_no is '出厂编号';
comment on column masterdata.equipment.workshop_id is '所在车间：非生产设备填；生产设备的车间从工位推出来';
comment on column masterdata.equipment.env_zone_id is '所在环境区（干燥房、洁净区这类），可以不填';
comment on column masterdata.equipment.responsible_user_id is '责任人';
comment on column masterdata.equipment.department_id is '使用部门';

create table masterdata.equipment_station (
    equipment_id bigint not null references masterdata.equipment (id),
    station_id   bigint not null references masterdata.plant_unit (id),
    primary key (equipment_id, station_id)
);
create index ix_equipment_station_station on masterdata.equipment_station (station_id);
comment on table masterdata.equipment_station is '设备挂在哪些工位上（多对多）';

create table masterdata.equipment_asset_log (
    id           bigint primary key default platform.next_id(),
    equipment_id bigint       not null references masterdata.equipment (id),
    from_status  varchar(16),
    to_status    varchar(16)  not null,
    changed_on   date         not null,
    remark       varchar(500),
    changed_by   varchar(64)  not null,
    changed_at   timestamptz  not null default now()
);
create index ix_equipment_asset_log on masterdata.equipment_asset_log (equipment_id, changed_at);
comment on table masterdata.equipment_asset_log is '资产状态的变化记录（现在是手动改；以后由到货、验收、报废、处置这些业务操作写入）';
comment on column masterdata.equipment_asset_log.changed_on is '业务日期（例如哪天验收、哪天报废），可以和录入时间不同';
