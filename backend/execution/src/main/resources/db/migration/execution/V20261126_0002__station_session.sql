-- 工位终端（2026-11-25）：工位登录记录；过站记录带操作人和当班班组（待更新 U-038）。

-- ---------- 工位登录：一个工位同一时间只有一个人登录；只在登录时的班次内有效（换班自动失效） ----------
create table execution.station_session (
    id             bigint primary key default platform.next_id(),
    station_id     bigint       not null,
    employee_id    bigint       not null,
    team_id        bigint,
    shift_id       bigint,
    production_day date         not null,
    signed_on_at   timestamptz  not null,
    signed_on_by   varchar(64)  not null,
    signed_off_at  timestamptz,
    signed_off_by  varchar(64),
    end_reason     varchar(16),
    constraint ck_station_session_end check ((signed_off_at is null) = (end_reason is null)),
    constraint ck_station_session_reason check (end_reason is null or end_reason in ('SIGN_OFF', 'REPLACED'))
);
-- 一个工位只有一条没结束的登录（班次过了的登录不会自动关掉，读的时候按班次和生产日判断是否还有效）
create unique index uk_station_session_open on execution.station_session (station_id) where signed_off_at is null;
create index ix_station_session_employee on execution.station_session (employee_id, signed_on_at);
comment on table execution.station_session is '工位登录（人员刷工牌或输入工号）：只在登录时的班次和生产日内有效，换班后要重新登录';
comment on column execution.station_session.team_id is '当班班组：负责这道工序、这个班次、这条产线的班组（按班组配置算出，可能为空）';
comment on column execution.station_session.signed_on_by is '登录工位终端的系统账号（通常是工位共用账号）';
comment on column execution.station_session.end_reason is 'SIGN_OFF 人员退出、REPLACED 被下一个登录的人顶替';

-- ---------- 过站记录带操作人和当班班组：按进站时工位上登录的人；没人登录时为空 ----------
alter table execution.pass_record add column operator_id bigint;
alter table execution.pass_record add column team_id bigint;
comment on column execution.pass_record.operator_id is '操作人（人员 ID）：进站时工位上登录的人；出站时进站没人而出站有人，补成出站时的人';
comment on column execution.pass_record.team_id is '当班班组（人员登录时算出的）';

-- 工位终端按工位查最近的过站记录、本班计数
create index ix_pass_station on execution.pass_record (station_id, in_time);
