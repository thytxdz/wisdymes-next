package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CreateRotationGroup;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportAdjustments;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportResult;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.RotationGroupView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.Roster;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SaveAdjustments;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.UpdateRotationGroup;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.ROSTER_EDIT;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.ROSTER_READ;

/**
 * 轮班排班接口：轮换组、排班表、手工调整。
 */
@RestController
@RequestMapping("/api/masterdata/roster")
class RosterController {

    private final RosterService service;

    RosterController(RosterService service) {
        this.service = service;
    }

    /** 排班表：from 到 to（含）每个在职人员每天在哪个班组，最多 62 天 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
    Roster roster(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.roster(from, to);
    }

    @PutMapping("/adjustments")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + ROSTER_EDIT + "')")
    void saveAdjustments(@Valid @RequestBody SaveAdjustments request) {
        service.saveAdjustments(request.items());
    }

    /** 从 Excel 粘贴排班：工号、日期、班组编码（"休息"或留空 = 休息） */
    @PostMapping("/adjustments/import")
    @PreAuthorize("hasAuthority('" + ROSTER_EDIT + "')")
    ImportResult importAdjustments(@Valid @RequestBody ImportAdjustments request) {
        return service.importAdjustments(request.rows());
    }

    @GetMapping("/groups")
    @PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
    List<RotationGroupView> groups() {
        return service.groups();
    }

    @PostMapping("/groups")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + ROSTER_EDIT + "')")
    RotationGroupView createGroup(@Valid @RequestBody CreateRotationGroup request) {
        return service.createGroup(request);
    }

    @PutMapping("/groups/{id}")
    @PreAuthorize("hasAuthority('" + ROSTER_EDIT + "')")
    RotationGroupView updateGroup(@PathVariable long id, @Valid @RequestBody UpdateRotationGroup request) {
        return service.updateGroup(id, request);
    }

    @DeleteMapping("/groups/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + ROSTER_EDIT + "')")
    void deleteGroup(@PathVariable long id) {
        service.deleteGroup(id);
    }
}
