-- 工艺流程步骤的字段调整（2026-11-20 用户试用后调整，参考旧系统"在制品"的字段）。
--
-- 1. 最短/最长等待（相对前一步）去掉，改成一个"安全流转时间"，口径和旧系统一样：
--    这一步产出完成（出站）以后，最长多久内必须投入下一道工序，超时不能投料。
--    "至少搁置多久"这类最短时间，用流程上的跨工序时间限制（相邻两步也可以只填最短）。
-- 2. 新增：最短/最长加工时长（进站 → 出站）、在制品主单位、半成品单位和折算系数、成品单位和折算系数、
--    标准合格率、工序复投次数。
--    半成品折算系数 = 1 个在制品主单位折合多少个本工艺段的半成品单位（例如 1 kg 浆料 = 多少 m 分切极卷）；
--    成品折算系数 = 1 个在制品主单位折合多少个最终成品（例如 1 m 涂布极卷 = 多少个电芯）。
--    以后结合半成品折算系数和标准合格率，倒推每道工序要产出多少；合格率也用来监控报警。
-- 3. 复投 = NG 以后返工再投。NG 分支回到某一步时，次数由那一步的"工序复投次数"限制，
--    NG 分支上的"最多走几次"去掉。
alter table masterdata.route_step
    drop column min_wait_minutes,
    drop column max_wait_minutes,
    add column safe_transfer_minutes int,
    add column min_process_seconds int,
    add column max_process_seconds int,
    add column wip_unit varchar(16),
    add column semi_unit varchar(16),
    add column semi_factor numeric(18, 6),
    add column finished_unit varchar(16),
    add column finished_factor numeric(18, 6),
    add column yield_percent numeric(5, 2),
    add column max_refeeds int,
    add constraint ck_route_step_process check (min_process_seconds is null or max_process_seconds is null
        or min_process_seconds <= max_process_seconds),
    add constraint ck_route_step_semi check ((semi_unit is null) = (semi_factor is null)),
    add constraint ck_route_step_finished check ((finished_unit is null) = (finished_factor is null)),
    add constraint ck_route_step_factor check ((semi_factor is null or semi_factor > 0)
        and (finished_factor is null or finished_factor > 0)),
    add constraint ck_route_step_yield check (yield_percent is null or yield_percent between 0 and 100),
    add constraint ck_route_step_refeeds check (max_refeeds is null or max_refeeds >= 0);

comment on column masterdata.route_step.safe_transfer_minutes is '安全流转时间（分钟）：这一步出站后，最长多久内必须投入下一道工序';
comment on column masterdata.route_step.min_process_seconds is '最短加工时长（秒）：进站到出站';
comment on column masterdata.route_step.max_process_seconds is '最长加工时长（秒）：进站到出站';
comment on column masterdata.route_step.wip_unit is '在制品主单位（计量单位编码）';
comment on column masterdata.route_step.semi_unit is '半成品单位（计量单位编码）';
comment on column masterdata.route_step.semi_factor is '半成品折算系数：1 个在制品主单位 = 多少个半成品单位';
comment on column masterdata.route_step.finished_unit is '成品单位（计量单位编码）';
comment on column masterdata.route_step.finished_factor is '成品折算系数：1 个在制品主单位 = 多少个成品单位';
comment on column masterdata.route_step.yield_percent is '标准合格率（%）';
comment on column masterdata.route_step.max_refeeds is '工序复投次数：同一个在制品在这一步最多可以重新投料几次';

alter table masterdata.route_branch
    drop constraint ck_route_branch_loops,
    drop constraint ck_route_branch_segment,
    drop constraint ck_route_branch_return,
    drop constraint ck_route_branch_hold,
    drop column max_loops,
    add constraint ck_route_branch_segment check (kind <> 'SEGMENT' or (target_operation_id is null
        and end_type is null and return_operation_id is null)),
    add constraint ck_route_branch_return check (end_type is distinct from 'RETURN' or return_operation_id is not null),
    add constraint ck_route_branch_hold check (end_type is distinct from 'HOLD' or return_operation_id is null);
