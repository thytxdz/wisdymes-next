package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.planning.order.OrderDtos.CompleteRequest;
import com.wisdytech.mes.planning.order.OrderDtos.OrderDetail;
import com.wisdytech.mes.planning.order.OrderDtos.OrderInput;
import com.wisdytech.mes.planning.order.OrderDtos.OrderSearch;
import com.wisdytech.mes.planning.order.OrderDtos.OrderView;
import com.wisdytech.mes.planning.order.OrderDtos.ProductRef;
import com.wisdytech.mes.planning.order.OrderDtos.ReleasePreview;
import com.wisdytech.mes.planning.order.OrderDtos.ReleaseRequest;
import com.wisdytech.mes.planning.order.OrderDtos.RouteOption;
import com.wisdytech.mes.planning.order.OrderDtos.VersionRequest;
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

import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_COMPLETE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_CREATE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_DELETE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_EDIT;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_READ;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_RELEASE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.ORDER_WITHDRAW;

/**
 * 生产订单接口（2026-11-24 决策）。
 */
@RestController
@RequestMapping("/api/planning/orders")
class OrderController {

    private final OrderService service;
    private final MaterialCatalog materials;
    private final PlanningQueries q;

    OrderController(OrderService service, MaterialCatalog materials, PlanningQueries q) {
        this.service = service;
        this.materials = materials;
        this.q = q;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + ORDER_READ + "')")
    PageResult<OrderView> search(@ParameterObject @ModelAttribute OrderSearch search) {
        return service.search(search);
    }

    /** 选产品用（启用的、类型是产品的物料）：计划员不一定有物料的查看权限 */
    @GetMapping("/products")
    @PreAuthorize("hasAnyAuthority('planning.order.read', 'planning.workOrder.read', 'planning.plan.read')")
    List<ProductRef> products(@RequestParam(required = false) String keyword) {
        return materials.searchActive(keyword, "PRODUCT", 50).stream()
                .map(m -> new ProductRef(m.id(), m.code(), m.name(), m.spec(), m.unit())).toList();
    }

    /** 选物料用（启用的任意物料，裂变时选"新物料"） */
    @GetMapping("/materials")
    @PreAuthorize("hasAnyAuthority('planning.batch.split', 'planning.order.read')")
    List<ProductRef> materials(@RequestParam(required = false) String keyword) {
        return materials.searchActive(keyword, null, 50).stream()
                .map(m -> new ProductRef(m.id(), m.code(), m.name(), m.spec(), m.unit())).toList();
    }

    /** 产品已启用的工艺流程（单独新建工单时选） */
    @GetMapping("/products/{id}/routes")
    @PreAuthorize("hasAnyAuthority('planning.order.read', 'planning.workOrder.read')")
    List<RouteOption> routes(@PathVariable long id) {
        return q.definitions().activeRoutes(id).stream()
                .map(r -> new RouteOption(r.id(), r.revision(), r.names())).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + ORDER_READ + "')")
    OrderDetail get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + ORDER_CREATE + "')")
    OrderView create(@Valid @RequestBody OrderInput input) {
        return service.create(input);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + ORDER_EDIT + "')")
    OrderView update(@PathVariable long id, @Valid @RequestBody OrderInput input) {
        return service.update(id, input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + ORDER_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 下达前预览：会拆出哪些工单、各用哪个工艺流程、有什么问题 */
    @GetMapping("/{id}/release-preview")
    @PreAuthorize("hasAuthority('" + ORDER_RELEASE + "')")
    ReleasePreview releasePreview(@PathVariable long id) {
        return service.releasePreview(id);
    }

    @PostMapping("/{id}/release")
    @PreAuthorize("hasAuthority('" + ORDER_RELEASE + "')")
    OrderDetail release(@PathVariable long id, @RequestBody ReleaseRequest request) {
        return service.release(id, request);
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('" + ORDER_WITHDRAW + "')")
    OrderView withdraw(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.withdraw(id, request.version());
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('" + ORDER_COMPLETE + "')")
    OrderView complete(@PathVariable long id, @Valid @RequestBody CompleteRequest request) {
        return service.complete(id, request);
    }
}
