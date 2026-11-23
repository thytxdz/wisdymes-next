package com.wisdytech.mes.masterdata.bom;

import com.wisdytech.mes.masterdata.bom.BomDtos.BomView;
import com.wisdytech.mes.masterdata.bom.BomDtos.ChangeView;
import com.wisdytech.mes.masterdata.bom.BomDtos.CopyBom;
import com.wisdytech.mes.masterdata.bom.BomDtos.CreateBom;
import com.wisdytech.mes.masterdata.bom.BomDtos.FormOptions;
import com.wisdytech.mes.masterdata.route.ProductOperations.OperationGroup;
import com.wisdytech.mes.masterdata.bom.BomDtos.TreeNode;
import com.wisdytech.mes.masterdata.bom.BomDtos.UpdateBom;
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

import static com.wisdytech.mes.masterdata.bom.BomPermissions.CREATE;
import static com.wisdytech.mes.masterdata.bom.BomPermissions.DELETE;
import static com.wisdytech.mes.masterdata.bom.BomPermissions.EDIT;
import static com.wisdytech.mes.masterdata.bom.BomPermissions.READ;

/**
 * BOM 接口。这里只做参数接收和权限声明，业务规则都在 {@link BomService}。
 */
@RestController
@RequestMapping("/api/masterdata/boms")
class BomController {

    private final BomService service;

    BomController(BomService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<BomView> list() {
        return service.list();
    }

    /** 编辑页面要选的物料、工序、单位。查看权限也能取（只读查看时要显示名称）。 */
    @GetMapping("/form-options")
    @PreAuthorize("hasAuthority('" + READ + "')")
    FormOptions formOptions() {
        return service.formOptions();
    }

    /** BOM 行的工序下拉：产出这个产品的工艺流程段里的工序，按流程分组。 */
    @GetMapping("/operation-groups")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<OperationGroup> operationGroups(@RequestParam long materialId) {
        return service.operationGroups(materialId);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    BomView get(@PathVariable long id) {
        return service.get(id);
    }

    /** 多层展开（只读）。 */
    @GetMapping("/{id}/tree")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<TreeNode> tree(@PathVariable long id) {
        return service.tree(id);
    }

    /** 变更记录，最新的在前。 */
    @GetMapping("/{id}/changes")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<ChangeView> changes(@PathVariable long id) {
        return service.changes(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    BomView create(@Valid @RequestBody CreateBom request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    BomView update(@PathVariable long id, @Valid @RequestBody UpdateBom request) {
        return service.update(id, request);
    }

    /** 复制为新版本（草稿）。 */
    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    BomView copy(@PathVariable long id, @Valid @RequestBody CopyBom request) {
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
