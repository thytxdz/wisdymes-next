package com.wisdytech.mes.equipment.history;

import com.wisdytech.mes.equipment.history.AssetEvents.AssetEventSearch;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetEventView;
import com.wisdytech.mes.platform.PageResult;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.HISTORY_READ;

/**
 * 资产履历查询（2026-11-26）。
 */
@RestController
@RequestMapping("/api/equipment/asset-events")
class AssetEventController {

    private final AssetEvents events;

    AssetEventController(AssetEvents events) {
        this.events = events;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + HISTORY_READ + "')")
    PageResult<AssetEventView> search(@ParameterObject @ModelAttribute AssetEventSearch search) {
        return events.search(search);
    }
}
