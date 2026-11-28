package com.wisdytech.mes.quality.hold;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.quality.hold.HoldDtos.BatchOption;
import com.wisdytech.mes.quality.hold.HoldDtos.CreateHold;
import com.wisdytech.mes.quality.hold.HoldDtos.EquipmentOption;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldDetail;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldSearch;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldView;
import com.wisdytech.mes.quality.hold.HoldDtos.LotOption;
import com.wisdytech.mes.quality.hold.HoldDtos.OperationOption;
import com.wisdytech.mes.quality.hold.HoldDtos.ReleaseRequest;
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

import static com.wisdytech.mes.quality.config.QualityDeclarations.HOLD_CREATE;
import static com.wisdytech.mes.quality.config.QualityDeclarations.HOLD_READ;
import static com.wisdytech.mes.quality.config.QualityDeclarations.HOLD_RELEASE;

/**
 * 冻结单接口（2026-11-26，质量第 1 批）。
 */
@RestController
@RequestMapping("/api/quality/holds")
class HoldController {

    private final HoldService service;

    HoldController(HoldService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + HOLD_READ + "')")
    PageResult<HoldView> search(@ParameterObject @ModelAttribute HoldSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + HOLD_READ + "')")
    HoldDetail get(@PathVariable long id) {
        return service.get(id);
    }

    /** 新建即生效 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + HOLD_CREATE + "')")
    HoldDetail create(@Valid @RequestBody CreateHold request) {
        return service.create(request);
    }

    @PostMapping("/{id}/release")
    @PreAuthorize("hasAuthority('" + HOLD_RELEASE + "')")
    HoldDetail release(@PathVariable long id, @Valid @RequestBody ReleaseRequest request) {
        return service.release(id, request);
    }

    /** "到这道工序前才拦截"可以选的工序（启用的） */
    @GetMapping("/operations")
    @PreAuthorize("hasAuthority('" + HOLD_READ + "')")
    List<OperationOption> operations() {
        return service.operationOptions();
    }

    /** 可以冻结的生产批次（已下达、生产中） */
    @GetMapping("/batches")
    @PreAuthorize("hasAuthority('" + HOLD_READ + "')")
    List<BatchOption> batches(@RequestParam(required = false) String keyword) {
        return service.batchOptions(keyword);
    }

    /** 按批次号找物料批次 */
    @GetMapping("/lots")
    @PreAuthorize("hasAuthority('" + HOLD_READ + "')")
    List<LotOption> lots(@RequestParam String lotNo) {
        return service.lotOptions(lotNo);
    }

    /** 按"设备 + 时间段"圈定时选设备 */
    @GetMapping("/equipment")
    @PreAuthorize("hasAuthority('" + HOLD_READ + "')")
    List<EquipmentOption> equipment(@RequestParam(required = false) String keyword) {
        return service.equipmentOptions(keyword);
    }
}
