package com.wisdytech.mes.platform.viewsetting;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 页面设置：每个用户自己的查询条件和表格列设置，互不影响。
 * <p>
 * 前端打开页面时取回设置，没有保存过就用页面代码里的默认样子。需要全员调整默认样子时，直接改页面代码。
 * 设置的内容由前端定义，后端只负责按用户保存，不解析内容。
 */
@RestController
@RequestMapping("/api/platform/view-settings/{viewKey}")
class ViewSettingController {

    private static final String VIEW_KEY = "^[a-z0-9._-]{1,128}$";
    /** 一个页面的设置不应超过这个大小，防止误存大量数据。 */
    private static final int MAX_JSON_LENGTH = 64 * 1024;

    private final ViewSettingMapper mapper;
    private final JsonMapper json;

    ViewSettingController(ViewSettingMapper mapper, JsonMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    /** 当前用户在这个页面的设置；没有保存过时返回空对象。 */
    @GetMapping
    Map<String, Object> get(@PathVariable @Pattern(regexp = VIEW_KEY) String viewKey) {
        ViewSetting setting = mapper.selectOne(mine(viewKey));
        return setting == null ? Map.of() : setting.getSettings();
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@PathVariable @Pattern(regexp = VIEW_KEY) String viewKey, @RequestBody Map<String, Object> settings) {
        String text = json.writeValueAsString(settings);
        if (text.length() > MAX_JSON_LENGTH) {
            throw new BusinessException("platform.viewSetting.tooLarge");
        }
        ViewSetting setting = new ViewSetting();
        setting.setViewKey(viewKey);
        setting.setUsername(CurrentUser.username());
        setting.setUpdatedBy(CurrentUser.username());
        setting.setUpdatedAt(OffsetDateTime.now());
        mapper.upsert(setting, text);
    }

    /** 恢复默认：删掉自己的设置，回到页面代码里的默认样子。 */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@PathVariable @Pattern(regexp = VIEW_KEY) String viewKey) {
        mapper.delete(mine(viewKey));
    }

    private static LambdaQueryWrapper<ViewSetting> mine(String viewKey) {
        return Wrappers.<ViewSetting>lambdaQuery()
                .eq(ViewSetting::getViewKey, viewKey)
                .eq(ViewSetting::getUsername, CurrentUser.username());
    }
}
