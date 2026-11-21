package com.wisdytech.mes.masterdata.customer;

import com.wisdytech.mes.masterdata.customer.CustomerDtos.CreateCustomer;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.CustomerSearch;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.CustomerView;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.UpdateCustomer;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;


import static com.wisdytech.mes.masterdata.customer.CustomerPermissions.CREATE;
import static com.wisdytech.mes.masterdata.customer.CustomerPermissions.DELETE;
import static com.wisdytech.mes.masterdata.customer.CustomerPermissions.EDIT;
import static com.wisdytech.mes.masterdata.customer.CustomerPermissions.READ;

/**
 * 客户接口。这里只做参数接收和权限声明，业务规则都在 {@link CustomerService}。
 */
@RestController
@RequestMapping("/api/masterdata/customers")
class CustomerController {

    private final CustomerService service;

    CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    PageResult<CustomerView> search(@Valid @ParameterObject @ModelAttribute CustomerSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    CustomerView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    CustomerView create(@Valid @RequestBody CreateCustomer request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    CustomerView update(@PathVariable long id, @Valid @RequestBody UpdateCustomer request) {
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
