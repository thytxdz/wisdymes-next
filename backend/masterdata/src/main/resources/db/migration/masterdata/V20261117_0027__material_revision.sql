-- 物料加"版本"（2026-11-22 用户定，非必填）：ERP 的物料 / 图纸版本，例如 CV13 BOM 里的 A、B
alter table masterdata.material add column revision varchar(16);
comment on column masterdata.material.revision is '物料版本（ERP 物料 / 图纸版本），非必填';
