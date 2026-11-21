package com.wisdytech.mes.masterdata.material;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 物料的供应商（可以有多个，2026-11-17 决策）。供应商表由 supplier 子包维护，这里只读它（同一个模块）。
 * <ul>
 *   <li>新关联的供应商必须是启用的；已经关联着的供应商后来停用了，关系照样保留（不影响物料保存）；</li>
 *   <li>新关联的供应商类型要对得上（2026-11-18 决策）：物料 → 物料类供应商，工装备件 → 工装备件类供应商，
 *       产品不关联供应商，还没选物料组的不能加供应商。供应商后来去掉了这个类型，已有关系照样保留；</li>
 *   <li>随物料一起整体保存：传 null 表示不改（导入时），传空列表表示清空。</li>
 * </ul>
 */
@Component
class MaterialSuppliers {

    /** 物料的一个供应商。 */
    record SupplierRef(long id, String code, String name, String status) {
    }

    private final MaterialSupplierMapper mapper;
    private final JdbcClient jdbc;

    MaterialSuppliers(MaterialSupplierMapper mapper, JdbcClient jdbc) {
        this.mapper = mapper;
        this.jdbc = jdbc;
    }

    /** 物料 ID → 供应商（按供应商编码排好）。 */
    Map<Long, List<SupplierRef>> of(Collection<Long> materialIds) {
        Map<Long, List<SupplierRef>> result = new HashMap<>();
        if (materialIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        select ms.material_id, s.id, s.code, s.name, s.status
                        from masterdata.material_supplier ms join masterdata.supplier s on s.id = ms.supplier_id
                        where ms.material_id in (:ids) order by s.code""")
                .param("ids", materialIds)
                .query((rs, n) -> Map.entry(rs.getLong("material_id"), new SupplierRef(rs.getLong("id"),
                        rs.getString("code"), rs.getString("name"), rs.getString("status"))))
                .list().forEach(e -> result.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return result;
    }

    /** 整体替换物料的供应商。新加的必须是启用的、类型对得上的供应商。 */
    void replace(long materialId, MaterialType materialType, List<Long> supplierIds) {
        if (supplierIds == null) {
            return;
        }
        Set<Long> wanted = new LinkedHashSet<>(supplierIds);
        Set<Long> current = new LinkedHashSet<>(mapper.selectList(Wrappers.<MaterialSupplier>lambdaQuery()
                .eq(MaterialSupplier::getMaterialId, materialId)).stream().map(MaterialSupplier::getSupplierId).toList());
        Set<Long> added = new LinkedHashSet<>(wanted);
        added.removeAll(current);
        if (!added.isEmpty()) {
            if (materialType == null) {
                throw new BusinessException("masterdata.material.supplierNeedsGroup");
            }
            String wantedType = materialType.supplierType();
            if (wantedType == null) {
                throw new BusinessException("masterdata.material.supplierNotAllowed");
            }
            Set<Long> matching = new HashSet<>(jdbc.sql("""
                            select supplier_id from masterdata.supplier_type
                            where supplier_id in (:ids) and supplier_type = :t""")
                    .param("ids", added).param("t", wantedType).query(Long.class).list());
            Map<Long, String[]> found = new HashMap<>();
            jdbc.sql("select id, code, status from masterdata.supplier where id in (:ids) and not deleted")
                    .param("ids", added)
                    .query((rs, n) -> Map.entry(rs.getLong("id"), new String[]{rs.getString("code"), rs.getString("status")}))
                    .list().forEach(e -> found.put(e.getKey(), e.getValue()));
            for (Long id : added) {
                String[] supplier = found.get(id);
                if (supplier == null) {
                    throw new BusinessException("masterdata.material.supplierNotFound", id);
                }
                if (!"ACTIVE".equals(supplier[1])) {
                    throw new BusinessException("masterdata.material.supplierNotActive", supplier[0]);
                }
                if (!matching.contains(id)) {
                    throw new BusinessException("masterdata.material.supplierTypeMismatch." + wantedType, supplier[0]);
                }
            }
        }
        Set<Long> removed = new LinkedHashSet<>(current);
        removed.removeAll(wanted);
        if (!removed.isEmpty()) {
            mapper.delete(Wrappers.<MaterialSupplier>lambdaQuery().eq(MaterialSupplier::getMaterialId, materialId)
                    .in(MaterialSupplier::getSupplierId, removed));
        }
        for (Long id : added) {
            MaterialSupplier row = new MaterialSupplier();
            row.setMaterialId(materialId);
            row.setSupplierId(id);
            mapper.insert(row);
        }
    }

    void removeAll(long materialId) {
        mapper.delete(Wrappers.<MaterialSupplier>lambdaQuery().eq(MaterialSupplier::getMaterialId, materialId));
    }
}
