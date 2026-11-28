package com.wisdytech.mes.production.material;

import com.wisdytech.mes.inventory.StockQueries.StockRow;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.production.material.MaterialDtos.PlanLine;
import com.wisdytech.mes.production.material.MaterialDtos.ReceiveRequest;
import com.wisdytech.mes.production.material.MaterialDtos.RequestDetail;
import com.wisdytech.mes.production.material.MaterialDtos.RequestSearch;
import com.wisdytech.mes.production.material.MaterialDtos.RequestView;
import com.wisdytech.mes.production.material.MaterialDtos.SaveRequest;
import com.wisdytech.mes.production.material.MaterialDtos.VersionRequest;
import com.wisdytech.mes.production.material.MaterialDtos.WarehouseOption;
import com.wisdytech.mes.production.material.MaterialDtos.WorkOrderOption;
import com.wisdytech.mes.production.support.Idempotency;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_CLOSE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_CREATE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_DELETE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_EDIT;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_READ;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_RECEIVE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.MATERIAL_REQUEST_SUBMIT;

/**
 * 线边物料单接口（2026-11-26）：领料、补料、退料；提交、收料确认、关闭。
 */
@RestController
@RequestMapping("/api/production/material-requests")
class MaterialRequestController {

    private final MaterialRequestService service;
    private final Idempotency idempotency;

    MaterialRequestController(MaterialRequestService service, Idempotency idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_READ + "')")
    PageResult<RequestView> search(RequestSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_READ + "')")
    RequestDetail get(@PathVariable long id) {
        return service.get(id);
    }

    /** 启用的线边库 */
    @GetMapping("/warehouses")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_READ + "')")
    List<WarehouseOption> warehouses() {
        return service.warehouseOptions();
    }

    /** 可以领料的工单（已下达、生产中） */
    @GetMapping("/work-orders")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_READ + "')")
    List<WorkOrderOption> workOrders(@RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) Long warehouseId) {
        return service.workOrderOptions(keyword, warehouseId);
    }

    /** 工单在这个线边库的物料计划：需求、已领、还能领 */
    @GetMapping("/plan")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_READ + "')")
    List<PlanLine> plan(@RequestParam long workOrderId, @RequestParam long warehouseId,
                        @RequestParam(required = false) Long requestId) {
        return service.plan(workOrderId, warehouseId, requestId);
    }

    /** 退料时可以选的批次（线边库里有结存的） */
    @GetMapping("/return-candidates")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_READ + "')")
    PageResult<StockRow> returnCandidates(@RequestParam long warehouseId,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size) {
        return service.returnCandidates(warehouseId, keyword, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_CREATE + "')")
    RequestDetail create(@Valid @RequestBody SaveRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_EDIT + "')")
    RequestDetail update(@PathVariable long id, @Valid @RequestBody SaveRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_SUBMIT + "')")
    RequestDetail submit(@PathVariable long id, @Valid @RequestBody VersionRequest request) {
        return service.submit(id, request.version());
    }

    @PostMapping("/{id}/receive")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_RECEIVE + "')")
    RequestDetail receive(@PathVariable long id,
                          @RequestHeader(name = Idempotency.HEADER, required = false) String key,
                          @Valid @RequestBody ReceiveRequest request) {
        // 带请求号时防重复提交：网络断了重试不会重复收料
        return idempotency.run(key, "material-request.receive", RequestDetail.class,
                () -> service.receive(id, request));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('" + MATERIAL_REQUEST_CLOSE + "')")
    RequestDetail close(@PathVariable long id, @Valid @RequestBody VersionRequest request) {
        return service.close(id, request.version());
    }
}
