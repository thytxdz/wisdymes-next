-- 上料点（2026-11-22 用户定）。
--
-- 上料点 = 设备上放物料的位置（放卷轴、浆料罐、电解液罐……），生产上料时扫上料点和物料批次，用来防错和追溯。
-- ① 在设备型号上定"上料点模板"（例如涂布机：放卷A、放卷B、浆料罐），这个型号的每台设备自动带出上料点，
--    编码 = 设备编码 + "-" + 模板编码；设备换型号、模板删掉后，原来的上料点停用（保留历史）。
-- ② 公共上料点单独建：几台设备共用一个上料点（例如集中供料罐），关联的设备要做同一道工序（限定了产线时还要在这条产线上）。
-- ③ 允许的物料：可以选具体物料，也可以选物料组；生产上料时还要求物料在工单 BOM 的这道工序里。
--    同一台设备的同一个物料可以配在多个上料点（例如 A/B 两个放卷轴接带）。

create table masterdata.equipment_model_feeding_point (
    id           bigint primary key default platform.next_id(),
    model_id     bigint       not null references masterdata.equipment_model (id),
    code         varchar(32)  not null,
    name         varchar(100) not null,
    operation_id bigint references masterdata.operation (id),
    sort_order   int          not null default 0
);
create unique index uk_model_feeding_point on masterdata.equipment_model_feeding_point (model_id, code);
comment on table masterdata.equipment_model_feeding_point is '设备型号上的上料点模板：这个型号的每台设备自动带出';
comment on column masterdata.equipment_model_feeding_point.code is '模板编码（后缀），设备上料点编码 = 设备编码-模板编码';
comment on column masterdata.equipment_model_feeding_point.operation_id is '这个上料点给哪道工序上料（型号能做的工序之一；型号只做一道工序时可以不填）';

create table masterdata.feeding_point (
    id           bigint primary key default platform.next_id(),
    code         varchar(100) not null,
    name         varchar(200) not null,
    kind         varchar(16)  not null,
    equipment_id bigint references masterdata.equipment (id),
    template_id  bigint references masterdata.equipment_model_feeding_point (id) on delete set null,
    operation_id bigint references masterdata.operation (id),
    line_id      bigint references masterdata.plant_unit (id),
    status       varchar(16)  not null default 'ACTIVE',
    remark       varchar(500),
    version      int          not null default 0,
    deleted      boolean      not null default false,
    created_by   varchar(64)  not null,
    created_at   timestamptz  not null,
    updated_by   varchar(64)  not null,
    updated_at   timestamptz  not null,
    constraint ck_feeding_point_kind check (kind in ('EQUIPMENT', 'PUBLIC')),
    constraint ck_feeding_point_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_feeding_point_equipment check (kind <> 'EQUIPMENT' or (equipment_id is not null and line_id is null)),
    constraint ck_feeding_point_public check (kind <> 'PUBLIC' or (equipment_id is null and template_id is null))
);
create unique index uk_feeding_point_code on masterdata.feeding_point (code) where not deleted;
create unique index uk_feeding_point_template on masterdata.feeding_point (equipment_id, template_id)
    where not deleted and template_id is not null;
comment on table masterdata.feeding_point is '上料点：EQUIPMENT 由设备型号的模板自动带出（不手工改），PUBLIC 公共上料点（几台设备共用，手工维护）';
comment on column masterdata.feeding_point.line_id is '公共上料点限定的产线（可以不填）';

create table masterdata.feeding_point_equipment (
    point_id     bigint not null references masterdata.feeding_point (id),
    equipment_id bigint not null references masterdata.equipment (id),
    primary key (point_id, equipment_id)
);
create index ix_feeding_point_equipment on masterdata.feeding_point_equipment (equipment_id);
comment on table masterdata.feeding_point_equipment is '公共上料点关联的设备';

create table masterdata.feeding_point_material (
    template_id       bigint references masterdata.equipment_model_feeding_point (id),
    point_id          bigint references masterdata.feeding_point (id),
    material_id       bigint references masterdata.material (id),
    material_group_id bigint references masterdata.material_group (id),
    sort_order        int not null default 0,
    constraint ck_feeding_point_material_owner check ((template_id is null) <> (point_id is null)),
    constraint ck_feeding_point_material_target check ((material_id is null) <> (material_group_id is null))
);
create index ix_feeding_point_material_template on masterdata.feeding_point_material (template_id);
create index ix_feeding_point_material_point on masterdata.feeding_point_material (point_id);
comment on table masterdata.feeding_point_material is '上料点允许的物料或物料组：设备上料点用模板上的（template_id），公共上料点用自己的（point_id）';
