package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.planning.order.WorkOrderSpecService.OperationSpec;
import com.wisdytech.mes.planning.order.WorkOrderSpecService.RevisionView;
import com.wisdytech.mes.planning.order.WorkOrderSpecService.UpgradeRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_EDIT;
import static com.wisdytech.mes.planning.order.PlanningDeclarations.WORK_ORDER_READ;

/**
 * 工单工艺快照（2026-11-29）：看各版本、看某个版本的内容、升版（新版立即生效，旧版失效）。
 */
@RestController
@RequestMapping("/api/planning/work-orders/{id}/spec-revisions")
class WorkOrderSpecController {

    private final WorkOrderSpecService service;

    WorkOrderSpecController(WorkOrderSpecService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + WORK_ORDER_READ + "')")
    List<RevisionView> revisions(@PathVariable long id) {
        return service.revisions(id);
    }

    @GetMapping("/{revision}")
    @PreAuthorize("hasAuthority('" + WORK_ORDER_READ + "')")
    List<OperationSpec> items(@PathVariable long id, @PathVariable int revision) {
        return service.revisionItems(id, revision);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + WORK_ORDER_EDIT + "')")
    RevisionView upgrade(@PathVariable long id, @RequestBody UpgradeRequest request) {
        return service.upgrade(id, request);
    }
}
