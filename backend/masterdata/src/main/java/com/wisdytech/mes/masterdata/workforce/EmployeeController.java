package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.AddSkills;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.BatchUpdateEmployees;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CreateEmployee;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeFormOptions;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportEmployees;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportResult;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SaveSkillRules;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SkillRuleView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.UpdateEmployee;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.EMPLOYEE_CREATE;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.EMPLOYEE_DELETE;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.EMPLOYEE_EDIT;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.EMPLOYEE_IMPORT;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.EMPLOYEE_READ;

/**
 * 人员和上岗资质接口。人员一次全部返回（含资质和今天的班组），查询在浏览器里完成。
 */
@RestController
@RequestMapping("/api/masterdata/employees")
class EmployeeController {

    private final EmployeeService service;

    EmployeeController(EmployeeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
    List<EmployeeView> list() {
        return service.list();
    }

    /** 选项：部门、班组、账号、工序、轮换组 */
    @GetMapping("/form-options")
    @PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
    EmployeeFormOptions formOptions() {
        return service.formOptions();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
    EmployeeView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + EMPLOYEE_CREATE + "')")
    EmployeeView create(@Valid @RequestBody CreateEmployee request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EMPLOYEE_EDIT + "')")
    EmployeeView update(@PathVariable long id, @Valid @RequestBody UpdateEmployee request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EMPLOYEE_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 批量修改部门、岗位、固定班组、在职状态、轮换组 */
    @PostMapping("/batch-update")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EMPLOYEE_EDIT + "')")
    void batchUpdate(@Valid @RequestBody BatchUpdateEmployees request) {
        service.batchUpdate(request);
    }

    /** 给多个人加同一项资质 */
    @PostMapping("/skills")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EMPLOYEE_EDIT + "')")
    void addSkills(@Valid @RequestBody AddSkills request) {
        service.addSkills(request);
    }

    /** 从 Excel 粘贴导入（按工号新增或更新） */
    @PostMapping("/import")
    @PreAuthorize("hasAuthority('" + EMPLOYEE_IMPORT + "')")
    ImportResult importRows(@Valid @RequestBody ImportEmployees request) {
        return service.importRows(request.rows());
    }

    /** 工序的上岗资质要求 */
    @GetMapping("/skill-rules")
    @PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
    List<SkillRuleView> skillRules() {
        return service.skillRules();
    }

    @PutMapping("/skill-rules")
    @PreAuthorize("hasAuthority('" + EMPLOYEE_EDIT + "')")
    List<SkillRuleView> saveSkillRules(@Valid @RequestBody SaveSkillRules request) {
        return service.saveSkillRules(request);
    }
}
