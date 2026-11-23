-- 环境区加"粉尘颗粒度"上限（2026-11-22 用户定的叫法）：≥0.5 μm 粒子数，单位 个/m³（ISO 14644-1，例如 ISO 8 级 = 3,520,000）
alter table masterdata.env_zone add column particle_max numeric(14, 0);
alter table masterdata.env_zone add constraint ck_env_zone_particle check (particle_max is null or particle_max >= 0);
comment on column masterdata.env_zone.particle_max is '粉尘颗粒度上限（≥0.5 μm 粒子数，个/m³）';
