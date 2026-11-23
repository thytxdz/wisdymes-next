package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.AssetLogView;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.BatchUpdateEquipment;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.ChangeAssetStatus;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.CreateEquipment;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.EquipmentFormOptions;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.EquipmentView;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.ImportResult;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.UpdateEquipment;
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

import static com.wisdytech.mes.masterdata.equipment.EquipmentPermissions.CREATE;
import static com.wisdytech.mes.masterdata.equipment.EquipmentPermissions.DELETE;
import static com.wisdytech.mes.masterdata.equipment.EquipmentPermissions.EDIT;
import static com.wisdytech.mes.masterdata.equipment.EquipmentPermissions.EXPORT;
import static com.wisdytech.mes.masterdata.equipment.EquipmentPermissions.IMPORT;
import static com.wisdytech.mes.masterdata.equipment.EquipmentPermissions.READ;

/**
 * 设备台账接口。设备一次全部返回，查询在浏览器里完成（一个工厂几百到几千台）。
 */
@RestController
@RequestMapping("/api/masterdata/equipment")
class EquipmentController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final EquipmentService service;
    private final EquipmentExcel excel;

    EquipmentController(EquipmentService service, EquipmentExcel excel) {
        this.service = service;
        this.excel = excel;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<EquipmentView> list() {
        return service.list();
    }

    @GetMapping("/form-options")
    @PreAuthorize("hasAnyAuthority('" + CREATE + "', '" + EDIT + "')")
    EquipmentFormOptions formOptions() {
        return service.formOptions();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    EquipmentView get(@PathVariable long id) {
        return service.get(id);
    }

    /** 资产状态的变化记录（最新的在前） */
    @GetMapping("/{id}/asset-logs")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<AssetLogView> assetLogs(@PathVariable long id) {
        return service.assetLogs(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    EquipmentView create(@Valid @RequestBody CreateEquipment request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    EquipmentView update(@PathVariable long id, @Valid @RequestBody UpdateEquipment request) {
        return service.update(id, request);
    }

    /** 手动改资产状态（会记一条变化记录） */
    @PostMapping("/{id}/asset-status")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    EquipmentView changeAssetStatus(@PathVariable long id, @Valid @RequestBody ChangeAssetStatus request) {
        return service.changeAssetStatus(id, request);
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

    /** 批量修改：只改选中的字段，有一台不满足规则就整批不改 */
    @PostMapping("/batch-update")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void batchUpdate(@Valid @RequestBody BatchUpdateEquipment request) {
        service.batchUpdate(request);
    }

    /** 导出全部设备；文件的列和导入模板一样，改完可以直接导回来 */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('" + EXPORT + "')")
    ResponseEntity<byte[]> export() throws IOException {
        return xlsx("equipment.xlsx", service.list());
    }

    /** 导入模板：只有表头的空文件 */
    @GetMapping("/import-template")
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ResponseEntity<byte[]> importTemplate() throws IOException {
        return xlsx("equipment-import-template.xlsx", List.of());
    }

    /** 按设备编码导入：已有的更新（空单元格不改），没有的新增 */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    ImportResult importFile(@RequestPart("file") MultipartFile file,
                            @RequestParam(defaultValue = "false") boolean activate) throws IOException {
        try (InputStream content = file.getInputStream()) {
            return excel.importFile(file.getOriginalFilename(), content, activate);
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    private ResponseEntity<byte[]> xlsx(String filename, List<EquipmentView> rows) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.export(rows, out);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(out.toByteArray());
    }
}
