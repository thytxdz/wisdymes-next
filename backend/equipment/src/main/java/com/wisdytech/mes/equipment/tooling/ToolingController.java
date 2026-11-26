package com.wisdytech.mes.equipment.tooling;

import com.wisdytech.mes.equipment.tooling.ToolingDtos.EquipmentOption;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.InstallRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.InstallationView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ModelOption;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.PositionView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.RemoveRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ReplaceRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.SavePositions;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.SaveTooling;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ScrapRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.SlotView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ToolingSearch;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ToolingView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.TypeOption;
import com.wisdytech.mes.platform.PageResult;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.POSITION_EDIT;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.POSITION_READ;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TOOLING_CREATE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TOOLING_DELETE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TOOLING_EDIT;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TOOLING_INSTALL;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TOOLING_READ;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TOOLING_SCRAP;

/**
 * 工装台账、工装位置、装机接口（2026-11-26）。
 */
@RestController
@RequestMapping("/api/equipment")
class ToolingController {

    private final ToolingService service;

    ToolingController(ToolingService service) {
        this.service = service;
    }

    // ---------- 工装位置 ----------

    /** 启用的设备型号（选型号维护位置） */
    @GetMapping("/tooling-positions/models")
    @PreAuthorize("hasAnyAuthority('" + POSITION_READ + "', '" + TOOLING_READ + "')")
    List<ModelOption> models(@RequestParam(required = false) String keyword) {
        return service.models(keyword);
    }

    @GetMapping("/tooling-positions")
    @PreAuthorize("hasAnyAuthority('" + POSITION_READ + "', '" + TOOLING_READ + "')")
    List<PositionView> positions(@RequestParam long modelId) {
        return service.positions(modelId);
    }

    @PutMapping("/tooling-positions")
    @PreAuthorize("hasAuthority('" + POSITION_EDIT + "')")
    List<PositionView> savePositions(@Valid @RequestBody SavePositions request) {
        return service.savePositions(request);
    }

    // ---------- 工装台账 ----------

    @GetMapping("/tooling")
    @PreAuthorize("hasAuthority('" + TOOLING_READ + "')")
    PageResult<ToolingView> search(@ParameterObject @ModelAttribute ToolingSearch search) {
        return service.search(search);
    }

    /** 工装型号：启用的、物料类型"工装备件"的物料 */
    @GetMapping("/tooling/types")
    @PreAuthorize("hasAuthority('" + TOOLING_READ + "')")
    List<TypeOption> types(@RequestParam(required = false) String keyword) {
        return service.types(keyword);
    }

    /** 可以装工装的设备（启用的、没报废的） */
    @GetMapping("/tooling/equipment-options")
    @PreAuthorize("hasAuthority('" + TOOLING_READ + "')")
    List<EquipmentOption> equipmentOptions(@RequestParam(required = false) String keyword) {
        return service.equipmentOptions(keyword);
    }

    @GetMapping("/tooling/{id}")
    @PreAuthorize("hasAuthority('" + TOOLING_READ + "')")
    ToolingView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/tooling")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + TOOLING_CREATE + "')")
    ToolingView create(@Valid @RequestBody SaveTooling request) {
        return service.create(request);
    }

    @PutMapping("/tooling/{id}")
    @PreAuthorize("hasAuthority('" + TOOLING_EDIT + "')")
    ToolingView update(@PathVariable long id, @Valid @RequestBody SaveTooling request) {
        return service.update(id, request);
    }

    @DeleteMapping("/tooling/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + TOOLING_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @PostMapping("/tooling/{id}/scrap")
    @PreAuthorize("hasAuthority('" + TOOLING_SCRAP + "')")
    ToolingView scrap(@PathVariable long id, @Valid @RequestBody ScrapRequest request) {
        return service.scrap(id, request);
    }

    // ---------- 装机 ----------

    /** 装机记录（按工装或按设备） */
    @GetMapping("/tooling/installations")
    @PreAuthorize("hasAuthority('" + TOOLING_READ + "')")
    List<InstallationView> installations(@RequestParam(required = false) Long toolingId,
                                         @RequestParam(required = false) Long equipmentId) {
        return service.installations(toolingId, equipmentId);
    }

    /** 设备的工装位置和上面装着的工装 */
    @GetMapping("/tooling/slots")
    @PreAuthorize("hasAuthority('" + TOOLING_READ + "')")
    List<SlotView> slots(@RequestParam long equipmentId) {
        return service.slots(equipmentId);
    }

    @PostMapping("/tooling/{id}/install")
    @PreAuthorize("hasAuthority('" + TOOLING_INSTALL + "')")
    ToolingView install(@PathVariable long id, @Valid @RequestBody InstallRequest request) {
        return service.install(id, request);
    }

    @PostMapping("/tooling/{id}/remove")
    @PreAuthorize("hasAuthority('" + TOOLING_INSTALL + "')")
    ToolingView remove(@PathVariable long id, @Valid @RequestBody RemoveRequest request) {
        return service.remove(id, request);
    }

    @PostMapping("/tooling/replace")
    @PreAuthorize("hasAuthority('" + TOOLING_INSTALL + "')")
    List<SlotView> replace(@Valid @RequestBody ReplaceRequest request) {
        return service.replace(request);
    }
}
