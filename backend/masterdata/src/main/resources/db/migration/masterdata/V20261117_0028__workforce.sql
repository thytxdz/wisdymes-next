-- 人员与班组（2026-11-22 用户定）。
--
-- 班次：全厂统一（例如白班 08:00–20:00、夜班 20:00–08:00），休息记具体时段；
--   生产日 = 班次开始那一天（夜班过了零点的部分也算前一天）。
-- 班组：工序组合 + 固定班次（例如"匀涂白班" = 匀浆、涂布 + 白班），可以再限定产线；
--   同一道工序、同一个班次（、同一条产线）只能属于一个班组，所以生产记录的当班班组由"工序 + 班次"直接算出来。
-- 人员：人员和登录账号是一套，账号可选（操作工可以只刷工牌）；上岗资质 = 工序 + 等级 + 有效期。
-- 轮班：班组不动，人在班组之间轮换。只存轮换规则和手工调整，某人某天在哪个班组现算：
--   手工调整 > 轮换组的规则 > 人员上的固定班组。不存每天的明细（产量、追溯以生产记录为准）。

create table masterdata.work_shift (
    id         bigint primary key default platform.next_id(),
    code       varchar(32)  not null,
    name       varchar(100) not null,
    start_time time         not null,
    end_time   time         not null,
    color      varchar(16),
    sort_order int          not null default 0,
    enabled    boolean      not null default true,
    remark     varchar(500),
    version    int          not null default 0,
    deleted    boolean      not null default false,
    created_by varchar(64)  not null,
    created_at timestamptz  not null,
    updated_by varchar(64)  not null,
    updated_at timestamptz  not null,
    constraint ck_work_shift_time check (start_time <> end_time)
);
create unique index uk_work_shift_code on masterdata.work_shift (code) where not deleted;
comment on table masterdata.work_shift is '班次（全厂统一）。结束时间早于开始时间表示跨零点；生产日 = 班次开始那一天';
comment on column masterdata.work_shift.color is '排班表里的颜色，例如 #4C7CF3';
comment on column masterdata.work_shift.enabled is '停用的班次不能再被新班组选用';

create table masterdata.work_shift_break (
    shift_id   bigint not null references masterdata.work_shift (id),
    start_time time   not null,
    end_time   time   not null,
    sort_order int    not null default 0,
    constraint ck_work_shift_break_time check (start_time <> end_time)
);
create index ix_work_shift_break on masterdata.work_shift_break (shift_id);
comment on table masterdata.work_shift_break is '班次里的休息时段（以后算 OEE 计划停机用），要在班次时间范围内';

create table masterdata.team (
    id         bigint primary key default platform.next_id(),
    code       varchar(32)  not null,
    name       varchar(100),
    shift_id   bigint references masterdata.work_shift (id),
    leader_id  bigint,
    status     varchar(16)  not null default 'DRAFT',
    remark     varchar(500),
    ext        jsonb        not null default '{}',
    version    int          not null default 0,
    deleted    boolean      not null default false,
    created_by varchar(64)  not null,
    created_at timestamptz  not null,
    updated_by varchar(64)  not null,
    updated_at timestamptz  not null,
    constraint ck_team_status check (status in ('DRAFT', 'ACTIVE', 'INACTIVE')),
    constraint ck_team_complete check (status = 'DRAFT' or (name is not null and shift_id is not null))
);
create unique index uk_team_code on masterdata.team (code) where not deleted;
comment on table masterdata.team is '班组 = 工序组合 + 固定班次（例如匀涂白班）；同一工序 + 班次（+ 产线）只能属于一个班组';
comment on column masterdata.team.leader_id is '班组长（人员）';

create table masterdata.team_operation (
    team_id      bigint not null references masterdata.team (id),
    operation_id bigint not null references masterdata.operation (id),
    sort_order   int    not null default 0,
    primary key (team_id, operation_id)
);
create index ix_team_operation_op on masterdata.team_operation (operation_id);
comment on table masterdata.team_operation is '班组负责的工序（启用前至少一道）';

create table masterdata.team_line (
    team_id bigint not null references masterdata.team (id),
    line_id bigint not null references masterdata.plant_unit (id),
    primary key (team_id, line_id)
);
create index ix_team_line_line on masterdata.team_line (line_id);
comment on table masterdata.team_line is '班组限定的产线；没有记录 = 所有产线';

