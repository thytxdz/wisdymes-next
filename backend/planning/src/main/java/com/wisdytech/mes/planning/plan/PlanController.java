package com.wisdytech.mes.planning.plan;

import com.wisdytech.mes.planning.plan.PlanDtos.PlanInput;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanOption;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanView;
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

/**
 * 生产计划接口（2026-11-24 决策）。
 */
@RestController
@RequestMapping("/api/planning/plans")
class PlanController {

    private final PlanService service;

    PlanController(PlanService service) {
        this.service = service;
    }

    /**
     * @param keyword 按计划编码、名称查
     * @param date    只看覆盖这一天的计划
     */
    @GetMapping
    @PreAuthorize("hasAuthority('" + PlanPermissions.READ + "')")
    List<PlanView> list(@RequestParam(required = false) String keyword,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.list(keyword, date);
    }

    /** 订单选"所属计划"用：有订单新增或编辑权限的人都能查 */
    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('planning.order.create', 'planning.order.edit', '" + PlanPermissions.READ + "')")
    List<PlanOption> options() {
        return service.options();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + PlanPermissions.READ + "')")
    PlanView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + PlanPermissions.CREATE + "')")
    PlanView create(@Valid @RequestBody PlanInput input) {
        return service.create(input);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + PlanPermissions.EDIT + "')")
    PlanView update(@PathVariable long id, @Valid @RequestBody PlanInput input) {
        return service.update(id, input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + PlanPermissions.DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}
