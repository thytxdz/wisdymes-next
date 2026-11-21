package com.wisdytech.mes.masterdata.supplier;

import com.wisdytech.mes.masterdata.supplier.SupplierDtos.CreateSupplier;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.SupplierSearch;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.SupplierView;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.UpdateSupplier;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.SupplierOption;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.Dictionaries.Option;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.IdsRequest;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.masterdata.supplier.SupplierPermissions.CREATE;
import static com.wisdytech.mes.masterdata.supplier.SupplierPermissions.DELETE;
import static com.wisdytech.mes.masterdata.supplier.SupplierPermissions.EDIT;
import static com.wisdytech.mes.masterdata.supplier.SupplierPermissions.READ;

/**
 * 供应商接口。这里只做参数接收和权限声明，业务规则都在 {@link SupplierService}。
 */
@RestController
@RequestMapping("/api/masterdata/suppliers")
class SupplierController {

    private final SupplierService service;
    private final Dictionaries dictionaries;

    SupplierController(SupplierService service, Dictionaries dictionaries) {
        this.service = service;
        this.dictionaries = dictionaries;
    }

    /** 供应商类型（系统字典，名称客户可以改）。有供应商或物料查看权限就能取，不需要字典权限。 */
    @GetMapping("/types")
    @PreAuthorize("hasAnyAuthority('" + READ + "', 'masterdata.material.read')")
    List<Option> types() {
        return dictionaries.options(SupplierPermissions.SUPPLIER_TYPE);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    PageResult<SupplierView> search(@Valid @ParameterObject @ModelAttribute SupplierSearch search) {
        return service.search(search);
    }

    /** 选择用：启用的供应商，可以按类型筛选。维护物料的人也要选供应商，所以有物料查看权限也能取。 */
    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('" + READ + "', 'masterdata.material.read')")
    List<SupplierOption> options(@RequestParam(required = false) SupplierType type) {
        return service.options(type);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    SupplierView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    SupplierView create(@Valid @RequestBody CreateSupplier request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    SupplierView update(@PathVariable long id, @Valid @RequestBody UpdateSupplier request) {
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
