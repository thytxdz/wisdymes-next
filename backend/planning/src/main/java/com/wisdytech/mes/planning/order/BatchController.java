package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.planning.order.OrderDtos.BatchDetail;
import com.wisdytech.mes.planning.order.OrderDtos.BatchInput;
import com.wisdytech.mes.planning.order.OrderDtos.BatchSearch;
import com.wisdytech.mes.planning.order.OrderDtos.BatchView;
import com.wisdytech.mes.planning.order.OrderDtos.SplitInput;
import com.wisdytech.mes.planning.order.OrderDtos.SplitOption;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_COMPLETE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_CREATE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_DELETE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_EDIT;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_PAUSE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_READ;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_RELEASE;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_SPLIT;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.BATCH_WITHDRAW;

/**
 * 生产批次接口（2026-11-24 决策）。
 */
@RestController
@RequestMapping("/api/planning/batches")
class BatchController {

    private final BatchService service;

    BatchController(BatchService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + BATCH_READ + "')")
    PageResult<BatchView> search(@ParameterObject @ModelAttribute BatchSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + BATCH_READ + "')")
    BatchDetail get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + BATCH_CREATE + "')")
    BatchView create(@Valid @RequestBody BatchInput input) {
        return service.create(input);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + BATCH_EDIT + "')")
    BatchView update(@PathVariable long id, @Valid @RequestBody BatchInput input) {
        return service.update(id, input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + BATCH_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @PostMapping("/{id}/release")
    @PreAuthorize("hasAuthority('" + BATCH_RELEASE + "')")
    BatchView release(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.release(id, request.version());
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('" + BATCH_WITHDRAW + "')")
    BatchView withdraw(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.withdraw(id, request.version());
    }

    @PostMapping("/{id}/pause")
    @PreAuthorize("hasAuthority('" + BATCH_PAUSE + "')")
    BatchView pause(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.pause(id, request.version());
    }

    @PostMapping("/{id}/resume")
    @PreAuthorize("hasAuthority('" + BATCH_PAUSE + "')")
    BatchView resume(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.resume(id, request.version());
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('" + BATCH_COMPLETE + "')")
    BatchView complete(@PathVariable long id, @RequestBody VersionRequest request) {
        return service.complete(id, request.version());
    }

    /** 裂变：可以从哪些工序开始 */
    @GetMapping("/{id}/split-options")
    @PreAuthorize("hasAuthority('" + BATCH_SPLIT + "')")
    List<SplitOption> splitOptions(@PathVariable long id) {
        return service.splitOptions(id);
    }

    @PostMapping("/split")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + BATCH_SPLIT + "')")
    BatchView split(@Valid @RequestBody SplitInput input) {
        return service.split(input);
    }
}
