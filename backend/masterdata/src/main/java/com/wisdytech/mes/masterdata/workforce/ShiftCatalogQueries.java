package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.ShiftCatalog;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * {@link ShiftCatalog} 的实现：启用的班次（和班组、排班用的是同一份数据）。
 */
@Component
class ShiftCatalogQueries implements ShiftCatalog {

    private final WorkforceRefs refs;

    ShiftCatalogQueries(WorkforceRefs refs) {
        this.refs = refs;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShiftSlot> enabled() {
        return refs.enabledShifts().stream()
                .map(s -> new ShiftSlot(s.id(), s.code(), s.start(), s.minutes()))
                .toList();
    }
}
