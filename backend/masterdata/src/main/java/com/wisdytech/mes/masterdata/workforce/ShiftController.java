package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CurrentShift;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SaveShifts;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ShiftView;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.SHIFT_EDIT;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.SHIFT_READ;

/**
 * 班次接口：全厂统一，整张表一起保存。
 */
@RestController
@RequestMapping("/api/masterdata/shifts")
class ShiftController {

    private final ShiftService service;

    ShiftController(ShiftService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + SHIFT_READ + "')")
    List<ShiftView> list() {
        return service.list();
    }

    /** 现在是哪个班次、算哪个生产日（按工厂时区） */
    @GetMapping("/current")
    @PreAuthorize("isAuthenticated()")
    CurrentShift current() {
        return service.current();
    }

    @PutMapping
    @PreAuthorize("hasAuthority('" + SHIFT_EDIT + "')")
    List<ShiftView> save(@Valid @RequestBody SaveShifts request) {
        return service.save(request);
    }
}
