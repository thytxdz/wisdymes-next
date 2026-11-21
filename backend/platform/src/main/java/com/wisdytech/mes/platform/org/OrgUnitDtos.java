package com.wisdytech.mes.platform.org;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 组织接口的入参和出参。
 */
final class OrgUnitDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private OrgUnitDtos() {
    }

    /**
     * 接口返回平铺的列表（按上级、显示顺序、编码排好），树由前端按 {@code parentId} 拼出来。
     * 组织一般只有几十到几百个，一次全部返回。
     */
    record OrgUnitView(long id, String code, String name, Long parentId, int sortOrder, DataStatus status,
                       List<String> missing, String remark, Map<String, Object> ext, int version, String updatedBy,
                       OffsetDateTime updatedAt) {

        static OrgUnitView of(OrgUnit o) {
            return new OrgUnitView(o.getId(), o.getCode(), o.getName(), o.getParentId(), o.getSortOrder(),
                    o.getStatus(), OrgUnitService.completeness(o).missingFields(), o.getRemark(), o.getExt(),
                    o.getVersion(), o.getUpdatedBy(), o.getUpdatedAt());
        }
    }

    /**
     * @param parentId  上级组织，为空表示最顶层
     * @param sortOrder 同一个上级下的显示顺序，数字小的在前，默认 0
     * @param activate  为真时"保存并启用"，否则保存为草稿
     */
    record CreateOrgUnit(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.org.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long parentId,
            @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /**
     * @param code     只有草稿能改编码；启用后传原来的编码
     * @param parentId 改了上级就是"移动"：整个分支跟着一起移过去
     */
    record UpdateOrgUnit(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.org.codeInvalid}") String code,
            @Size(max = 200) String name,
            Long parentId,
            @NotNull @Min(0) @Max(99999) Integer sortOrder,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
