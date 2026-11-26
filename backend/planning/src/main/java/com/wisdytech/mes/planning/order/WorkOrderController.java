package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.planning.order.OrderDtos.CompleteRequest;
import com.wisdytech.mes.planning.order.OrderDtos.ReleasePreview;
import com.wisdytech.mes.planning.order.OrderDtos.ReleaseRequest;
import com.wisdytech.mes.planning.order.OrderDtos.VersionRequest;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderDetail;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderInput;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderSearch;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderView;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_COMPLETE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_CREATE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_DELETE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_EDIT;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_READ;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_RELEASE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_WITHDRAW;

/**
 * 生产工单接口（2026-11-24 决策）：订单下的工单只读；不属于订单的工单可以新建、下达、撤回、完工。
 */
@RestController
@RequestMapping("/api/planning/work-orders")
class WorkOrderController {

    private final WorkOrderService service;

    WorkOrderController(WorkOrderService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + WORK_ORDER_READ + "')")
    PageResult<WorkOrderView> search(@ParameterObject @ModelAttribute WorkOrderSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_READ + "')")
    WorkOrderDetail get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + WORK_ORDER_CREATE + "')")
    WorkOrderView create(@Valid @RequestBody WorkOrderInput input) {
        return service.create(input);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_EDIT + "')")
    WorkOrderView update(@PathVariable long id, @Valid @RequestBody WorkOrderInput input) {
        return service.update(id, input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + WORK_ORDER_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @GetMapping("/{id}/release-preview")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_RELEASE + "')")
    ReleasePreview releasePreview(@PathVariable long id) {
        return service.releasePreview(id);
    }

    @PostMapping("/{id}/release")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_RELEASE + "')")
    WorkOrderDetail release(@PathVariable long id, @RequestBody ReleaseRequest request) {
        return service.release(id, request);
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_WITHDRAW + "')")
    WorkOrderView withdraw(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.withdraw(id, request.version());
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_COMPLETE + "')")
    WorkOrderView complete(@PathVariable long id, @Valid @RequestBody CompleteRequest request) {
        return service.complete(id, request);
    }
}