create table masterdata.employee (
    id            bigint primary key default platform.next_id(),
    employee_no   varchar(32)  not null,
    name          varchar(100) not null,
    badge_no      varchar(64),
    department_id bigint references platform.org_unit (id),
    job_title     varchar(64),
    phone         varchar(32),
    hire_date     date,
    status        varchar(16)  not null default 'ACTIVE',
    team_id       bigint references masterdata.team (id),
    user_id       bigint references platform.user_account (id),
    remark        varchar(500),
    ext           jsonb        not null default '{}',
    version       int          not null default 0,
    deleted       boolean      not null default false,
    created_by    varchar(64)  not null,
    created_at    timestamptz  not null,
    updated_by    varchar(64)  not null,
    updated_at    timestamptz  not null,
    constraint ck_employee_status check (status in ('ACTIVE', 'LEFT'))
);
create unique index uk_employee_no on masterdata.employee (employee_no) where not deleted;
create unique index uk_employee_badge on masterdata.employee (badge_no) where not deleted and badge_no is not null;
create unique index uk_employee_user on masterdata.employee (user_id) where not deleted and user_id is not null;
create index ix_employee_team on masterdata.employee (team_id);
comment on table masterdata.employee is '人员。和登录账号是一套：要登录系统的人关联一个账号，操作工可以只刷工牌';
comment on column masterdata.employee.badge_no is '工牌卡号（刷卡登录工位用）';
comment on column masterdata.employee.job_title is '岗位（字典 masterdata.jobTitle）';
comment on column masterdata.employee.status is 'ACTIVE 在职、LEFT 离职';
comment on column masterdata.employee.team_id is '固定班组：不轮班的人每天都在这个班组（轮换组、手工调整优先）';
comment on column masterdata.employee.user_id is '登录账号，可以为空；一个账号只对应一个人员';

alter table masterdata.team
    add constraint fk_team_leader foreign key (leader_id) references masterdata.employee (id);

create table masterdata.employee_skill (
    employee_id    bigint not null references masterdata.employee (id),
    operation_id   bigint not null references masterdata.operation (id),
    level          int    not null default 2,
    valid_from     date,
    valid_to       date,
    certificate_no varchar(64),
    remark         varchar(500),
    primary key (employee_id, operation_id),
    constraint ck_employee_skill_level check (level between 1 and 4),
    constraint ck_employee_skill_valid check (valid_from is null or valid_to is null or valid_from <= valid_to)
);
create index ix_employee_skill_op on masterdata.employee_skill (operation_id);
comment on table masterdata.employee_skill is '上岗资质：工序 + 等级 + 有效期';
comment on column masterdata.employee_skill.level is '等级：1 学员（要有人带）、2 合格、3 熟练、4 可带教';
comment on column masterdata.employee_skill.valid_to is '有效期到哪天（含），为空 = 长期有效';

create table masterdata.operation_skill_rule (
    operation_id bigint primary key references masterdata.operation (id),
    min_level    int not null default 2,
    remind_days  int not null default 30,
    constraint ck_operation_skill_rule_level check (min_level between 1 and 4),
    constraint ck_operation_skill_rule_remind check (remind_days between 0 and 365)
);
comment on table masterdata.operation_skill_rule is '工序的上岗资质要求：有记录的工序，没有有效资质（等级够、在有效期内）的人不能在这道工序的工位登录、开工';
comment on column masterdata.operation_skill_rule.remind_days is '资质到期前多少天提醒';

create table masterdata.rotation_group (
    id         bigint primary key default platform.next_id(),
    code       varchar(32)  not null,
    name       varchar(100) not null,
    cycle_unit varchar(8)   not null default 'WEEK',
    start_date date         not null,
    remark     varchar(500),
    version    int          not null default 0,
    deleted    boolean      not null default false,
    created_by varchar(64)  not null,
    created_at timestamptz  not null,
    updated_by varchar(64)  not null,
    updated_at timestamptz  not null,
    constraint ck_rotation_group_unit check (cycle_unit in ('DAY', 'WEEK'))
);
create unique index uk_rotation_group_code on masterdata.rotation_group (code) where not deleted;
comment on table masterdata.rotation_group is '轮换组：一批人按同一个循环在班组之间轮换，例如"第 1 周匀涂白班、第 2 周匀涂夜班"';
comment on column masterdata.rotation_group.cycle_unit is '循环的每一步是一天（DAY）还是一周（WEEK）';
comment on column masterdata.rotation_group.start_date is '循环第 1 步从哪天开始；这天以前不按这个规则排';

create table masterdata.rotation_step (
    group_id bigint not null references masterdata.rotation_group (id),
    seq      int    not null,
    team_id  bigint references masterdata.team (id),
    primary key (group_id, seq)
);
comment on table masterdata.rotation_step is '轮换循环的每一步：在哪个班组；team_id 为空 = 休息';

create table masterdata.rotation_member (
    group_id    bigint not null references masterdata.rotation_group (id),
    employee_id bigint not null references masterdata.employee (id),
    primary key (group_id, employee_id)
);
create unique index uk_rotation_member_employee on masterdata.rotation_member (employee_id);
comment on table masterdata.rotation_member is '轮换组的成员；一个人只能在一个轮换组里';

create table masterdata.roster_adjust (
    employee_id bigint      not null references masterdata.employee (id),
    work_date   date        not null,
    team_id     bigint references masterdata.team (id),
    remark      varchar(200),
    updated_by  varchar(64) not null,
    updated_at  timestamptz not null,
    primary key (employee_id, work_date)
);
create index ix_roster_adjust_date on masterdata.roster_adjust (work_date);
comment on table masterdata.roster_adjust is '排班的手工调整（单人单天，或从 Excel 导入），优先于轮换规则；team_id 为空 = 休息';
