-- 设备型号、工艺标准、配方（2026-11-21 决策）。
--
-- 分工：工艺标准管"产品要达到什么"（产品过程参数、产品结果参数的上下限），按产品维护；
--       配方管"设备怎么做"（设备设定参数的设定值和允许范围、设备过程参数实际值的范围，以及匀浆、化成的工步），
--       按"产品 + 工序 + 设备型号"维护。
-- 版本规则：启用后不能改，要改就复制出新版本（升版）；只有草稿能删除；
--           已启用、生效日期不晚于今天的版本里最新的那个是生产时用的版本。

-- ---------- 设备型号（最小版，以后做设备模块时扩充：设备挂在型号下、厂家参数编码映射） ----------
create table masterdata.equipment_model (
    id           bigint primary key default platform.next_id(),
    code         varchar(64)  not null,
    name         varchar(200),
    vendor       varchar(200),
    operation_id bigint references masterdata.operation (id),
    status       varchar(16)  not null default 'DRAFT',
    remark       varchar(500),
    ext          jsonb        not null default '{}',
    version      int          not null default 0,
    deleted      boolean      not null default false,
    created_by   varchar(64)  not null,
    created_at   timestamptz  not null,
    updated_by   varchar(64)  not null,
    updated_at   timestamptz  not null,
    constraint ck_equipment_model_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    -- 启用前必填：名称、工序
    constraint ck_equipment_model_complete check (status = 'DRAFT' or (name is not null and operation_id is not null))
);
create unique index uk_equipment_model_code on masterdata.equipment_model (code) where not deleted;
create index ix_equipment_model_operation on masterdata.equipment_model (operation_id);
comment on table masterdata.equipment_model is '设备型号：一个型号只做一道工序；配方按型号维护';
comment on column masterdata.equipment_model.vendor is '设备厂家';
comment on column masterdata.equipment_model.operation_id is '这个型号做的工序（启用前必填）';

-- ---------- 工艺标准 ----------
create table masterdata.process_standard (
    id             bigint primary key default platform.next_id(),
    material_id    bigint       not null references masterdata.material (id),
    revision       varchar(20)  not null,
    effective_date date,
    status         varchar(16)  not null default 'DRAFT',
    remark         varchar(500),
    ext            jsonb        not null default '{}',
    version        int          not null default 0,
    deleted        boolean      not null default false,
    created_by     varchar(64)  not null,
    created_at     timestamptz  not null,
    updated_by     varchar(64)  not null,
    updated_at     timestamptz  not null,
    constraint ck_process_standard_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_process_standard_complete check (status = 'DRAFT' or effective_date is not null)
);
create unique index uk_process_standard_revision on masterdata.process_standard (material_id, revision)
    where not deleted;
comment on table masterdata.process_standard is '工艺标准：一个产品的一个版本，定义各工序产品过程参数、产品结果参数的标准';

create table masterdata.process_standard_item (
    id          bigint primary key default platform.next_id(),
    standard_id bigint        not null references masterdata.process_standard (id),
    param_id    bigint        not null references masterdata.operation_param (id),
    lower_limit numeric(18, 6),
    target      numeric(18, 6),
    upper_limit numeric(18, 6),
    target_text varchar(200),
    remark      varchar(500),
    sort_order  int           not null default 0,
    constraint ck_process_standard_item_range check (
        (lower_limit is null or upper_limit is null or lower_limit <= upper_limit)
        and (target is null or lower_limit is null or lower_limit <= target)
        and (target is null or upper_limit is null or target <= upper_limit))
);
create unique index uk_process_standard_item on masterdata.process_standard_item (standard_id, param_id);
create index ix_process_standard_item_param on masterdata.process_standard_item (param_id);
comment on table masterdata.process_standard_item is '工艺标准的参数行：数值参数填下限 / 标准值 / 上限，是否、文本参数填期望值';
comment on column masterdata.process_standard_item.target_text is '是否、文本参数的期望值（是否参数存 true / false）';

