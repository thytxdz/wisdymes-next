package com.wisdytech.mes.platform.org;

import com.wisdytech.mes.platform.org.OrgUnitDtos.CreateOrgUnit;
import com.wisdytech.mes.platform.org.OrgUnitDtos.OrgUnitView;
import com.wisdytech.mes.platform.org.OrgUnitDtos.UpdateOrgUnit;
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

import static com.wisdytech.mes.platform.org.OrgUnitPermissions.READ;
import static com.wisdytech.mes.platform.org.OrgUnitPermissions.CREATE;
import static com.wisdytech.mes.platform.org.OrgUnitPermissions.DELETE;
import static com.wisdytech.mes.platform.org.OrgUnitPermissions.EDIT;

/**
 * 组织架构接口。这里只做参数接收和权限声明，业务规则都在 {@link OrgUnitService}。
 */
@RestController
@RequestMapping("/api/platform/org-units")
class OrgUnitController {

    private final OrgUnitService service;

    OrgUnitController(OrgUnitService service) {
        this.service = service;
    }

    /** 全部组织，平铺返回，前端按 parentId 拼成树。 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<OrgUnitView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    OrgUnitView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    OrgUnitView create(@Valid @RequestBody CreateOrgUnit request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    OrgUnitView update(@PathVariable long id, @Valid @RequestBody UpdateOrgUnit request) {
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
