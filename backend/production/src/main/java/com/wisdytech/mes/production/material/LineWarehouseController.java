package com.wisdytech.mes.production.material;

import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.inventory.Warehouses;
import com.wisdytech.mes.inventory.Warehouses.WarehouseInput;
import com.wisdytech.mes.inventory.Warehouses.WarehouseView;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.PlantDirectory;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.data.IdsRequest;
import com.wisdytech.mes.production.material.MaterialDtos.LineRef;
import com.wisdytech.mes.production.material.MaterialDtos.LineWarehouseOptions;
import com.wisdytech.mes.production.material.MaterialDtos.OperationRef;
import com.wisdytech.mes.production.material.MaterialDtos.SaveLineWarehouse;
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

import static com.wisdytech.mes.production.activation.ProductionDeclarations.LINE_WAREHOUSE_CREATE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.LINE_WAREHOUSE_DELETE;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.LINE_WAREHOUSE_EDIT;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.LINE_WAREHOUSE_READ;

/**
 * 线边库维护（2026-11-26）：数据在库存核心（仓库类型 LINE_SIDE），页面和权限在生产管理。
 */
@RestController
@RequestMapping("/api/production/line-warehouses")
class LineWarehouseController {

    private final Warehouses warehouses;
    private final PlantDirectory plants;
    private final OperationCatalog operations;

    LineWarehouseController(Warehouses warehouses, PlantDirectory plants, OperationCatalog operations) {
        this.warehouses = warehouses;
        this.plants = plants;
        this.operations = operations;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_READ + "')")
    List<WarehouseView> list() {
        return warehouses.list(WarehouseKind.LINE_SIDE);
    }

    /** 选项：启用的产线和工序 */
    @GetMapping("/options")
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_READ + "')")
    LineWarehouseOptions options() {
        return new LineWarehouseOptions(
                plants.lines().stream().filter(l -> l.status().isReferenceable())
                        .map(l -> new LineRef(l.id(), l.code(), l.name())).toList(),
                operations.refs().stream().filter(o -> o.status().isReferenceable())
                        .map(o -> new OperationRef(o.id(), o.code(), o.names())).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_CREATE + "')")
    WarehouseView create(@Valid @RequestBody SaveLineWarehouse r) {
        return warehouses.create(WarehouseKind.LINE_SIDE, input(r), r.activate());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_EDIT + "')")
    WarehouseView update(@PathVariable long id, @Valid @RequestBody SaveLineWarehouse r) {
        lineSide(id);
        if (r.version() == null) {
            throw BusinessException.staleVersion();
        }
        return warehouses.update(id, input(r), r.version());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_DELETE + "')")
    void delete(@PathVariable long id) {
        lineSide(id);
        warehouses.delete(id);
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest r) {
        r.ids().forEach(this::lineSide);
        warehouses.changeStatus(r.ids(), DataStatus.ACTIVE);
    }

    @PostMapping("/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + LINE_WAREHOUSE_EDIT + "')")
    void deactivate(@Valid @RequestBody IdsRequest r) {
        r.ids().forEach(this::lineSide);
        warehouses.changeStatus(r.ids(), DataStatus.INACTIVE);
    }

    /** 这个页面只能改线边库 */
    private void lineSide(long id) {
        WarehouseView w = warehouses.find(id).orElseThrow(
                () -> BusinessException.notFound("inventory.warehouse.notFound", String.valueOf(id)));
        if (w.kind() != WarehouseKind.LINE_SIDE) {
            throw BusinessException.notFound("inventory.warehouse.notFound", String.valueOf(id));
        }
    }

    private static WarehouseInput input(SaveLineWarehouse r) {
        return new WarehouseInput(r.code(), r.name(), r.lineIds(), r.operationIds(), r.remark());
    }
}