-- ---------- 配方 ----------
create table masterdata.recipe (
    id                   bigint primary key default platform.next_id(),
    recipe_type          varchar(16)  not null,
    material_id          bigint       not null references masterdata.material (id),
    operation_id         bigint       not null references masterdata.operation (id),
    equipment_model_id   bigint references masterdata.equipment_model (id),
    revision             varchar(20)  not null,
    effective_date       date,
    equipment_recipe_code varchar(64),
    target_solid_content numeric(7, 4),
    status               varchar(16)  not null default 'DRAFT',
    remark               varchar(500),
    ext                  jsonb        not null default '{}',
    version              int          not null default 0,
    deleted              boolean      not null default false,
    created_by           varchar(64)  not null,
    created_at           timestamptz  not null,
    updated_by           varchar(64)  not null,
    updated_at           timestamptz  not null,
    constraint ck_recipe_type check (recipe_type in ('PARAMETER', 'MIXING', 'FORMATION')),
    constraint ck_recipe_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_recipe_complete check (status = 'DRAFT' or effective_date is not null),
    constraint ck_recipe_solid check (recipe_type = 'MIXING' or target_solid_content is null),
    constraint ck_recipe_solid_range check (target_solid_content is null
        or (target_solid_content > 0 and target_solid_content <= 100))
);
create unique index uk_recipe_revision on masterdata.recipe (material_id, operation_id,
    coalesce(equipment_model_id, 0), revision) where not deleted;
create index ix_recipe_model on masterdata.recipe (equipment_model_id);
comment on table masterdata.recipe is '配方：设备怎么做。PARAMETER 参数配方、MIXING 匀浆制胶配方、FORMATION 化成分容工步配方';
comment on column masterdata.recipe.equipment_model_id is '设备型号；为空表示这道工序的所有型号通用（有专用的型号配方时优先用专用的）';
comment on column masterdata.recipe.equipment_recipe_code is '设备上的配方号 / 程序号；工步在设备厂家系统里维护时，MES 只记这个号';
comment on column masterdata.recipe.target_solid_content is '匀浆制胶：浆料（胶液）的目标固含量 %';

create table masterdata.recipe_param (
    id          bigint primary key default platform.next_id(),
    recipe_id   bigint        not null references masterdata.recipe (id),
    param_id    bigint        not null references masterdata.operation_param (id),
    target      numeric(18, 6),
    lower_limit numeric(18, 6),
    upper_limit numeric(18, 6),
    target_text varchar(200),
    mode        varchar(16),
    remark      varchar(500),
    sort_order  int           not null default 0,
    constraint ck_recipe_param_mode check (mode is null or mode in ('DOWNLOAD', 'CHECK')),
    constraint ck_recipe_param_range check (
        (lower_limit is null or upper_limit is null or lower_limit <= upper_limit)
        and (target is null or lower_limit is null or lower_limit <= target)
        and (target is null or upper_limit is null or target <= upper_limit))
);
create unique index uk_recipe_param on masterdata.recipe_param (recipe_id, param_id);
create index ix_recipe_param_param on masterdata.recipe_param (param_id);
comment on table masterdata.recipe_param is '配方的参数：设备设定参数填设定值 + 允许范围 + 方式；设备过程参数填实际值的范围';
comment on column masterdata.recipe_param.mode is '设备设定参数的方式：DOWNLOAD 下发给设备、CHECK 只校验（设备不支持下发，人工设定）';

