package com.wisdytech.mes.masterdata.route;

import com.wisdytech.mes.masterdata.route.RouteDtos.CopyRoute;
import com.wisdytech.mes.masterdata.route.RouteDtos.CreateRoute;
import com.wisdytech.mes.masterdata.route.RouteDtos.FormOptions;
import com.wisdytech.mes.masterdata.route.RouteDtos.RouteView;
import com.wisdytech.mes.masterdata.route.RouteDtos.UpdateRoute;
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

import static com.wisdytech.mes.masterdata.route.RoutePermissions.CREATE;
import static com.wisdytech.mes.masterdata.route.RoutePermissions.DELETE;
import static com.wisdytech.mes.masterdata.route.RoutePermissions.EDIT;
import static com.wisdytech.mes.masterdata.route.RoutePermissions.READ;

/**
 * 工艺流程接口。这里只做参数接收和权限声明，业务规则都在 {@link RouteService}。
 */
@RestController
@RequestMapping("/api/masterdata/routes")
class RouteController {

    private final RouteService service;

    RouteController(RouteService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<RouteView> list() {
        return service.list();
    }

    /** 编辑页面要选的产品、工序、产线。查看权限也能取（只读查看时要显示工序名称和产线）。 */
    @GetMapping("/form-options")
    @PreAuthorize("hasAuthority('" + READ + "')")
    FormOptions formOptions() {
        return service.formOptions();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    RouteView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    RouteView create(@Valid @RequestBody CreateRoute request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    RouteView update(@PathVariable long id, @Valid @RequestBody UpdateRoute request) {
        return service.update(id, request);
    }

    /** 复制为新版本（草稿）。 */
    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    RouteView copy(@PathVariable long id, @Valid @RequestBody CopyRoute request) {
        return service.copy(id, request);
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
