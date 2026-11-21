-- 启用前必填（2026-11-17 决策）：草稿可以先不填完必填项，启用时必须填全。
-- 必填的列改成允许为空，但"不是草稿时不能为空"由约束保证：就算程序有漏洞，也不会出现不完整的启用数据。
alter table platform.org_unit
    alter column name drop not null,
    add constraint ck_org_unit_complete check (status = 'DRAFT' or name is not null);

-- 业务字典的值：启用前至少要有一种语言的名称
alter table platform.dict_value
    add constraint ck_dict_value_complete check (status = 'DRAFT' or names <> '{}'::jsonb);
