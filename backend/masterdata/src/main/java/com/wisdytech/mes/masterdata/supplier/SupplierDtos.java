package com.wisdytech.mes.masterdata.supplier;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.constraints.Email;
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
 * 供应商接口的入参和出参。
 */
final class SupplierDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private SupplierDtos() {
    }

    /**
     * @param supplierTypes 供应商类型（多个），按固定顺序
     * @param country ISO 3166-1 两位字母代码
     * @param missing 启用前必填、但还没填的字段
     */
    record SupplierView(long id, String code, String name, String shortName, List<SupplierType> supplierTypes, String country, String address,
            String contactName, String contactPhone, String contactEmail,
                       DataStatus status, List<String> missing, String remark, Map<String, Object> ext, int version,
                       String updatedBy, OffsetDateTime updatedAt) {

        static SupplierView of(Supplier x, List<SupplierType> types) {
            return new SupplierView(x.getId(), x.getCode(), x.getName(), x.getShortName(), types, x.getCountry(), x.getAddress(),
                    x.getContactName(), x.getContactPhone(), x.getContactEmail(),
                    x.getStatus(), SupplierService.completeness(x, types).missingFields(), x.getRemark(), x.getExt(),
                    x.getVersion(), x.getUpdatedBy(), x.getUpdatedAt());
        }
    }

    /**
     * @param keyword 按编码、名称、简称模糊查找
     */
    record SupplierSearch(String keyword, SupplierType supplierType, DataStatus status, @Min(1) Integer page, @Min(1) @Max(500) Integer size) {

        SupplierSearch {
            page = page == null ? 1 : page;
            size = size == null ? 20 : size;
        }
    }

    /**
     * 名称和供应商类型是"启用前必填"，草稿可以先空着；编码任何时候都必填。
     *
     * @param activate 为真时"保存并启用"，否则保存为草稿
     */
    record CreateSupplier(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.partner.codeInvalid}") String code,
            @Size(max = 200) String name,
            @Size(max = 100) String shortName,
            List<SupplierType> supplierTypes,
            @Pattern(regexp = "^([A-Z]{2})?$", message = "{masterdata.partner.countryInvalid}") String country,
            @Size(max = 500) String address,
            @Size(max = 100) String contactName,
            @Size(max = 50) String contactPhone,
            @Email @Size(max = 200) String contactEmail,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 编码只有草稿能改。 */
    record UpdateSupplier(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.partner.codeInvalid}") String code,
            @Size(max = 200) String name,
            @Size(max = 100) String shortName,
            List<SupplierType> supplierTypes,
            @Pattern(regexp = "^([A-Z]{2})?$", message = "{masterdata.partner.countryInvalid}") String country,
            @Size(max = 500) String address,
            @Size(max = 100) String contactName,
            @Size(max = 50) String contactPhone,
            @Email @Size(max = 200) String contactEmail,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /** 选择用：启用的供应商。 */
    record SupplierOption(long id, String code, String name, String shortName, List<SupplierType> supplierTypes) {
    }
}
