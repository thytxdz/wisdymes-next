package com.wisdytech.mes.masterdata.envzone;

import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.AddStations;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.CoverageView;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.CreateEnvZone;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.EndCoverage;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.EnvZoneView;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.ChoiceView;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.UpdateEnvZone;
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

import static com.wisdytech.mes.masterdata.envzone.EnvZonePermissions.CREATE;
import static com.wisdytech.mes.masterdata.envzone.EnvZonePermissions.DELETE;
import static com.wisdytech.mes.masterdata.envzone.EnvZonePermissions.EDIT;
import static com.wisdytech.mes.masterdata.envzone.EnvZonePermissions.READ;

/**
 * 区域（环境区）接口。这里只做参数接收和权限声明，业务规则都在 {@link EnvZoneService}。
 */
@RestController
@RequestMapping("/api/masterdata/env-zones")
class EnvZoneController {

    private final EnvZoneService service;

    EnvZoneController(EnvZoneService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<EnvZoneView> list() {
        return service.list();
    }

    /** 可以选的厂区（启用的）。有区域查看权限就能取，不需要工厂结构的权限。 */
    @GetMapping("/sites")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<ChoiceView> sites() {
        return service.siteOptions();
    }

    /** 可以移入这个区域的工位（同一个厂区里启用的）。 */
    @GetMapping("/{id}/station-options")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<ChoiceView> stationOptions(@PathVariable long id) {
        return service.stationOptions(id);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    EnvZoneView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    EnvZoneView create(@Valid @RequestBody CreateEnvZone request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    EnvZoneView update(@PathVariable long id, @Valid @RequestBody UpdateEnvZone request) {
        return service.update(id, request);
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest request) {
        service.activate(request.ids());
    }

    @PostMapping("/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void deactivate(@Valid @RequestBody IdsRequest request) {
        service.deactivate(request.ids());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 区域覆盖过的工位（含历史）。 */
    @GetMapping("/{id}/stations")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<CoverageView> stations(@PathVariable long id) {
        return service.stations(id);
    }

    /** 把工位移入区域。 */
    @PostMapping("/{id}/stations")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    List<CoverageView> addStations(@PathVariable long id, @Valid @RequestBody AddStations request) {
        return service.addStations(id, request);
    }

    /** 工位移出区域（填结束时间）。 */
    @PostMapping("/{id}/stations/{coverageId}/end")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    List<CoverageView> endCoverage(@PathVariable long id, @PathVariable long coverageId,
                                   @RequestBody EndCoverage request) {
        return service.endCoverage(id, coverageId, request.validTo());
    }

    /** 删除录错的覆盖记录。 */
    @DeleteMapping("/{id}/stations/{coverageId}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    List<CoverageView> deleteCoverage(@PathVariable long id, @PathVariable long coverageId) {
        return service.deleteCoverage(id, coverageId);
    }
}
