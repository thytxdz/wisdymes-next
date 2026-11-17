package com.wisdytech.mes.masterdata.material;

import com.wisdytech.mes.masterdata.material.MaterialDtos.CreateMaterial;
import com.wisdytech.mes.masterdata.material.MaterialDtos.ImportResult;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialSearch;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialView;
import com.wisdytech.mes.masterdata.material.MaterialDtos.UpdateMaterial;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.IdsRequest;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.wisdytech.mes.masterdata.material.MaterialPermissions.EXPORT;
import static com.wisdytech.mes.masterdata.material.MaterialPermissions.IMPORT;
import static com.wisdytech.mes.masterdata.material.MaterialPermissions.READ;
import static com.wisdytech.mes.masterdata.material.MaterialPermissions.CREATE;
import static com.wisdytech.mes.masterdata.material.MaterialPermissions.DELETE;
import static com.wisdytech.mes.masterdata.material.MaterialPermissions.EDIT;

/**
 * 物料管理接口。这里只做参数接收和权限声明，业务规则都在 {@link MaterialService}。
 */
@RestController
@RequestMapping("/api/masterdata/materials")
class MaterialController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final MaterialService service;
    private final MaterialExcel excel;

    MaterialController(MaterialService service, MaterialExcel excel) {
        this.service = service;
        this.excel = excel;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    PageResult<MaterialView> search(@Valid @ParameterObject @ModelAttribute MaterialSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    MaterialView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    MaterialView create(@Valid @RequestBody CreateMaterial request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    MaterialView update(@PathVariable long id, @Valid @RequestBody UpdateMaterial request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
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

    /** 按当前查询条件导出全部结果（不分页）。 */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('" + EXPORT + "')")
    ResponseEntity<byte[]> export(@Valid @ParameterObject @ModelAttribute MaterialSearch search) throws IOException {
        return xlsx("materials.xlsx", service.searchAll(search));
    }

    /** 导入模板：只有表头的空文件。 */
    @GetMapping("/import-template")
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ResponseEntity<byte[]> importTemplate() throws IOException {
        return xlsx("material-import-template.xlsx", List.of());
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ImportResult importFile(@RequestPart("file") MultipartFile file,
                            @RequestParam(defaultValue = "false") boolean activate) throws IOException {
        try (InputStream content = file.getInputStream()) {
            return excel.importFile(file.getOriginalFilename(), content, activate);
        }
    }

    private ResponseEntity<byte[]> xlsx(String filename, List<MaterialView> materials) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.export(materials, out);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(out.toByteArray());
    }
}
