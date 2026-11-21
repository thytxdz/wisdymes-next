package com.wisdytech.mes.masterdata.material;

import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 物料的单位规则和换算（2026-11-17 决策）：
 * <ul>
 *   <li>基本单位：库存、投料、追溯的数量最终都按它记录；</li>
 *   <li>和基本单位同一类别的单位（不是包装类）按计量单位的系数自动换算，例如 t 和 kg；</li>
 *   <li>跨类别的单位（卷、桶、箱……）要在物料上维护换算：1 个这个单位 = 多少个基本单位；</li>
 *   <li>库存默认单位、BOM 默认单位只能选能换算的单位；</li>
 *   <li>物料不是草稿时，用到的单位都必须是启用的。</li>
 * </ul>
 * 计量单位表由 uom 子包维护，这里只读（同一个模块）。
 */
@Component
class MaterialUnits {

    /** 一个计量单位的换算信息。factor 是对类别基准的系数，包装类为 null。 */
    record UnitInfo(String code, String category, BigDecimal factor, DataStatus status) {

        boolean measurable() {
            return category != null && !"PACKAGE".equals(category) && factor != null;
        }
    }

    private final JdbcClient jdbc;

    MaterialUnits(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 保存物料前检查单位。
     *
     * @param conversions 物料自己的换算：单位编码 → 1 个这个单位等于多少个基本单位
     */
    void check(Material m, Map<String, BigDecimal> conversions) {
        Set<String> codes = new HashSet<>(conversions.keySet());
        codes.add(m.getUnit());
        codes.add(m.getStockUnit());
        codes.add(m.getBomUnit());
        codes.remove(null);
        Map<String, UnitInfo> units = load(codes);
        for (String code : codes) {
            if (!units.containsKey(code)) {
                throw new BusinessException("masterdata.material.unitNotFound", code);
            }
        }
        UnitInfo base = m.getUnit() == null ? null : units.get(m.getUnit());
        if (base == null && (!conversions.isEmpty() || m.getStockUnit() != null || m.getBomUnit() != null)) {
            throw new BusinessException("masterdata.material.baseUnitFirst");
        }
        for (String code : conversions.keySet()) {
            UnitInfo unit = units.get(code);
            if (code.equals(m.getUnit()) || sameCategory(base, unit)) {
                // 和基本单位同类别的单位会自动换算，不需要也不允许再配一个可能矛盾的系数
                throw new BusinessException("masterdata.material.conversionRedundant", code, m.getUnit());
            }
        }
        for (String code : new String[]{m.getStockUnit(), m.getBomUnit()}) {
            if (code != null && !code.equals(m.getUnit()) && !sameCategory(base, units.get(code))
                    && !conversions.containsKey(code)) {
                throw new BusinessException("masterdata.material.unitNotConvertible", code, m.getUnit());
            }
        }
        if (m.getStatus() != DataStatus.DRAFT) {
            checkActive(units.values());
        }
    }

    /** 启用物料前检查：用到的单位都必须是启用的。 */
    void checkActive(Material m, Set<String> conversionUnits) {
        Set<String> codes = new HashSet<>(conversionUnits);
        codes.add(m.getUnit());
        codes.add(m.getStockUnit());
        codes.add(m.getBomUnit());
        codes.remove(null);
        checkActive(load(codes).values());
    }

    private static void checkActive(Iterable<UnitInfo> units) {
        for (UnitInfo unit : units) {
            if (unit.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.material.unitNotActive", unit.code());
            }
        }
    }

    /**
     * 物料可以用的全部单位：基本单位、同类别的启用单位、物料自己换算过的单位。单据里选单位时用。
     */
    List<String> convertibleUnits(String baseUnit, Set<String> conversionUnits) {
        if (baseUnit == null) {
            return List.of();
        }
        UnitInfo base = load(Set.of(baseUnit)).get(baseUnit);
        Set<String> result = new LinkedHashSet<>();
        result.add(baseUnit);
        if (base != null && base.measurable()) {
            result.addAll(jdbc.sql("""
                            select code from masterdata.uom
                            where category = :category and status = 'ACTIVE' and not deleted order by factor, code""")
                    .param("category", base.category()).query(String.class).list());
        }
        result.addAll(conversionUnits);
        return List.copyOf(result);
    }

    /**
     * 把某个单位的数量换算成基本单位的数量。结果保留足够的精度，显示时再按单位的小数位数四舍五入。
     *
     * @param conversions 物料自己的换算
     */
    BigDecimal toBase(String materialCode, String baseUnit, Map<String, BigDecimal> conversions, BigDecimal quantity,
                      String unit) {
        if (Objects.equals(unit, baseUnit)) {
            return quantity;
        }
        if (conversions.containsKey(unit)) {
            return quantity.multiply(conversions.get(unit), MathContext.DECIMAL128);
        }
        Map<String, UnitInfo> units = load(Set.of(baseUnit, unit));
        UnitInfo base = units.get(baseUnit);
        UnitInfo from = units.get(unit);
        if (base == null || from == null || !sameCategory(base, from)) {
            throw new BusinessException("masterdata.material.unitNotConvertible", unit, baseUnit == null ? "" : baseUnit);
        }
        return quantity.multiply(from.factor(), MathContext.DECIMAL128).divide(base.factor(), MathContext.DECIMAL128)
                .stripTrailingZeros();
    }

    /** 同一个可以自动换算的类别（包装类不算）。 */
    private static boolean sameCategory(UnitInfo a, UnitInfo b) {
        return a != null && b != null && a.measurable() && b.measurable() && a.category().equals(b.category());
    }

    private Map<String, UnitInfo> load(Set<String> codes) {
        Map<String, UnitInfo> result = new HashMap<>();
        if (codes.isEmpty()) {
            return result;
        }
        jdbc.sql("select code, category, factor, status from masterdata.uom where code in (:codes) and not deleted")
                .param("codes", codes)
                .query((rs, n) -> new UnitInfo(rs.getString("code"), rs.getString("category"),
                        rs.getBigDecimal("factor"), DataStatus.valueOf(rs.getString("status"))))
                .list().forEach(u -> result.put(u.code(), u));
        return result;
    }
}
