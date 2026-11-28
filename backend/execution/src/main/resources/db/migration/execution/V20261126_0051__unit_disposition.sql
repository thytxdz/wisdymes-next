-- 质量模块第 1 批（2026-11-26）：不良品处置会改在制品（返工、复测、让步放行、报废）。
-- execution 的表只由 execution 模块的代码写（第 5.2 节），处置由 mes-server 里的 execution 模块执行。
alter table execution.unit drop constraint ck_unit_state;
alter table execution.unit add constraint ck_unit_state
    check (state in ('WAITING', 'IN_PROCESS', 'HOLD_NG', 'DONE', 'SCRAPPED'));
alter table execution.unit add column next_step_id bigint;
comment on column execution.unit.state is 'WAITING 等下一道工序、IN_PROCESS 进站了还没出站、HOLD_NG 出站 NG 等处置、DONE 本工单的流程做完了、SCRAPPED 已报废';
comment on column execution.unit.next_step_id is '返工、复测时指定的下一步（工单流程快照的步骤）；为空时按流程走下一步。进站后清空';
