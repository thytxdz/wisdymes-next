package com.wisdytech.mes.production.activation;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.IdsRequest;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivateRequest;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationSearch;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationCandidateSearch;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationCandidate;
import com.wisdytech.mes.production.activation.ActivationDtos.EquipmentActivationView;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationOptions;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationHistorySearch;
import com.wisdytech.mes.production.activation.ActivationDtos.ActivationHistoryView;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.production.activation.ProductionDeclarations.ACTIVATION_ACTIVATE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.ACTIVATION_READ;

/**
 * 设备激活批次接口（2026-11-25）。
 */
@RestController
@RequestMapping("/api/production/activations")
class ActivationController {

    private final ActivationService service;

    ActivationController(ActivationService service) {
        this.service = service;
    }

    /** 启用的设备和它当前的激活 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + ACTIVATION_READ + "')")
    PageResult<EquipmentActivationView> search(@ParameterObject @ModelAttribute ActivationSearch search) {
        return service.search(search);
    }

    @GetMapping("/options")
    @PreAuthorize("hasAuthority('" + ACTIVATION_READ + "')")
    ActivationOptions options() {
        return service.options();
    }

    /** 选中的设备都能激活的批次 */
    @GetMapping("/candidates")
    @PreAuthorize("hasAuthority('" + ACTIVATION_ACTIVATE + "')")
    List<ActivationCandidate> candidates(@ParameterObject @ModelAttribute ActivationCandidateSearch search) {
        return service.candidates(search);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + ACTIVATION_ACTIVATE + "')")
    List<EquipmentActivationView> activate(@Valid @RequestBody ActivateRequest request) {
        return service.activate(request);
    }

    /** 取消激活（请求体是激活记录的 ID） */
    @PostMapping("/cancel")
    @PreAuthorize("hasAuthority('" + ACTIVATION_ACTIVATE + "')")
    void cancel(@Valid @RequestBody IdsRequest request) {
        service.cancel(request.ids());
    }

    @GetMapping("/history")
    @PreAuthorize("hasAuthority('" + ACTIVATION_READ + "')")
    PageResult<ActivationHistoryView> history(@ParameterObject @ModelAttribute ActivationHistorySearch search) {
        return service.history(search);
    }
}
