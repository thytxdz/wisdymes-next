-- 物料类型里的"成品"和"半成品"合并成"产品"（2026-11-17 用户决定）：同一个东西在不同工段身份不同，
-- 例如电芯是电芯段的成品，又作为半成品投入模组线，分成两种类型定义不了。
-- 预置的 FG（成品）、SFG（半成品）两个物料组保留，类型都变成产品，客户可以按需要调整分组。
alter table masterdata.material drop constraint ck_material_type;
alter table masterdata.material_group drop constraint ck_material_group_type;
update masterdata.material set material_type = 'PRODUCT' where material_type in ('FINISHED', 'SEMI_FINISHED');
update masterdata.material_group set material_type = 'PRODUCT' where material_type in ('FINISHED', 'SEMI_FINISHED');
alter table masterdata.material
    add constraint ck_material_type check (material_type in ('PRODUCT', 'PURCHASED', 'TOOLING'));
alter table masterdata.material_group
    add constraint ck_material_group_type check (material_type in ('PRODUCT', 'PURCHASED', 'TOOLING'));
comment on column masterdata.material.material_type is '物料类型，由物料组（顶层组）自动带出：PRODUCT 产品（自己生产的）、PURCHASED 物料、TOOLING 工装';
comment on column masterdata.material_group.material_type is '物料类型（只有顶层组填，子组继承）：PRODUCT 产品、PURCHASED 物料、TOOLING 工装';
