package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.CreateEquipmentModel;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.EquipmentModelView;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.ModelFormOptions;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.UpdateEquipmentModel;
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

import static com.wisdytech.mes.masterdata.equipment.EquipmentModelPermissions.CREATE;
import static com.wisdytech.mes.masterdata.equipment.EquipmentModelPermissions.DELETE;
import static com.wisdytech.mes.masterdata.equipment.EquipmentModelPermissions.EDIT;
import static com.wisdytech.mes.masterdata.equipment.EquipmentModelPermissions.READ;

/**
 * 设备型号接口。型号不多，列表一次全部返回，查询在浏览器里完成。
 */
@RestController
@RequestMapping("/api/masterdata/equipment-models")
class EquipmentModelController {

    private final EquipmentModelService service;

    EquipmentModelController(EquipmentModelService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<EquipmentModelView> list() {
        return service.list();
    }

    /** 弹窗里的选项：工序、设备厂家（供应商类型里有"设备"的） */
    @GetMapping("/form-options")
    @PreAuthorize("hasAnyAuthority('" + CREATE + "', '" + EDIT + "')")
    ModelFormOptions formOptions() {
        return service.formOptions();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    EquipmentModelView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    EquipmentModelView create(@Valid @RequestBody CreateEquipmentModel request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    EquipmentModelView update(@PathVariable long id, @Valid @RequestBody UpdateEquipmentModel request) {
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
}
