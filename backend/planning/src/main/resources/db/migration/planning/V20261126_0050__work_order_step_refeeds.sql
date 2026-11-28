-- 质量模块第 1 批（2026-11-26）：工艺流程快照带上"工序复投次数"，不良品处置返工时按它限制次数。
-- 之前下达的工单这一列为空，表示不限制。
alter table planning.work_order_step add column max_refeeds int;
comment on column planning.work_order_step.max_refeeds is '工序复投次数（返工回到这一步最多几次），下达时从工艺流程步骤复制；为空表示不限制';
