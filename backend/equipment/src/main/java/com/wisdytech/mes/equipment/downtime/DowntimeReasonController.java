package com.wisdytech.mes.equipment.downtime;

import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonSave;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonStatus;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.DOWNTIME_READ;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REASON_CREATE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REASON_EDIT;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REASON_READ;

/**
 * 停机原因接口（2026-11-29）。
 */
@RestController
@RequestMapping("/api/equipment/downtime-reasons")
class DowntimeReasonController {

    private final DowntimeReasonService service;

    DowntimeReasonController(DowntimeReasonService service) {
        this.service = service;
    }

    /** 停机记录页面选原因也要用，所以看停机记录的人也能查 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + REASON_READ + "') or hasAuthority('" + DOWNTIME_READ + "')")
    List<ReasonView> list(@RequestParam(required = false) Boolean activeOnly) {
        return service.list(activeOnly);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + REASON_CREATE + "')")
    ReasonView create(@Valid @RequestBody ReasonSave request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + REASON_EDIT + "')")
    ReasonView update(@PathVariable long id, @Valid @RequestBody ReasonSave request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('" + REASON_EDIT + "')")
    ReasonView activate(@PathVariable long id) {
        return service.setStatus(id, ReasonStatus.ACTIVE);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('" + REASON_EDIT + "')")
    ReasonView deactivate(@PathVariable long id) {
        return service.setStatus(id, ReasonStatus.INACTIVE);
    }
}
