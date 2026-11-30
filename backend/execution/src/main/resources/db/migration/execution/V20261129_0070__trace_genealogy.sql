-- 追溯：谱系边、缺陷标记、产出数量（2026-11-29，追溯与报工报料专题讨论，先做验证版）。
-- 两条线索：身份线索 = 本文件的谱系边（条码变化时才记）；时间线索 = 生产管理的上料记录 production.material_load
-- （原材料等连续消耗的投入，查询时按"设备 + 出站时间落在上料时间窗内"关联，不逐颗写投料记录）。

-- ---------- 产出数量和单位：极卷按米、浆料按公斤、模切卷按 EA（段）、电芯按 EA ----------
alter table execution.unit add column qty numeric(18, 6);
alter table execution.unit add column uom varchar(16);
comment on column execution.unit.qty is '当前数量（物料基本单位）：极卷米数、浆料公斤数、模切卷段数；单颗（电芯）为空或 1';
comment on column execution.unit.uom is '数量单位（物料基本单位的编码）';

alter table execution.pass_record add column out_qty numeric(18, 6);
alter table execution.pass_record add column uom varchar(16);
comment on column execution.pass_record.out_qty is '这次过站的产出数量（物料基本单位），报工按它汇总；单颗为 1';
comment on column execution.pass_record.uom is '产出数量的单位';

-- ---------- 谱系边：谁变成了谁（只在身份变化时记：分切 1→N、接带 N→1、配对 2→1、换码、在制品投入下一段） ----------
create table execution.genealogy_edge (
    id             bigint primary key default platform.next_id(),
    parent_unit_id bigint         not null,
    parent_code    varchar(128)   not null,
    child_unit_id  bigint         not null,
    child_code     varchar(128)   not null,
    relation       varchar(16)    not null,
    certainty      varchar(16)    not null default 'CONFIRMED',
    operation_id   bigint         not null,
    equipment_id   bigint,
    qty            numeric(18, 6),
    uom            varchar(16),
    from_pos       numeric(18, 3),
    to_pos         numeric(18, 3),
    occurred_at    timestamptz    not null,
    created_event  uuid           not null,
    constraint ck_genealogy_relation check (relation in ('CONSUME', 'SPLIT', 'MERGE', 'RENAME')),
    constraint ck_genealogy_certainty check (certainty in ('CONFIRMED', 'POSSIBLE', 'TRANSITION')),
    constraint ck_genealogy_self check (parent_unit_id <> child_unit_id)
);
create index ix_genealogy_child on execution.genealogy_edge (child_unit_id);
create index ix_genealogy_parent on execution.genealogy_edge (parent_unit_id);
comment on table execution.genealogy_edge is '谱系边：父在制品（投入）→ 子在制品（产出）。设备在出站事件里报"用了哪些码 → 产出哪些码"，任意 N:M';
comment on column execution.genealogy_edge.relation is 'CONSUME 在制品作为投入被消耗（浆料→涂布卷、极卷→卷芯）、SPLIT 分切 1→N、MERGE 合并（配对 A+B→A、接带）、RENAME 换码（卷芯码→电芯码）';
comment on column execution.genealogy_edge.certainty is 'CONFIRMED 设备报的或时间窗里只有一个；POSSIBLE 换卷边界、设备没报卷号，两卷都算；TRANSITION 浆料换批的过渡窗口（罐底和管道残料）';
comment on column execution.genealogy_edge.qty is '投入数量（父的单位），不知道时为空';
comment on column execution.genealogy_edge.from_pos is '父上的起始位置（米），追溯级别 L2（米段级）才填；默认 L1 整卷级为空';
comment on column execution.genealogy_edge.to_pos is '父上的结束位置（米），同上';

-- ---------- 缺陷标记：上游贴标只记缺陷（质量数据），在哪道工序被物理剔除再补上剔除信息 ----------
create table execution.defect_mark (
    id                   bigint primary key default platform.next_id(),
    unit_id              bigint        not null,
    unit_code            varchar(128)  not null,
    operation_id         bigint        not null,
    equipment_id         bigint,
    defect_code          varchar(64)   not null,
    position_m           numeric(18, 3),
    length_mm            numeric(18, 3),
    marked_at            timestamptz   not null,
    removed_at           timestamptz,
    removed_operation_id bigint,
    removed_equipment_id bigint,
    removed_unit_code    varchar(128),
    waste_qty            numeric(18, 6),
    waste_uom            varchar(16),
    created_event        uuid          not null
);
create index ix_defect_mark_unit on execution.defect_mark (unit_id);
comment on table execution.defect_mark is '缺陷标记（贴标）：涂布、辊压发现缺陷不裁切，贴标往下流；卷绕等工序识别到标记时切断剔除，补上剔除信息';
comment on column execution.defect_mark.position_m is '缺陷在这一卷上的位置（米）';
comment on column execution.defect_mark.length_mm is '缺陷本身的长度（毫米），通常只有几厘米';
comment on column execution.defect_mark.removed_unit_code is '剔除时所在的下游在制品（如模切卷）';
comment on column execution.defect_mark.waste_qty is '剔除造成的浪费（剔除工序的单位，如 1 EA），按责任工序分摊用';
