package com.wisdytech.mes.platform.coderule;

import com.wisdytech.mes.platform.coderule.CodeRuleDtos.CodeRuleView;
import com.wisdytech.mes.platform.coderule.CodeRuleDtos.PreviewRequest;
import com.wisdytech.mes.platform.coderule.CodeRuleDtos.PreviewResult;
import com.wisdytech.mes.platform.coderule.CodeRuleDtos.SaveCodeFormat;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 编码规则接口。每条规则的权限按它所属的模块（{@code <模块>.codeRule.read/edit}），在 {@link CodeRuleService} 里检查。
 */
@RestController
@RequestMapping("/api/platform/code-rules")
class CodeRuleController {

    private final CodeRuleService service;

    CodeRuleController(CodeRuleService service) {
        this.service = service;
    }

    @GetMapping
    List<CodeRuleView> list() {
        return service.list();
    }

    @GetMapping("/{code}")
    CodeRuleView get(@PathVariable String code) {
        return service.get(code);
    }

    @PutMapping("/{code}")
    CodeRuleView save(@PathVariable String code, @Valid @RequestBody SaveCodeFormat request) {
        return service.save(code, request.format(), request.version());
    }

    @PostMapping("/{code}/reset")
    CodeRuleView reset(@PathVariable String code) {
        return service.reset(code);
    }

    /** 预览：按编辑中的格式（还没保存），接下来的编号会是什么。不占号。 */
    @PostMapping("/{code}/preview")
    PreviewResult preview(@PathVariable String code, @Valid @RequestBody PreviewRequest request) {
        return service.preview(code, request.format());
    }
}
