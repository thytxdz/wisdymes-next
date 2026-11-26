package com.wisdytech.mes.equipment.care;

import com.wisdytech.mes.equipment.care.CareDtos.AssetOption;
import com.wisdytech.mes.equipment.care.CareDtos.CancelRequest;
import com.wisdytech.mes.equipment.care.CareDtos.CarePlanView;
import com.wisdytech.mes.equipment.care.CareDtos.CareTaskView;
import com.wisdytech.mes.equipment.care.CareDtos.ConfirmRequest;
import com.wisdytech.mes.equipment.care.CareDtos.ExecuteRequest;
import com.wisdytech.mes.equipment.care.CareDtos.GenerateResult;
import com.wisdytech.mes.equipment.care.CareDtos.PlanDetail;
import com.wisdytech.mes.equipment.care.CareDtos.PlanSearch;
import com.wisdytech.mes.equipment.care.CareDtos.RepairRequest;
import com.wisdytech.mes.equipment.care.CareDtos.SavePlan;
import com.wisdytech.mes.equipment.care.CareDtos.TargetClassOption;
import com.wisdytech.mes.equipment.care.CareDtos.TaskDetail;
import com.wisdytech.mes.equipment.care.CareDtos.TaskSearch;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.IdsRequest;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.PLAN_CREATE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.PLAN_DELETE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.PLAN_EDIT;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.PLAN_READ;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TASK_CANCEL;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TASK_CONFIRM;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TASK_EXECUTE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TASK_GENERATE;
import static com.wisdytech.mes.equipment.history.EquipmentDeclarations.TASK_READ;

/**
 * 点检、保养、校验的计划和任务接口（2026-11-26）。
 */
@RestController
@RequestMapping("/api/equipment")
class CareController {

    private final CarePlanService plans;
    private final CareTaskService tasks;

    CareController(CarePlanService plans, CareTaskService tasks) {
        this.plans = plans;
        this.tasks = tasks;
    }

    // ---------- 计划 ----------

    @GetMapping("/care-plans")
    @PreAuthorize("hasAuthority('" + PLAN_READ + "')")
    PageResult<CarePlanView> searchPlans(@ParameterObject @ModelAttribute PlanSearch search) {
        return plans.search(search);
    }

    /** 对象类别：启用的设备型号 / 工装型号 */
    @GetMapping("/care-plans/target-classes")
    @PreAuthorize("hasAuthority('" + PLAN_READ + "')")
    List<TargetClassOption> targetClasses(@RequestParam AssetType type,
                                          @RequestParam(required = false) String keyword) {
        return plans.classes(type, keyword);
    }

    /** 这个类别下的设备 / 工装（设置单台例外用） */
    @GetMapping("/care-plans/assets")
    @PreAuthorize("hasAuthority('" + PLAN_READ + "')")
    List<AssetOption> assets(@RequestParam AssetType type, @RequestParam long classId) {
        return plans.assets(type, classId);
    }

    @GetMapping("/care-plans/{id}")
    @PreAuthorize("hasAuthority('" + PLAN_READ + "')")
    PlanDetail getPlan(@PathVariable long id) {
        return plans.get(id);
    }

    @PostMapping("/care-plans")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + PLAN_CREATE + "')")
    PlanDetail createPlan(@Valid @RequestBody SavePlan request) {
        return plans.create(request);
    }

    @PutMapping("/care-plans/{id}")
    @PreAuthorize("hasAuthority('" + PLAN_EDIT + "')")
    PlanDetail updatePlan(@PathVariable long id, @Valid @RequestBody SavePlan request) {
        return plans.update(id, request);
    }

    @DeleteMapping("/care-plans/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + PLAN_DELETE + "')")
    void deletePlan(@PathVariable long id) {
        plans.delete(id);
    }

    @PostMapping("/care-plans/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + PLAN_EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest request) {
        plans.activate(request.ids());
    }

    @PostMapping("/care-plans/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + PLAN_EDIT + "')")
    void deactivate(@Valid @RequestBody IdsRequest request) {
        plans.deactivate(request.ids());
    }

    // ---------- 任务 ----------

    @GetMapping("/care-tasks")
    @PreAuthorize("hasAuthority('" + TASK_READ + "')")
    PageResult<CareTaskView> searchTasks(@ParameterObject @ModelAttribute TaskSearch search) {
        return tasks.search(search);
    }

    @GetMapping("/care-tasks/{id}")
    @PreAuthorize("hasAuthority('" + TASK_READ + "')")
    TaskDetail getTask(@PathVariable long id) {
        return tasks.get(id);
    }

    /** 立即生成到期的任务（平时每 10 分钟自动生成） */
    @PostMapping("/care-tasks/generate")
    @PreAuthorize("hasAuthority('" + TASK_GENERATE + "')")
    GenerateResult generate() {
        return tasks.generate();
    }

    @PostMapping("/care-tasks/{id}/execute")
    @PreAuthorize("hasAuthority('" + TASK_EXECUTE + "')")
    TaskDetail execute(@PathVariable long id, @Valid @RequestBody ExecuteRequest request) {
        return tasks.execute(id, request);
    }

    @PostMapping("/care-tasks/{id}/confirm")
    @PreAuthorize("hasAuthority('" + TASK_CONFIRM + "')")
    TaskDetail confirm(@PathVariable long id, @Valid @RequestBody ConfirmRequest request) {
        return tasks.confirm(id, request);
    }

    @PostMapping("/care-tasks/{id}/cancel")
    @PreAuthorize("hasAuthority('" + TASK_CANCEL + "')")
    TaskDetail cancel(@PathVariable long id, @Valid @RequestBody CancelRequest request) {
        return tasks.cancel(id, request);
    }

    /** 不合格的任务转报修 */
    @PostMapping("/care-tasks/{id}/repair")
    @PreAuthorize("hasAuthority('" + TASK_EXECUTE + "')")
    TaskDetail repair(@PathVariable long id, @Valid @RequestBody RepairRequest request) {
        return tasks.repair(id, request);
    }
}
