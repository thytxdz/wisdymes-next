package com.wisdytech.mes.platform.site;

import com.wisdytech.mes.platform.site.SiteDtos.SiteView;
import com.wisdytech.mes.platform.site.SiteDtos.UpdateSite;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.wisdytech.mes.platform.site.SitePermissions.EDIT;

/**
 * 工厂信息接口。只有查看和修改：工厂信息只有一条，安装时已经创建。
 */
@RestController
@RequestMapping("/api/platform/site")
class SiteController {

    private final SiteService service;

    SiteController(SiteService service) {
        this.service = service;
    }

    /** 所有登录用户都可以查看。 */
    @GetMapping
    SiteView get() {
        return service.get();
    }

    @PutMapping
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    SiteView update(@Valid @RequestBody UpdateSite request) {
        return service.update(request);
    }
}
