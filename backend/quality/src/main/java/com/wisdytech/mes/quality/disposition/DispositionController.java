package com.wisdytech.mes.quality.disposition;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.quality.disposition.DispositionDtos.CreateDisposition;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionDetail;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionSearch;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionView;
import com.wisdytech.mes.quality.disposition.DispositionDtos.ReworkTarget;
import com.wisdytech.mes.quality.disposition.DispositionDtos.UnitRow;
import com.wisdytech.mes.quality.disposition.DispositionDtos.UnitSearch;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldItemView;
import com.wisdytech.mes.quality.hold.HoldService;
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

import static com.wisdytech.mes.quality.config.QualityDeclarations.DISPOSITION_DISPOSE;
import static com.wisdytech.mes.quality.config.QualityDeclarations.DISPOSITION_READ;

/**
 * 不良品处置接口（2026-11-26，质量第 1 批）。
 */
@RestController
@RequestMapping("/api/quality/dispositions")
class DispositionController {

    private final DispositionService service;
    private final HoldService holds;

    DispositionController(DispositionService service, HoldService holds) {
        this.service = service;
        this.holds = holds;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + DISPOSITION_READ + "')")
    PageResult<DispositionView> search(@ParameterObject @ModelAttribute DispositionSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + DISPOSITION_READ + "')")
    DispositionDetail get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + DISPOSITION_DISPOSE + "')")
    DispositionDetail create(@Valid @RequestBody CreateDisposition request) {
        return service.create(request);
    }

    /** 待处置的在制品：出站 NG、等处置的 */
    @GetMapping("/pending-units")
    @PreAuthorize("hasAuthority('" + DISPOSITION_READ + "')")
    PageResult<UnitRow> pendingUnits(@ParameterObject @ModelAttribute UnitSearch search) {
        return service.pendingUnits(search);
    }

    /** 待处置的物料批次：冻结单里还冻着的物料批次 */
    @GetMapping("/pending-lots")
    @PreAuthorize("hasAuthority('" + DISPOSITION_READ + "')")
    List<HoldItemView> pendingLots() {
        return holds.heldLots();
    }

    /** 按条码查在制品（扫码、从冻结单带过来），带现在能用的处置方式 */
    @GetMapping("/units")
    @PreAuthorize("hasAuthority('" + DISPOSITION_READ + "')")
    List<UnitRow> units(@RequestParam List<String> codes) {
        return service.unitsByCodes(codes);
    }

    /** 返工可以回到的工序 */
    @GetMapping("/rework-targets")
    @PreAuthorize("hasAuthority('" + DISPOSITION_READ + "')")
    List<ReworkTarget> reworkTargets(@RequestParam String code) {
        return service.reworkTargets(code);
    }
}
