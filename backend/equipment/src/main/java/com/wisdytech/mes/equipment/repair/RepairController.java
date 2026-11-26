package com.wisdytech.mes.equipment.repair;

import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.equipment.repair.RepairDtos.AssetOption;
import com.wisdytech.mes.equipment.repair.RepairDtos.CancelRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.ConfirmRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.FinishRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.OutsourceRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairDetail;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairSearch;
import com.wisdytech.mes.equipment.repair.RepairDtos.RepairView;
import com.wisdytech.mes.equipment.repair.RepairDtos.ReportRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.ReturnRequest;
import com.wisdytech.mes.equipment.repair.RepairDtos.VersionRequest;
import com.wisdytech.mes.platform.PageResult;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REPAIR_CANCEL;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REPAIR_CONFIRM;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REPAIR_CREATE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REPAIR_HANDLE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.REPAIR_READ;

/**
 * 维修工单接口（2026-11-26）：报修、接单、委外、返回、维修完成、确认、取消。
 */
@RestController
@RequestMapping("/api/equipment/repairs")
class RepairController {

    private final RepairService service;

    RepairController(RepairService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + REPAIR_READ + "')")
    PageResult<RepairView> search(@ParameterObject @ModelAttribute RepairSearch search) {
        return service.search(search);
    }

    /** 可以报修的设备和工装 */
    @GetMapping("/assets")
    @PreAuthorize("hasAuthority('" + REPAIR_READ + "')")
    List<AssetOption> assets(@RequestParam(required = false) AssetType type,
                             @RequestParam(required = false) String keyword) {
        return service.assets(type, keyword);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + REPAIR_READ + "')")
    RepairDetail get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + REPAIR_CREATE + "')")
    RepairDetail report(@Valid @RequestBody ReportRequest request) {
        return service.report(request);
    }

    @PostMapping("/{id}/accept")
    @PreAuthorize("hasAuthority('" + REPAIR_HANDLE + "')")
    RepairDetail accept(@PathVariable long id, @Valid @RequestBody VersionRequest request) {
        return service.accept(id, request.version());
    }

    @PostMapping("/{id}/outsource")
    @PreAuthorize("hasAuthority('" + REPAIR_HANDLE + "')")
    RepairDetail outsource(@PathVariable long id, @Valid @RequestBody OutsourceRequest request) {
        return service.outsource(id, request);
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("hasAuthority('" + REPAIR_HANDLE + "')")
    RepairDetail returnBack(@PathVariable long id, @Valid @RequestBody ReturnRequest request) {
        return service.returnBack(id, request);
    }

    @PostMapping("/{id}/finish")
    @PreAuthorize("hasAuthority('" + REPAIR_HANDLE + "')")
    RepairDetail finish(@PathVariable long id, @Valid @RequestBody FinishRequest request) {
        return service.finish(id, request);
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('" + REPAIR_CONFIRM + "')")
    RepairDetail confirm(@PathVariable long id, @Valid @RequestBody ConfirmRequest request) {
        return service.confirm(id, request);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('" + REPAIR_CANCEL + "')")
    RepairDetail cancel(@PathVariable long id, @Valid @RequestBody CancelRequest request) {
        return service.cancel(id, request);
    }
}
