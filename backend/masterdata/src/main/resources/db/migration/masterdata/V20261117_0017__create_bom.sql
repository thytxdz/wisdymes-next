-- BOM（2026-11-21 决策，对齐 ISA-95 的 Bill of Material / Manufacturing Bill）。
--
-- 1. 多层：一张 BOM = 一个产品（成品或半成品）+ 用途 + 版本；子项可以是原材料，也可以是半成品。
--    半成品子项不复制它的下层，下计划时按它自己的最新 BOM 拆成独立的下层工单。
-- 2. 用途：STANDARD 标准生产；REWORK 返工（投入要返工的产品本身，所以返工 BOM 允许子项 = 父项）。
-- 3. 用量：每产出"基本数量"个父项（单位 base_unit），需要多少子项（理论用量）。
--    标准用量 = 理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)，按投入口径（材料利用率）；
--    固定损耗每张工单算一次，和产量无关（例如每次开机调机固定用掉 20 m 隔膜）。
--    生产损耗只算"物料单独损失、在制品没有报废"的部分（接带、调机、破坏性抽检），在制品整体报废归工序的标准合格率。
-- 4. BOM 行上直接选工序（取代之前设想的"物料-工序分配规则"），同一物料分到两道工序就写两行。
-- 5. 替代料：BOM 只维护"批准可以用哪些"，用哪个在下单 / 投料时按库存决定；有优先级，用量和损耗默认复制主料、可以改；
--    主料行上标"是否允许混用"。供应商不放 BOM 上，从物料主数据带出。
-- 6. 版本：同一产品 + 用途永远用最新的版本（已启用、生效日期不晚于今天里最新的）；工单下达时冻结快照。
--    启用后的版本也能直接改（ERP 同版本更新时直接覆盖，MES 也一样），改动都记在 bom_change_log。
create table masterdata.bom (
    id             bigint primary key default platform.next_id(),
    material_id    bigint         not null references masterdata.material (id),
    usage          varchar(16)    not null default 'STANDARD',
    revision       varchar(20)    not null,
    base_quantity  numeric(18, 6) not null default 1,
    base_unit      varchar(16),
    effective_date date,
    status         varchar(16)    not null default 'DRAFT',
    source         varchar(8)     not null default 'MES',
    remark         varchar(500),
    ext            jsonb          not null default '{}',
    version        int            not null default 0,
    deleted        boolean        not null default false,
    created_by     varchar(64)    not null,
    created_at     timestamptz    not null,
    updated_by     varchar(64)    not null,
    updated_at     timestamptz    not null,
    constraint ck_bom_usage check (usage in ('STANDARD', 'REWORK')),
    constraint ck_bom_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_bom_source check (source in ('MES', 'ERP')),
    constraint ck_bom_base check (base_quantity > 0),
    -- 启用前必填：基本单位、生效日期（行上的要求在程序里检查）
    constraint ck_bom_complete check (status = 'DRAFT' or (base_unit is not null and effective_date is not null))
);
create unique index uk_bom_revision on masterdata.bom (material_id, usage, revision) where not deleted;

comment on table masterdata.bom is 'BOM（产品 + 用途 + 版本）';
comment on column masterdata.bom.material_id is '父项：产品类物料（成品或半成品）';
comment on column masterdata.bom.usage is '用途：STANDARD 标准生产、REWORK 返工';
comment on column masterdata.bom.revision is '版本号，同一产品 + 用途里唯一；ERP 来的用 ERP 的版本号';
comment on column masterdata.bom.base_quantity is '基本数量：用量是"每产出这么多个父项"的量，默认 1';
comment on column masterdata.bom.base_unit is '基本数量的单位（计量单位编码），默认物料的 BOM 默认单位';
comment on column masterdata.bom.effective_date is '生效日期：不晚于今天的启用版本里最新的那个是"当前使用"的版本';
comment on column masterdata.bom.source is '来源：MES 页面维护，或 ERP 同步';

