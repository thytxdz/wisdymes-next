package com.wisdytech.mes.masterdata;

import java.util.Optional;

/**
 * 物料的公开查询接口。其他模块（工单、仓储、质量……）要用物料信息时只能通过这里，不能直接查物料表。
 */
public interface MaterialCatalog {

    /** 按物料编码查找，已删除的物料查不到。 */
    Optional<MaterialInfo> findByCode(String code);
}
