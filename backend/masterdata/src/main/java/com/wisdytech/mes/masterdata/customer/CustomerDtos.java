package com.wisdytech.mes.masterdata.customer;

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
 * 客户接口的入参和出参。
 */
final class CustomerDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private CustomerDtos() {
    }

    /**
     * @param country ISO 3166-1 两位字母代码
     * @param missing 启用前必填、但还没填的字段
     */
    record CustomerView(long id, String code, String name, String shortName, String country, String address,
            String contactName, String contactPhone, String contactEmail,
                       DataStatus status, List<String> missing, String remark, Map<String, Object> ext, int version,
                       String updatedBy, OffsetDateTime updatedAt) {

        static CustomerView of(Customer x) {
            return new CustomerView(x.getId(), x.getCode(), x.getName(), x.getShortName(), x.getCountry(), x.getAddress(),
                    x.getContactName(), x.getContactPhone(), x.getContactEmail(),
                    x.getStatus(), CustomerService.completeness(x).missingFields(), x.getRemark(), x.getExt(),
                    x.getVersion(), x.getUpdatedBy(), x.getUpdatedAt());
        }
    }

    /**
     * @param keyword 按编码、名称、简称模糊查找
     */
    record CustomerSearch(String keyword, DataStatus status, @Min(1) Integer page, @Min(1) @Max(500) Integer size) {

        CustomerSearch {
            page = page == null ? 1 : page;
            size = size == null ? 20 : size;
        }
    }

    /**
     * 名称是"启用前必填"，草稿可以先空着；编码任何时候都必填。
     *
     * @param activate 为真时"保存并启用"，否则保存为草稿
     */
    record CreateCustomer(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.partner.codeInvalid}") String code,
            @Size(max = 200) String name,
            @Size(max = 100) String shortName,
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
    record UpdateCustomer(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.partner.codeInvalid}") String code,
            @Size(max = 200) String name,
            @Size(max = 100) String shortName,
            @Pattern(regexp = "^([A-Z]{2})?$", message = "{masterdata.partner.countryInvalid}") String country,
            @Size(max = 500) String address,
            @Size(max = 100) String contactName,
            @Size(max = 50) String contactPhone,
            @Email @Size(max = 200) String contactEmail,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
