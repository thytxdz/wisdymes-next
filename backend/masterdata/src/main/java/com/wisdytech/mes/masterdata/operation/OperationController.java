package com.wisdytech.mes.masterdata.operation;

import com.wisdytech.mes.masterdata.operation.OperationDtos.CreateOperation;
import com.wisdytech.mes.masterdata.operation.OperationDtos.ImportResult;
import com.wisdytech.mes.masterdata.operation.OperationDtos.OperationOption;
import com.wisdytech.mes.masterdata.operation.OperationDtos.OperationView;
import com.wisdytech.mes.masterdata.operation.OperationDtos.UpdateOperation;
import com.wisdytech.mes.platform.data.IdsRequest;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.wisdytech.mes.masterdata.operation.OperationPermissions.CREATE;
import static com.wisdytech.mes.masterdata.operation.OperationPermissions.DELETE;
import static com.wisdytech.mes.masterdata.operation.OperationPermissions.EDIT;
import static com.wisdytech.mes.masterdata.operation.OperationPermissions.EXPORT;
import static com.wisdytech.mes.masterdata.operation.OperationPermissions.IMPORT;
import static com.wisdytech.mes.masterdata.operation.OperationPermissions.READ;

/**
 * 工序接口。这里只做参数接收和权限声明，业务规则都在 {@link OperationService}。
 */
@RestController
@RequestMapping("/api/masterdata/operations")
class OperationController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final OperationService service;
    private final OperationExcel excel;

    OperationController(OperationService service, OperationExcel excel) {
        this.service = service;
        this.excel = excel;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<OperationView> list() {
        return service.list();
    }

    /** 可以选的工序（启用的）。维护工厂结构的人给工位选工序，所以有工厂结构查看权限也能取。 */
    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('" + READ + "', 'masterdata.plant.read')")
    List<OperationOption> options() {
        return service.options();
    }

    /** 选工段用：有工序的新建或修改权限就能取，不要求工厂结构的查看权限。 */
    @GetMapping("/area-options")
    @PreAuthorize("hasAnyAuthority('" + CREATE + "', '" + EDIT + "')")
    List<OperationDtos.AreaOption> areaOptions() {
        return service.areaOptions();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    OperationView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    OperationView create(@Valid @RequestBody CreateOperation request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    OperationView update(@PathVariable long id, @Valid @RequestBody UpdateOperation request) {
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

    /** 导出全部工序（不含参数）。 */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('" + EXPORT + "')")
    ResponseEntity<byte[]> export() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.export(service.list(), out);
        return xlsx("operations.xlsx", out);
    }

    /** 导出全部工序的参数。 */
    @GetMapping("/params/export")
    @PreAuthorize("hasAuthority('" + EXPORT + "')")
    ResponseEntity<byte[]> exportParams() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.exportParams(service.listWithParams(), out);
        return xlsx("operation-params.xlsx", out);
    }

    @GetMapping("/import-template")
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ResponseEntity<byte[]> importTemplate() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.export(List.of(), out);
        return xlsx("operation-import-template.xlsx", out);
    }

    @GetMapping("/params/import-template")
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ResponseEntity<byte[]> paramImportTemplate() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.exportParams(List.of(), out);
        return xlsx("operation-param-import-template.xlsx", out);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ImportResult importFile(@RequestPart("file") MultipartFile file,
                            @RequestParam(defaultValue = "false") boolean activate) throws IOException {
        try (InputStream content = file.getInputStream()) {
            return excel.importFile(file.getOriginalFilename(), content, activate);
        }
    }

    /** 导入参数：工序要先存在。参数随工序保存，所以要有工序的修改权限。 */
    @PostMapping(value = "/params/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + IMPORT + "') and hasAuthority('" + EDIT + "')")
    ImportResult importParams(@RequestPart("file") MultipartFile file) throws IOException {
        try (InputStream content = file.getInputStream()) {
            return excel.importParams(file.getOriginalFilename(), content);
        }
    }

    private static ResponseEntity<byte[]> xlsx(String filename, ByteArrayOutputStream out) {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(out.toByteArray());
    }
}
