package com.wisdytech.mes.platform.site;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 工厂信息接口的入参和出参。
 */
final class SiteDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private SiteDtos() {
    }

    /**
     * @param supportedLocales 系统提供的语言，给"默认语言"下拉框用
     */
    record SiteView(String code, String name, String timeZone, String defaultLocale, String country, String address,
                    String remark, Map<String, Object> ext, int version, String updatedBy, OffsetDateTime updatedAt,
                    List<String> supportedLocales) {
    }

    /**
     * @param timeZone IANA 时区名称，例如 Asia/Shanghai、Europe/Berlin、America/New_York
     * @param country  ISO 3166-1 两位字母代码，例如 CN、DE、US
     * @param version  打开页面时读到的版本号，防止两人同时修改时互相覆盖
     */
    record UpdateSite(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.site.codeInvalid}") String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Size(max = 64) String timeZone,
            @NotBlank @Size(max = 16) String defaultLocale,
            @Pattern(regexp = "^([A-Za-z]{2})?$", message = "{platform.site.countryInvalid}") String country,
            @Size(max = 500) String address,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
