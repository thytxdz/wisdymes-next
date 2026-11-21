-- 字典数据跟着主数据模块的改动调整（2026-11-18 决策）：
--   masterdata.supplierType 从业务字典改成系统字典，原来客户维护的值不再用，删掉；
--   物料类型 TOOLING 改名为 TOOLING_SPARE，改过的显示名称跟着搬过去。
delete from platform.dict_value where dict_code = 'masterdata.supplierType';
update platform.dict_label_override set value = 'TOOLING_SPARE'
where dict_code = 'masterdata.materialType' and value = 'TOOLING';
