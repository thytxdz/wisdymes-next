package com.wisdytech.mes.execution.trace;

import com.wisdytech.mes.execution.trace.TraceModels.PassDetail;
import com.wisdytech.mes.execution.trace.TraceModels.TraceResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 产品全流程追溯（2026-11-29，验证版）：只读，在 mes-server 上（eip 不注册，和工位终端用同一个开关）。
 */
@RestController
@RequestMapping("/api/execution/trace")
@ConditionalOnProperty(name = "wisdymes.terminal.enabled", havingValue = "true", matchIfMissing = true)
@PreAuthorize("hasAuthority('execution.trace.read')")
class TraceController {

    private final TraceService trace;

    TraceController(TraceService trace) {
        this.trace = trace;
    }

    /** 输入任意条码（电芯、卷芯、极卷、浆料……）或原材料批次号，带出全部来源和去向 */
    @GetMapping
    TraceResult trace(@RequestParam String code) {
        return trace.trace(code);
    }

    /** 一条过站记录的详情（过站记录按进站时间分区，要带进站时间） */
    @GetMapping("/passes/{passId}")
    PassDetail pass(@PathVariable long passId,
                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime inTime) {
        return trace.passDetail(passId, inTime);
    }
}
