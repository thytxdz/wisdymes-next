package com.wisdytech.mes.platform.menu;

import com.wisdytech.mes.platform.PermissionGroup;
import com.wisdytech.mes.platform.menu.MenuDtos.MenuOverrideFile;
import com.wisdytech.mes.platform.menu.MenuDtos.MenuOverrideRow;
import com.wisdytech.mes.platform.menu.MenuDtos.MenuOverrideView;
import com.wisdytech.mes.platform.menu.MenuDtos.ResetMenuOverrides;
import com.wisdytech.mes.platform.menu.MenuDtos.SaveMenuOverrides;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 菜单定制接口。读取不需要权限（每个用户的菜单都要按定制显示），修改、导出、导入要有对应权限。
 */
@RestController
@RequestMapping("/api/platform/menu-overrides")
class MenuOverrideController {

    static final String GROUP = "platform.menu";
    static final String EDIT = GROUP + ".edit";
    static final String EXPORT = GROUP + ".export";
    static final String IMPORT = GROUP + ".import";

    private final MenuOverrideService service;

    MenuOverrideController(MenuOverrideService service) {
        this.service = service;
    }

    @GetMapping
    List<MenuOverrideView> list() {
        return service.list();
    }

    @PutMapping
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    List<MenuOverrideView> save(@Valid @RequestBody SaveMenuOverrides request) {
        return service.save(request.rows());
    }

    @PostMapping("/reset")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    List<MenuOverrideView> reset(@Valid @RequestBody ResetMenuOverrides request) {
        return service.reset(request.keys());
    }

    /** 导出成 JSON 文件，可以导入到另一套系统（例如测试环境配好后导入正式环境）。 */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('" + EXPORT + "')")
    ResponseEntity<MenuOverrideFile> export() {
        List<MenuOverrideRow> rows = service.list().stream().map(v -> new MenuOverrideRow(v.menuKey(), v.titles(),
                v.hidden(), v.sortOrder(), v.parentKey(), null)).toList();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("menu-customization.json", StandardCharsets.UTF_8).build().toString())
                .body(new MenuOverrideFile(1, rows));
    }

    /** 导入：用文件里的定制整体替换现在的。 */
    @PostMapping("/import")
    @PreAuthorize("hasAuthority('" + IMPORT + "')")
    List<MenuOverrideView> importFile(@Valid @RequestBody MenuOverrideFile file) {
        return service.replaceAll(file.rows());
    }

    @Configuration(proxyBeanMethods = false)
    static class Permissions {
        @Bean
        PermissionGroup menuPermissionGroup() {
            return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.EDIT,
                    PermissionGroup.EXPORT, PermissionGroup.IMPORT));
        }
    }
}
