package com.wisdytech.mes.platform.sysconfig;

import com.wisdytech.mes.platform.sysconfig.ConfigDtos.ConfigGroupView;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.ResetConfig;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.UpdateConfig;
import jakarta.validation.Valid;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 系统配置接口。每组配置的权限不同（由声明它的模块决定），在 {@link ConfigService} 里检查。
 */
@RestController
@RequestMapping("/api/platform/config")
class ConfigController {

    private final ConfigService service;

    ConfigController(ConfigService service) {
        this.service = service;
    }

    /**
     * 当前用户能查看的配置组。
     *
     * @param standalone 为真时返回有独立页面的组（例如登录与安全设置），否则返回"系统配置"页面上的组
     */
    @GetMapping
    List<ConfigGroupView> list(@RequestParam(defaultValue = "false") boolean standalone) {
        return service.list(standalone, LocaleContextHolder.getLocale());
    }

    @GetMapping("/{groupCode}")
    ConfigGroupView get(@PathVariable String groupCode) {
        return service.get(groupCode, LocaleContextHolder.getLocale());
    }

    /** 保存改动的配置项，返回保存后的整组配置。 */
    @PutMapping("/{groupCode}")
    ConfigGroupView update(@PathVariable String groupCode, @Valid @RequestBody UpdateConfig request) {
        return service.update(groupCode, request.items(), LocaleContextHolder.getLocale());
    }

    /** 恢复默认值。 */
    @PostMapping("/{groupCode}/reset")
    ConfigGroupView reset(@PathVariable String groupCode, @Valid @RequestBody ResetConfig request) {
        return service.reset(groupCode, request.keys(), LocaleContextHolder.getLocale());
    }
}
