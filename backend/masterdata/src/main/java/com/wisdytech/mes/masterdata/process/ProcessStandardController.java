package com.wisdytech.mes.masterdata.process;

import com.wisdytech.mes.masterdata.process.ProcessDtos.CopyVersion;
import com.wisdytech.mes.masterdata.process.ProcessDtos.CreateStandard;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessFormOptions;
import com.wisdytech.mes.masterdata.process.ProcessDtos.UpdateStandard;
import com.wisdytech.mes.masterdata.process.ProcessDtos.StandardView;
import com.wisdytech.mes.masterdata.route.ProductOperations.OperationGroup;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.masterdata.process.ProcessPermissions.STANDARD_CREATE;
import static com.wisdytech.mes.masterdata.process.ProcessPermissions.STANDARD_DELETE;
import static com.wisdytech.mes.masterdata.process.ProcessPermissions.STANDARD_EDIT;
import static com.wisdytech.mes.masterdata.process.ProcessPermissions.STANDARD_READ;

/**
 * 工艺标准接口。这里只做参数接收和权限声明，业务规则都在 {@link ProcessStandardService}。
 */
@RestController
@RequestMapping("/api/masterdata/process-standards")
class ProcessStandardController {

    private final ProcessStandardService service;

    ProcessStandardController(ProcessStandardService service) {
        this.service = service;
    }

    /** 一次全部返回，查询在浏览器里完成 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + STANDARD_READ + "')")
    List<StandardView> list() {
        return service.list();
    }

    @GetMapping("/form-options")
    @PreAuthorize("hasAuthority('" + STANDARD_READ + "')")
    ProcessFormOptions formOptions() {
        return service.formOptions();
    }

    /** 产出这个产品的工艺流程段里的工序，按流程分组 */
    @GetMapping("/operation-groups")
    @PreAuthorize("hasAuthority('" + STANDARD_READ + "')")
    List<OperationGroup> operationGroups(@RequestParam long materialId) {
        return service.operationGroups(materialId);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + STANDARD_READ + "')")
    StandardView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + STANDARD_CREATE + "')")
    StandardView create(@Valid @RequestBody CreateStandard request) {
        return service.create(request);
    }

    /** 只有草稿能改 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + STANDARD_EDIT + "')")
    StandardView update(@PathVariable long id, @Valid @RequestBody UpdateStandard request) {
        return service.update(id, request);
    }

    /** 复制为新版本（升版），可以复制给别的产品 */
    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + STANDARD_CREATE + "')")
    StandardView copy(@PathVariable long id, @Valid @RequestBody CopyVersion request) {
        return service.copy(id, request);
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + STANDARD_EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest request) {
        service.activate(request.ids());
    }

    @PostMapping("/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + STANDARD_EDIT + "')")
    void deactivate(@Valid @RequestBody IdsRequest request) {
        service.deactivate(request.ids());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + STANDARD_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}
