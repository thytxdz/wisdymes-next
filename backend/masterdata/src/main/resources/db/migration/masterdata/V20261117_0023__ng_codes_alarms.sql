-- NG 代码和设备告警（2026-11-21 决策）。
--   NG 代码：描述"产品出了什么问题"，挂在工序下，一道工序一套标准代码，各设备型号共用（质量统计按这套代码汇总）；
--            设备只能报自己的代码时，以后在设备型号上做"厂家代码 → 标准代码"对照。
--            不良品怎么处理（评审、Marking、拦截、单独打包、限制入库）等做质量模块时再定。
--   设备告警：描述"设备出了什么问题"，告警号是设备厂家定的，挂在设备型号下。
create table masterdata.operation_ng (
    id             bigint primary key default platform.next_id(),
    operation_id   bigint       not null references masterdata.operation (id),
    code           varchar(64)  not null,
    names          jsonb        not null default '{}',
    definition     varchar(500),
    handling       varchar(500),
    guide_document varchar(200),
    sort_order     int          not null default 0,
    remark         varchar(500)
);
create unique index uk_operation_ng on masterdata.operation_ng (operation_id, code);
comment on table masterdata.operation_ng is '工序的 NG 代码（标准不良代码），随工序一起保存';
comment on column masterdata.operation_ng.definition is '不良定义：什么样算这个不良';
comment on column masterdata.operation_ng.handling is '处理措施';
comment on column masterdata.operation_ng.guide_document is '指导文件：文件编号或链接（以后做文件模块时改成上传附件）';

create table masterdata.equipment_model_alarm (
    id         bigint primary key default platform.next_id(),
    model_id   bigint       not null references masterdata.equipment_model (id),
    code       varchar(64)  not null,
    names      jsonb        not null default '{}',
    level      varchar(16)  not null default 'WARNING',
    handling   varchar(500),
    sort_order int          not null default 0,
    constraint ck_equipment_model_alarm_level check (level in ('INFO', 'WARNING', 'FAULT'))
);
create unique index uk_equipment_model_alarm on masterdata.equipment_model_alarm (model_id, code);
comment on table masterdata.equipment_model_alarm is '设备型号的告警代码：设备上报告警号，按型号查出告警内容';
comment on column masterdata.equipment_model_alarm.level is '级别：INFO 提示、WARNING 告警（不停机）、FAULT 故障停机（以后算 OEE、统计停机原因用）';
comment on column masterdata.equipment_model_alarm.handling is '处理建议';
