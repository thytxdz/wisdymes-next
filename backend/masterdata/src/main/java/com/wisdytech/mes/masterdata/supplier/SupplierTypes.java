package com.wisdytech.mes.masterdata.supplier;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 供应商的类型（多选），存在 {@code masterdata.supplier_type}。按 {@link SupplierType} 的顺序返回。
 */
@Component
class SupplierTypes {

    private final JdbcClient jdbc;

    SupplierTypes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 供应商 ID → 类型。 */
    Map<Long, List<SupplierType>> of(Collection<Long> supplierIds) {
        Map<Long, List<SupplierType>> result = new HashMap<>();
        if (supplierIds.isEmpty()) {
            return result;
        }
        jdbc.sql("select supplier_id, supplier_type from masterdata.supplier_type where supplier_id in (:ids)")
                .param("ids", supplierIds)
                .query((rs, n) -> Map.entry(rs.getLong("supplier_id"), SupplierType.valueOf(rs.getString("supplier_type"))))
                .list().forEach(e -> result.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        result.values().forEach(list -> list.sort(Comparator.naturalOrder()));
        return result;
    }

    List<SupplierType> of(long supplierId) {
        return of(List.of(supplierId)).getOrDefault(supplierId, List.of());
    }

    /** 有这个类型的供应商 ID。 */
    List<Long> suppliersOf(SupplierType type) {
        return jdbc.sql("select supplier_id from masterdata.supplier_type where supplier_type = :t")
                .param("t", type.name()).query(Long.class).list();
    }

    /** 整体替换；null 当作空列表。 */
    void replace(long supplierId, Collection<SupplierType> types) {
        jdbc.sql("delete from masterdata.supplier_type where supplier_id = :id").param("id", supplierId).update();
        if (types == null) {
            return;
        }
        for (SupplierType type : types.stream().distinct().toList()) {
            jdbc.sql("insert into masterdata.supplier_type (supplier_id, supplier_type) values (:id, :t)")
                    .param("id", supplierId).param("t", type.name()).update();
        }
    }
}
