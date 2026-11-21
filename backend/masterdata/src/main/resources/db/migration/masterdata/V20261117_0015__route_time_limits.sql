-- 工艺流程：去掉"可选步骤"，增加"跨工序时间限制"（2026-11-20 用户试用后调整）。
--
-- 1. 可选步骤（工单下达时可以去掉这一步）不要了：步骤都是必走的。
-- 2. 步骤上的最短/最长等待只管"前一步完成 → 这一步进站"。有的工厂还要管隔了好几步的时间，
--    例如"化成完成后，最长 15 天内必须进分选"。这类要求记在流程上：起始工序完成 → 结束工序进站，
--    最短、最长至少填一个。结束工序要在起始工序后面（同一段的后面几步，或顺着"下一段"走得到的段）；
--    相邻的两步直接用步骤上的等待时间，不在这里重复。NG 分支里的步骤不能用。
alter table masterdata.route_step drop column optional;

create table masterdata.route_time_limit (
    id                bigint primary key default platform.next_id(),
    route_id          bigint       not null references masterdata.route (id),
    sort_order        int          not null default 0,
    from_operation_id bigint       not null references masterdata.operation (id),
    to_operation_id   bigint       not null references masterdata.operation (id),
    min_minutes       int,
    max_minutes       int,
    remark            varchar(500),
    constraint ck_route_time_limit_ops check (from_operation_id <> to_operation_id),
    constraint ck_route_time_limit_value check (min_minutes is not null or max_minutes is not null),
    constraint ck_route_time_limit_range check (min_minutes is null or max_minutes is null
        or min_minutes <= max_minutes)
);
create unique index uk_route_time_limit on masterdata.route_time_limit (route_id, from_operation_id, to_operation_id);

comment on table masterdata.route_time_limit is '跨工序时间限制：起始工序完成 → 结束工序进站，最短/最长多久';
comment on column masterdata.route_time_limit.from_operation_id is '起始工序：从它完成（出站）开始计时';
comment on column masterdata.route_time_limit.to_operation_id is '结束工序：到它进站为止；必须在起始工序后面，且不相邻';
comment on column masterdata.route_time_limit.min_minutes is '最短（分钟）：不到这个时间不能进站，例如静置';
comment on column masterdata.route_time_limit.max_minutes is '最长（分钟）：超过这个时间拒绝进站';
