package com.wisdytech.mes.masterdata.uom;

import com.wisdytech.mes.masterdata.uom.UomDtos.CreateUom;
import com.wisdytech.mes.masterdata.uom.UomDtos.UomOption;
import com.wisdytech.mes.masterdata.uom.UomDtos.UomView;
import com.wisdytech.mes.masterdata.uom.UomDtos.UpdateUom;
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

import static com.wisdytech.mes.masterdata.uom.UomPermissions.CREATE;
import static com.wisdytech.mes.masterdata.uom.UomPermissions.DELETE;
import static com.wisdytech.mes.masterdata.uom.UomPermissions.EDIT;
import static com.wisdytech.mes.masterdata.uom.UomPermissions.READ;

/**
 * 计量单位接口。这里只做参数接收和权限声明，业务规则都在 {@link UomService}。
 */
@RestController
@RequestMapping("/api/masterdata/uoms")
class UomController {

    private final UomService service;

    UomController(UomService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<UomView> list() {
        return service.list();
    }

    /** 可以选的单位（启用的）。维护物料的人也要选单位，所以有物料查看权限也能取。 */
    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('" + READ + "', 'masterdata.material.read')")
    List<UomOption> options() {
        return service.options();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    UomView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    UomView create(@Valid @RequestBody CreateUom request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    UomView update(@PathVariable long id, @Valid @RequestBody UpdateUom request) {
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
