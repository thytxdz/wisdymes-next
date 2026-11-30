-- 过站时自动记下工单工艺快照的版本号（2026-11-29）：快照升版后，追溯以前做的产品仍能看到当时的工艺。
-- 用户看不到、也不用操作；为空表示过站时工单还没有快照版本（2026-11-29 以前的过站）。
alter table execution.pass_record add column spec_revision int;
comment on column execution.pass_record.spec_revision is '进站时工单工艺快照的版本号（planning.work_order_spec_revision.revision）';
