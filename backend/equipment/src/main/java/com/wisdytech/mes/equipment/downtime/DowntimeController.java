package com.wisdytech.mes.equipment.downtime;

import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ClassifyRequest;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.DowntimeSearch;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.DowntimeView;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.EquipmentOption;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ManualRequest;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StatsRow;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StatsSearch;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ToRepairRequest;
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

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.DOWNTIME_CLASSIFY;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.DOWNTIME_CREATE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.DOWNTIME_DELETE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.DOWNTIME_EDIT;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.DOWNTIME_READ;

/**
 * 停机记录接口（2026-11-29）：查询、选原因、人工补录、转维修、统计。
 */
@RestController
@RequestMapping("/api/equipment/downtimes")
class DowntimeController {

    private final DowntimeService service;

    DowntimeController(DowntimeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + DOWNTIME_READ + "')")
    PageResult<DowntimeView> search(@ParameterObject @ModelAttribute DowntimeSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + DOWNTIME_READ + "')")
    DowntimeView get(@PathVariable long id) {
        return service.get(id);
    }

    /** 人工补录时可以选的设备 */
    @GetMapping("/equipment-options")
    @PreAuthorize("hasAuthority('" + DOWNTIME_READ + "')")
    List<EquipmentOption> equipmentOptions(@RequestParam(required = false) String keyword) {
        return service.equipmentOptions(keyword);
    }

    @GetMapping("/stats")
    @PreAuthorize("hasAuthority('" + DOWNTIME_READ + "')")
    List<StatsRow> stats(@Valid @ParameterObject @ModelAttribute StatsSearch search) {
        return service.stats(search);
    }

    @PostMapping("/classify")
    @PreAuthorize("hasAuthority('" + DOWNTIME_CLASSIFY + "')")
    List<DowntimeView> classify(@Valid @RequestBody ClassifyRequest request) {
        return service.classify(request);
    }

    @PostMapping("/{id}/repair")
    @PreAuthorize("hasAuthority('" + DOWNTIME_CLASSIFY + "') and hasAuthority('equipment.repair.create')")
    DowntimeView toRepair(@PathVariable long id, @Valid @RequestBody ToRepairRequest request) {
        return service.toRepair(id, request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + DOWNTIME_CREATE + "')")
    DowntimeView create(@Valid @RequestBody ManualRequest request) {
        return service.createManual(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + DOWNTIME_EDIT + "')")
    DowntimeView update(@PathVariable long id, @Valid @RequestBody ManualRequest request) {
        return service.updateManual(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DOWNTIME_DELETE + "')")
    void delete(@PathVariable long id) {
        service.deleteManual(id);
    }
}
