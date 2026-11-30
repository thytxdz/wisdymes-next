package com.wisdytech.mes.equipment.downtime;

import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateSegment;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateView;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.RUN_STATE_READ;

/**
 * 设备状态看板接口（2026-11-29）：接了采集的设备当前状态、某天的状态时间线。
 */
@RestController
@RequestMapping("/api/equipment/run-states")
class RunStateController {

    private final DowntimeService service;

    RunStateController(DowntimeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + RUN_STATE_READ + "')")
    List<StateView> states(@RequestParam(required = false) Long lineId,
                           @RequestParam(required = false) String keyword) {
        return service.states(lineId, keyword);
    }

    @GetMapping("/{equipmentId}/timeline")
    @PreAuthorize("hasAuthority('" + RUN_STATE_READ + "')")
    List<StateSegment> timeline(@PathVariable long equipmentId,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
        return service.timeline(equipmentId, day);
    }
}
