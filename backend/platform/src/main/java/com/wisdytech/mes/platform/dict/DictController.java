package com.wisdytech.mes.platform.dict;

import com.wisdytech.mes.platform.Dictionaries.Option;
import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.data.IdsRequest;
import com.wisdytech.mes.platform.dict.DictDtos.BusinessValueView;
import com.wisdytech.mes.platform.dict.DictDtos.CreateBusinessValue;
import com.wisdytech.mes.platform.dict.DictDtos.DictView;
import com.wisdytech.mes.platform.dict.DictDtos.SaveSystemLabels;
import com.wisdytech.mes.platform.dict.DictDtos.SystemValueView;
import com.wisdytech.mes.platform.dict.DictDtos.UpdateBusinessValue;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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
import java.util.Map;

/**
 * 字典配置接口。每个字典的权限按它所属的模块（{@code <模块>.dict.read/edit}），在 {@link DictService} 里检查。
 * 读取显示名称和下拉选项不需要权限（所有页面都要用）。
 */
@RestController
@RequestMapping("/api/platform/dicts")
class DictController {

    private final DictService service;

    DictController(DictService service) {
        this.service = service;
    }

    /** 当前用户能查看的字典。 */
    @GetMapping
    List<DictView> list(@RequestParam Dictionary.Kind kind) {
        return service.list(kind);
    }

    /** 所有字典在当前语言下的显示名称：{字典: {值: 名称}}。 */
    @GetMapping("/labels")
    Map<String, Map<String, String>> labels() {
        return service.allLabels();
    }

    /** 可以选择的值（下拉框用）：系统字典全部值、业务字典启用的值。 */
    @GetMapping("/{code}/options")
    List<Option> options(@PathVariable String code) {
        return service.options(code);
    }

    @GetMapping("/{code}/system-values")
    List<SystemValueView> systemValues(@PathVariable String code) {
        return service.systemValues(code);
    }

    @PutMapping("/{code}/system-values")
    List<SystemValueView> saveSystemLabels(@PathVariable String code, @Valid @RequestBody SaveSystemLabels request) {
        return service.saveSystemLabels(code, request.rows());
    }

    @GetMapping("/{code}/values")
    List<BusinessValueView> values(@PathVariable String code) {
        return service.listBusinessValues(code);
    }

    @PostMapping("/{code}/values")
    @ResponseStatus(HttpStatus.CREATED)
    BusinessValueView create(@PathVariable String code, @Valid @RequestBody CreateBusinessValue request) {
        return service.create(code, request);
    }

    @PutMapping("/{code}/values/{id}")
    BusinessValueView update(@PathVariable String code, @PathVariable long id,
                             @Valid @RequestBody UpdateBusinessValue request) {
        return service.update(code, id, request);
    }

    @DeleteMapping("/{code}/values/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String code, @PathVariable long id) {
        service.delete(code, id);
    }

    @PostMapping("/{code}/values/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void activate(@PathVariable String code, @Valid @RequestBody IdsRequest request) {
        service.activate(code, request.ids());
    }

    @PostMapping("/{code}/values/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@PathVariable String code, @Valid @RequestBody IdsRequest request) {
        service.deactivate(code, request.ids());
    }
}
