package com.wisdytech.mes.masterdata;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 物料的公开查询接口。其他模块（工单、仓储、质量……）要用物料信息时只能通过这里，不能直接查物料表。
 */
public interface MaterialCatalog {

    /** 按物料编码查找，已删除的物料查不到。草稿和停用的也能查到（用于显示历史数据），引用前要检查状态。 */
    Optional<MaterialInfo> findByCode(String code);

    /** 按 ID 查找，已删除的物料查不到。 */
    Optional<MaterialInfo> findById(long id);

    /**
     * 按编码或名称查启用的物料（单据里选物料用），最多返回 limit 条，按编码排序。
     *
     * @param type 物料类型编码（例如 PRODUCT），为空不限
     */
    List<MaterialInfo> searchActive(String keyword, String type, int limit);

    /**
     * 这个物料可以用的单位（单据里选单位时用）：基本单位、和基本单位同类别的单位、物料自己换算过的单位。
     * 物料不存在时返回 404 错误。
     */
    List<String> convertibleUnits(String materialCode);

    /**
     * 把某个单位的数量换算成基本单位的数量（2026-11-17 决策：单据同时保存"填的数量和单位"和"基本单位数量"）。
     * 换算不了时抛出 400 错误。结果保留足够的精度，显示时再按单位的小数位数四舍五入。
     */
    BigDecimal toBaseQuantity(String materialCode, BigDecimal quantity, String unit);
}