create table masterdata.bom_item (
    id               bigint primary key default platform.next_id(),
    bom_id           bigint         not null references masterdata.bom (id),
    line_no          int            not null,
    operation_id     bigint references masterdata.operation (id),
    material_id      bigint         not null references masterdata.material (id),
    quantity         numeric(18, 6),
    unit             varchar(16),
    process_loss     numeric(5, 2),
    operational_loss numeric(5, 2),
    fixed_loss       numeric(18, 6),
    allow_mix        boolean        not null default false,
    remark           varchar(500),
    constraint ck_bom_item_quantity check (quantity is null or quantity > 0),
    constraint ck_bom_item_loss check ((process_loss is null or (process_loss >= 0 and process_loss < 100))
        and (operational_loss is null or (operational_loss >= 0 and operational_loss < 100))
        and (fixed_loss is null or fixed_loss >= 0))
);
create index ix_bom_item_bom on masterdata.bom_item (bom_id);
create index ix_bom_item_material on masterdata.bom_item (material_id);

comment on table masterdata.bom_item is 'BOM 行（主料）';
comment on column masterdata.bom_item.operation_id is '在哪道工序投入；启用前必填';
comment on column masterdata.bom_item.quantity is '理论用量：按设计算出来、真正留在产品里的量（每基本数量个父项）';
comment on column masterdata.bom_item.process_loss is '工艺损耗率（%）：工艺方案决定的、不可避免的损耗，例如极耳模切废料、涂布留白';
comment on column masterdata.bom_item.operational_loss is '生产损耗率（%）：物料单独损失、在制品没有报废的部分，例如接带、调机、破坏性抽检';
comment on column masterdata.bom_item.fixed_loss is '固定损耗：每张工单一次，和产量无关；单位同 unit';
comment on column masterdata.bom_item.allow_mix is '替代料能不能和主料（或替代料之间）在同一批里混用';

create table masterdata.bom_alternate (
    id               bigint primary key default platform.next_id(),
    bom_id           bigint         not null references masterdata.bom (id),
    item_id          bigint         not null references masterdata.bom_item (id) on delete cascade,
    priority         int            not null,
    material_id      bigint         not null references masterdata.material (id),
    quantity         numeric(18, 6),
    unit             varchar(16),
    process_loss     numeric(5, 2),
    operational_loss numeric(5, 2),
    fixed_loss       numeric(18, 6),
    remark           varchar(500),
    constraint ck_bom_alternate_quantity check (quantity is null or quantity > 0),
    constraint ck_bom_alternate_loss check ((process_loss is null or (process_loss >= 0 and process_loss < 100))
        and (operational_loss is null or (operational_loss >= 0 and operational_loss < 100))
        and (fixed_loss is null or fixed_loss >= 0))
);
create index ix_bom_alternate_item on masterdata.bom_alternate (item_id);
create index ix_bom_alternate_material on masterdata.bom_alternate (material_id);

comment on table masterdata.bom_alternate is '替代料：批准可以代替某一行主料的物料；用哪个在下单 / 投料时按库存决定';
comment on column masterdata.bom_alternate.priority is '优先级，1 最先用';

create table masterdata.bom_change_log (
    id         bigint primary key default platform.next_id(),
    bom_id     bigint       not null references masterdata.bom (id),
    action     varchar(16)  not null,
    source     varchar(8)   not null,
    changes    jsonb        not null default '[]',
    changed_by varchar(64)  not null,
    changed_at timestamptz  not null default now()
);
create index ix_bom_change_log_bom on masterdata.bom_change_log (bom_id, changed_at);

comment on table masterdata.bom_change_log is 'BOM 变更记录：谁、什么时候、改了哪一行、改前改后、来源 MES 还是 ERP';
comment on column masterdata.bom_change_log.action is 'CREATE 新建、COPY 复制、UPDATE 修改、ACTIVATE 启用、DEACTIVATE 停用';
comment on column masterdata.bom_change_log.changes is '改了什么：[{"target":"表头 / 第几行","field":"字段","before":"","after":""}]';
