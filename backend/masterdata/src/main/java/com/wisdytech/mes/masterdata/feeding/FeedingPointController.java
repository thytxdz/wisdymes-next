package com.wisdytech.mes.masterdata.feeding;

import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.CreatePublicPoint;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.FeedingPointView;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.FormOptions;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.SaveTemplates;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.TemplateView;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.UpdatePublicPoint;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.data.IdsRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.masterdata.feeding.FeedingPointPermissions.CREATE;
import static com.wisdytech.mes.masterdata.feeding.FeedingPointPermissions.DELETE;
import static com.wisdytech.mes.masterdata.feeding.FeedingPointPermissions.EDIT;
import static com.wisdytech.mes.masterdata.feeding.FeedingPointPermissions.READ;

/**
 * 上料点接口：全部上料点（设备上料点按型号模板自动带出）、公共上料点的维护、设备型号的上料点模板。
 */
@RestController
@RequestMapping("/api/masterdata/feeding-points")
class FeedingPointController {

    private final FeedingPointService service;

    FeedingPointController(FeedingPointService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<FeedingPointView> list() {
        return service.list();
    }

    /** 选项：型号、设备、工序、产线、物料、物料组 */
    @GetMapping("/form-options")
    @PreAuthorize("hasAuthority('" + READ + "')")
    FormOptions formOptions() {
        return service.formOptions();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    FeedingPointView createPublic(@Valid @RequestBody CreatePublicPoint request) {
        return service.createPublic(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    FeedingPointView updatePublic(@PathVariable long id, @Valid @RequestBody UpdatePublicPoint request) {
        return service.updatePublic(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DELETE + "')")
    void deletePublic(@PathVariable long id) {
        service.deletePublic(id);
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest request) {
        service.changeStatus(request.ids(), DataStatus.ACTIVE);
    }

    @PostMapping("/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void deactivate(@Valid @RequestBody IdsRequest request) {
        service.changeStatus(request.ids(), DataStatus.INACTIVE);
    }

    /** 设备型号的上料点模板 */
    @GetMapping("/templates/{modelId}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<TemplateView> templates(@PathVariable long modelId) {
        return service.templates(modelId);
    }

    @PutMapping("/templates/{modelId}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    List<TemplateView> saveTemplates(@PathVariable long modelId, @Valid @RequestBody SaveTemplates request) {
        return service.saveTemplates(modelId, request.templates());
    }
}
