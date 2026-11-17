package com.wisdytech.mes.platform.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 登录的设备类型。PDA 程序在请求头 {@code X-Client-Type: PDA} 里说明自己是 PDA，其他都算电脑。
 * 两种设备的空闲超时分开设置（PDA 一般设成一个班次）。
 */
enum ClientType {
    PC, PDA;

    static final String HEADER = "X-Client-Type";

    static ClientType of(HttpServletRequest request) {
        return "PDA".equalsIgnoreCase(request.getHeader(HEADER)) ? PDA : PC;
    }
}
