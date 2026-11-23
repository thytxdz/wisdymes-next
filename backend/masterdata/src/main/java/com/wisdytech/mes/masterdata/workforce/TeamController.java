package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CreateTeam;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.GenerateTeams;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.TeamFormOptions;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.TeamView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.UpdateTeam;
import com.wisdytech.mes.platform.data.IdsRequest;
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

import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.TEAM_CREATE;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.TEAM_DELETE;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.TEAM_EDIT;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.TEAM_READ;

/**
 * 班组接口。班组不多，列表一次全部返回。
 */
@RestController
@RequestMapping("/api/masterdata/teams")
class TeamController {

    private final TeamService service;

    TeamController(TeamService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + TEAM_READ + "')")
    List<TeamView> list() {
        return service.list();
    }

    /** 弹窗里的选项：班次、工序、产线、在职人员（选班组长） */
    @GetMapping("/form-options")
    @PreAuthorize("hasAnyAuthority('" + TEAM_CREATE + "', '" + TEAM_EDIT + "')")
    TeamFormOptions formOptions() {
        return service.formOptions();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + TEAM_READ + "')")
    TeamView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + TEAM_CREATE + "')")
    TeamView create(@Valid @RequestBody CreateTeam request) {
        return service.create(request);
    }

    /** 快速生成：同一组工序，每个班次各建一个班组 */
    @PostMapping("/generate")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + TEAM_CREATE + "')")
    List<TeamView> generate(@Valid @RequestBody GenerateTeams request) {
        return service.generate(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + TEAM_EDIT + "')")
    TeamView update(@PathVariable long id, @Valid @RequestBody UpdateTeam request) {
        return service.update(id, request);
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + TEAM_EDIT + "')")
    void activate(@Valid @RequestBody IdsRequest request) {
        service.activate(request.ids());
    }

    @PostMapping("/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + TEAM_EDIT + "')")
    void deactivate(@Valid @RequestBody IdsRequest request) {
        service.deactivate(request.ids());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + TEAM_DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}
