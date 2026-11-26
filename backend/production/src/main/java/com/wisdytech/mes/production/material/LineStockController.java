package com.wisdytech.mes.production.material;

import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.StockQueries.MovementRow;
import com.wisdytech.mes.inventory.StockQueries.StockRow;
import com.wisdytech.mes.inventory.StockQueries.StockSearch;
import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.production.material.MaterialDtos.ImportResult;
import com.wisdytech.mes.production.material.MaterialDtos.StockImportRequest;
import com.wisdytech.mes.production.material.MaterialDtos.WarehouseOption;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.production.activation.ProductionDeclarations.LINE_STOCK_IMPORT;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.LINE_STOCK_READ;

/**
 * 线边库存（2026-11-26）：查询（只看线边库）、批次流水、期初导入。
 */
@RestController
@RequestMapping("/api/production/line-stock")
class LineStockController {

    private final StockQueries stock;
    private final LineStockService service;
    private final MaterialRequestService requests;

    LineStockController(StockQueries stock, LineStockService service, MaterialRequestService requests) {
        this.stock = stock;
        this.service = service;
        this.requests = requests;
    }

    /**
     * @param keyword     批次号、供应商批次、物料编码或名称
     * @param includeZero 是否包括结存为 0 的
     */
    @GetMapping
    @PreAuthorize("hasAuthority('" + LINE_STOCK_READ + "')")
    PageResult<StockRow> search(@RequestParam(required = false) Long warehouseId,
                                @RequestParam(required = false) String keyword,
                                @RequestParam(required = false) Boolean includeZero,
                                @RequestParam(required = false) Integer page,
                                @RequestParam(required = false) Integer size) {
        return stock.search(new StockSearch(WarehouseKind.LINE_SIDE, warehouseId, keyword, includeZero, page, size));
    }

    /** 启用的线边库（查询条件用） */
    @GetMapping("/warehouses")
    @PreAuthorize("hasAuthority('" + LINE_STOCK_READ + "')")
    List<WarehouseOption> warehouses() {
        return requests.warehouseOptions();
    }

    /** 一个批次的流水（新的在前） */
    @GetMapping("/movements")
    @PreAuthorize("hasAuthority('" + LINE_STOCK_READ + "')")
    List<MovementRow> movements(@RequestParam long lotId, @RequestParam(required = false) Long warehouseId) {
        return stock.movements(lotId, warehouseId);
    }

    @PostMapping("/import")
    @PreAuthorize("hasAuthority('" + LINE_STOCK_IMPORT + "')")
    ImportResult importRows(@Valid @RequestBody StockImportRequest request) {
        return service.importRows(request.rows());
    }
}
