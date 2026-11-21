package com.wisdytech.mes.masterdata.plant;

import com.wisdytech.mes.masterdata.plant.PlantDtos.CreatePlantUnit;
import com.wisdytech.mes.masterdata.plant.PlantDtos.PlantUnitView;
import com.wisdytech.mes.masterdata.plant.PlantDtos.UpdatePlantUnit;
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

import static com.wisdytech.mes.masterdata.plant.PlantPermissions.CREATE;
import static com.wisdytech.mes.masterdata.plant.PlantPermissions.DELETE;
import static com.wisdytech.mes.masterdata.plant.PlantPermissions.EDIT;
import static com.wisdytech.mes.masterdata.plant.PlantPermissions.READ;

/**
 * 工厂结构接口（厂区、工段、产线、工位、车间）。这里只做参数接收和权限声明，业务规则都在 {@link PlantService}。
 */
@RestController
@RequestMapping("/api/masterdata/plant-units")
class PlantController {

    private final PlantService service;

    PlantController(PlantService service) {
        this.service = service;
    }

    /** 全部节点，平铺返回，前端按 parentId 拼成树。 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<PlantUnitView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    PlantUnitView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    PlantUnitView create(@Valid @RequestBody CreatePlantUnit request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    PlantUnitView update(@PathVariable long id, @Valid @RequestBody UpdatePlantUnit request) {
        return service.update(id, request);
    }

    /** 启用（草稿或停用 → 启用）。单条、批量都用这个接口。 */
    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest request) {
        service.activate(request.ids());
    }

    /** 停用（启用 → 停用）。 */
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
}
