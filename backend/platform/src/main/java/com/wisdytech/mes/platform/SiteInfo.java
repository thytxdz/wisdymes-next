package com.wisdytech.mes.platform;

import java.time.ZoneId;
import java.util.Locale;

/**
 * 工厂信息（一套系统一个工厂）。
 *
 * @param timeZone      工厂时区。班次、生产日、日报都按它计算，不要用服务器操作系统的时区
 * @param defaultLocale 工厂默认语言，用户没有自己选语言时使用
 */
public record SiteInfo(String code, String name, ZoneId timeZone, Locale defaultLocale) {
}
