-- 工艺流程改为"分段正向搭建"（2026-11-20 决策，用户试用后调整）。
--
-- 原来是"1 条主线 + 汇入主线某一步的支线"，只能先建主线再挂支线，和用户的思路相反；
-- 而且一条线只能选一组产线，主线跨装配线、化成线时每道工序都会被标成"无工位"。
-- 现在流程由几"段"组成：段 = 在同一组产线上连续做完的几道工序，段做完流向"下一段"的第一步。
--   接续：装配段 → 化成段（换产线）
--   合并：正极段 + 负极段 → 装配段（第一步卷绕 / 叠片），流向同一段的几段在这里合并
--   没有下一段的那段是最后一段，产出流程所属的产品；启用前所有段要汇到同一个最后一段
-- 要从中间某一步汇入时，把那一段拆成两段（产线相同）。NG 分支不变。
-- 极性不再单独设置：一段里不能同时有正极和负极的工序。
alter table masterdata.route_branch
    drop constraint ck_route_branch_kind,
    drop constraint ck_route_branch_main,
    drop constraint ck_route_branch_feed,
    drop constraint ck_route_branch_ng,
    drop constraint ck_route_branch_polarity,
    add column next_branch_id bigint references masterdata.route_branch (id) on delete set null;

-- 已有的草稿：主线、支线都变成段，支线流向汇入点所在的段
update masterdata.route_branch b
set next_branch_id = (select s.branch_id from masterdata.route_step s
                      where s.route_id = b.route_id and s.operation_id = b.target_operation_id),
    target_operation_id = null
where kind = 'FEED';
update masterdata.route_branch set kind = 'SEGMENT' where kind in ('MAIN', 'FEED');

alter table masterdata.route_branch
    drop column polarity,
    add constraint ck_route_branch_kind check (kind in ('SEGMENT', 'NG')),
    -- 段没有 NG 分支的字段；NG 分支没有产出物料和下一段
    add constraint ck_route_branch_segment check (kind <> 'SEGMENT' or (target_operation_id is null
        and end_type is null and return_operation_id is null and max_loops is null)),
    add constraint ck_route_branch_ng check (kind <> 'NG' or (output_material_id is null and next_branch_id is null
        and end_type is not null and target_operation_id is not null)),
    add constraint ck_route_branch_next check (next_branch_id is distinct from id);

comment on table masterdata.route_branch is '工艺流程里的一段（SEGMENT）或 NG 分支';
comment on column masterdata.route_branch.next_branch_id is '段做完流向哪一段（流向那一段的第一步）；空 = 最后一段，产出产品';
comment on column masterdata.route_branch.output_material_id is '段的产出物料（例如正极卷），和别的段合并时启用前必填';
comment on column masterdata.route_branch.target_operation_id is 'NG 分支从哪一步的 NG 出来（这一步的工序要有判定参数）';
comment on column masterdata.route_branch.return_operation_id is 'NG 分支回到哪一步（和来源步骤在同一段，不能在来源步骤之后）';
comment on table masterdata.route_line is '适用产线：每段分别选（NG 分支跟着来源那段）。多选 = 任意一条都能生产';
