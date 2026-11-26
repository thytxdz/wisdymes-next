-- 生产日历（2026-11-24 决策）：全厂周模板 + 全厂日期例外 + 产线例外 + 停线时段，按规则实时计算，不预先生成每天一行。
-- 粒度是"天 × 班次"（生产日 = 班次开始那一天）；停线时段精确到分钟，只用来归类（计划停机），不拦截生产。

-- 周模板只记"不生产"的格子：没记的都是生产。这样新加的班次默认每天都开，不会出现旧系统"忘了初始化日历，全是非生产日"
create table masterdata.calendar_week_off (
    weekday  smallint not null,
    shift_id bigint   not null references masterdata.work_shift (id),
    primary key (weekday, shift_id),
    constraint ck_calendar_week_off_day check (weekday between 1 and 7)
);
comment on table masterdata.calendar_week_off is '生产日历周模板里不生产的格子（周几 × 班次）；没有记录的格子都生产';
comment on column masterdata.calendar_week_off.weekday is '1 = 周一 … 7 = 周日';

-- 日期例外：某天某个班次开或不开。line_id 为空是全厂例外，不为空是这条产线的例外（优先级：产线 > 全厂 > 周模板）
create table masterdata.calendar_exception (
    id         bigint primary key default platform.next_id(),
    line_id    bigint references masterdata.plant_unit (id),
    work_date  date        not null,
    shift_id   bigint      not null references masterdata.work_shift (id),
    working    boolean     not null,
    remark     varchar(200),
    updated_by varchar(64) not null,
    updated_at timestamptz not null
);
create unique index uk_calendar_exception_site on masterdata.calendar_exception (work_date, shift_id) where line_id is null;
create unique index uk_calendar_exception_line on masterdata.calendar_exception (line_id, work_date, shift_id)
    where line_id is not null;
create index ix_calendar_exception_date on masterdata.calendar_exception (work_date);
comment on table masterdata.calendar_exception is '生产日历的日期例外：某天某个班次开或不开（节假日、调休、只开白班、产线停线或加班）';
comment on column masterdata.calendar_exception.line_id is '为空 = 全厂；不为空 = 只对这条产线';
comment on column masterdata.calendar_exception.working is 'true = 这个班次生产，false = 不生产';

-- 停线时段：例如某天 8:00～12:00 全厂停线做设备保养或盘点。只归类为计划停机，不拦截进站
create table masterdata.calendar_downtime (
    id         bigint primary key default platform.next_id(),
    start_at   timestamptz  not null,
    end_at     timestamptz  not null,
    all_lines  boolean      not null default true,
    reason     varchar(32)  not null,
    remark     varchar(500),
    version    int          not null default 0,
    deleted    boolean      not null default false,
    created_by varchar(64)  not null,
    created_at timestamptz  not null,
    updated_by varchar(64)  not null,
    updated_at timestamptz  not null,
    constraint ck_calendar_downtime_time check (end_at > start_at)
);
create index ix_calendar_downtime_time on masterdata.calendar_downtime (start_at, end_at) where not deleted;
comment on table masterdata.calendar_downtime is '计划停线时段（设备保养、库存盘点、培训、停电……），计划生产时间 = 班次 − 休息 − 停线时段';
comment on column masterdata.calendar_downtime.all_lines is 'true = 全厂停线；false = 只停 calendar_downtime_line 里的产线';
comment on column masterdata.calendar_downtime.reason is '停线原因（业务字典 masterdata.downtimeReason）';

create table masterdata.calendar_downtime_line (
    downtime_id bigint not null references masterdata.calendar_downtime (id),
    line_id     bigint not null references masterdata.plant_unit (id),
    primary key (downtime_id, line_id)
);
create index ix_calendar_downtime_line_line on masterdata.calendar_downtime_line (line_id);
comment on table masterdata.calendar_downtime_line is '只停部分产线时，停哪些产线';