create table masterdata.recipe_material (
    id            bigint primary key default platform.next_id(),
    recipe_id     bigint        not null references masterdata.recipe (id),
    line_no       int           not null,
    material_id   bigint        not null references masterdata.material (id),
    kind          varchar(16)   not null,
    dry_ratio     numeric(9, 4),
    solid_content numeric(7, 4),
    remark        varchar(500),
    constraint ck_recipe_material_kind check (kind in
        ('ACTIVE', 'CONDUCTIVE', 'BINDER', 'ADDITIVE', 'GLUE', 'SOLVENT')),
    constraint ck_recipe_material_solid check (solid_content is null
        or (solid_content > 0 and solid_content <= 100))
);
create unique index uk_recipe_material on masterdata.recipe_material (recipe_id, material_id);
create index ix_recipe_material_material on masterdata.recipe_material (material_id);
comment on table masterdata.recipe_material is '匀浆制胶配方的物料配比';
comment on column masterdata.recipe_material.kind is '物料类别：ACTIVE 活性物质、CONDUCTIVE 导电剂、BINDER 粘结剂、ADDITIVE 添加剂、GLUE 胶液、SOLVENT 溶剂';
comment on column masterdata.recipe_material.dry_ratio is '干料配比 %：所有非溶剂物料的干料配比合计 100';
comment on column masterdata.recipe_material.solid_content is '物料自己的固含量 %（胶液、导电浆这类带溶剂的物料填，不填按 100）';

create table masterdata.recipe_mixing_step (
    id              bigint primary key default platform.next_id(),
    recipe_id       bigint        not null references masterdata.recipe (id),
    step_no         int           not null,
    action          varchar(16)   not null,
    material_id     bigint references masterdata.material (id),
    feed_percent    numeric(7, 3),
    feed_tolerance  numeric(7, 3),
    duration_min    numeric(10, 2),
    duration_tol    numeric(10, 2),
    revolution_rpm  numeric(10, 2),
    revolution_tol  numeric(10, 2),
    dispersion_rpm  numeric(10, 2),
    dispersion_tol  numeric(10, 2),
    temperature_c   numeric(8, 2),
    temperature_tol numeric(8, 2),
    vacuum_kpa      numeric(8, 2),
    vacuum_tol      numeric(8, 2),
    remark          varchar(500),
    constraint ck_recipe_mixing_action check (action in ('FEED', 'MIX', 'FEED_MIX', 'VACUUM', 'REST'))
);
create index ix_recipe_mixing_step on masterdata.recipe_mixing_step (recipe_id, step_no);
comment on table masterdata.recipe_mixing_step is '匀浆制胶配方的工步：投料、搅拌、投料并搅拌、抽真空、静置';
comment on column masterdata.recipe_mixing_step.feed_percent is '这一步投入该物料总量的百分之多少（同一物料各步合计 100）';
comment on column masterdata.recipe_mixing_step.feed_tolerance is '加料精度 ±%';

create table masterdata.recipe_formation_step (
    id                 bigint primary key default platform.next_id(),
    recipe_id          bigint        not null references masterdata.recipe (id),
    step_no            int           not null,
    step_type          varchar(16)   not null,
    current_a          numeric(12, 4),
    voltage_v          numeric(10, 4),
    duration_min       numeric(10, 2),
    cutoff_voltage_v   numeric(10, 4),
    cutoff_current_a   numeric(12, 4),
    cutoff_capacity_ah numeric(12, 4),
    temperature_c      numeric(8, 2),
    capacity_step      boolean       not null default false,
    remark             varchar(500),
    constraint ck_recipe_formation_type check (step_type in
        ('REST', 'CC_CHARGE', 'CV_CHARGE', 'CCCV_CHARGE', 'CC_DISCHARGE'))
);
create index ix_recipe_formation_step on masterdata.recipe_formation_step (recipe_id, step_no);
comment on table masterdata.recipe_formation_step is '化成分容配方的工步：静置、恒流充电、恒压充电、恒流恒压充电、恒流放电';
comment on column masterdata.recipe_formation_step.duration_min is '时间（分钟）：静置的时长；充放电工步的截止时间';
comment on column masterdata.recipe_formation_step.capacity_step is '分容取容量的工步（只能有一个，必须是恒流放电）';
