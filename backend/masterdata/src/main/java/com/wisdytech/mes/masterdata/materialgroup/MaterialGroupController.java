package com.wisdytech.mes.masterdata.materialgroup;

import com.wisdytech.mes.masterdata.materialgroup.MaterialGroupDtos.CreateMaterialGroup;
import com.wisdytech.mes.masterdata.materialgroup.MaterialGroupDtos.MaterialGroupView;
import com.wisdytech.mes.masterdata.materialgroup.MaterialGroupDtos.UpdateMaterialGroup;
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

import static com.wisdytech.mes.masterdata.materialgroup.MaterialGroupPermissions.CREATE;
import static com.wisdytech.mes.masterdata.materialgroup.MaterialGroupPermissions.DELETE;
import static com.wisdytech.mes.masterdata.materialgroup.MaterialGroupPermissions.EDIT;
import static com.wisdytech.mes.masterdata.materialgroup.MaterialGroupPermissions.READ;

/**
 * 物料组接口。这里只做参数接收和权限声明，业务规则都在 {@link MaterialGroupService}。
 */
@RestController
@RequestMapping("/api/masterdata/material-groups")
class MaterialGroupController {

    private final MaterialGroupService service;

    MaterialGroupController(MaterialGroupService service) {
        this.service = service;
    }

    /** 全部物料组，平铺返回，前端按 parentId 拼成树。维护物料的人也要选物料组，所以有物料查看权限也能取。 */
    @GetMapping
    @PreAuthorize("hasAnyAuthority('" + READ + "', 'masterdata.material.read')")
    List<MaterialGroupView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    MaterialGroupView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    MaterialGroupView create(@Valid @RequestBody CreateMaterialGroup request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    MaterialGroupView update(@PathVariable long id, @Valid @RequestBody UpdateMaterialGroup request) {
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
