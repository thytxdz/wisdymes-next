-- 配方参数去掉"方式"（下发 / 只校验）（2026-11-22 用户决定）。
-- 配方只管设定值和允许范围；下发还是校验由设备在运行时调哪个接口决定（调下发接口就下发设定值，
-- 上报设定值就按范围校验），同一份配方两种都能用。设备支不支持下发是设备型号的属性，以后放在设备型号参数映射里（U-014）。
alter table masterdata.recipe_param
    drop constraint ck_recipe_param_mode,
    drop column mode;
