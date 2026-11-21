package com.wisdytech.mes.masterdata.uom;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 计量单位接口的入参和出参。
 */
final class UomDtos {

    /** 单位编码和 ERP 一致，常见的有 kg、m2、pcs，允许字母、数字、点、横线、下划线。 */
    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private UomDtos() {
    }

    /**
     * 单位一般只有几十个，一次全部返回。
     *
     * @param names   各语言的名称
     * @param factor  1 个本单位等于多少个类别基准单位；包装类为空
     * @param missing 启用前必填、但还没填的字段
     */
    record UomView(long id, String code, Map<String, String> names, UomCategory category, BigDecimal factor,
                   int decimals, String standardCode, DataStatus status, List<String> missing, String remark,
                   Map<String, Object> ext, int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * 名称、类别、换算系数是"启用前必填"（草稿可以先空着）；包装类不填换算系数。
     * 类别和换算系数只有草稿能改：启用后物料和单据已经按它换算过。
     */
    record CreateUom(
            @NotBlank @Size(max = 16) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.uom.codeInvalid}") String code,
            @NotNull Map<@Pattern(regexp = "^[a-z]{2}(-[A-Z]{2})?$") String, @Size(max = 50) String> names,
            UomCategory category,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 14, fraction = 10) BigDecimal factor,
            @Min(0) @Max(6) Integer decimals,
            @Size(max = 16) String standardCode,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    record UpdateUom(
            @NotBlank @Size(max = 16) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.uom.codeInvalid}") String code,
            @NotNull Map<@Pattern(regexp = "^[a-z]{2}(-[A-Z]{2})?$") String, @Size(max = 50) String> names,
            UomCategory category,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 14, fraction = 10) BigDecimal factor,
            @NotNull @Min(0) @Max(6) Integer decimals,
            @Size(max = 16) String standardCode,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /** 下拉框用：启用的单位。 */
    record UomOption(String code, Map<String, String> names, UomCategory category, int decimals) {
    }
}
