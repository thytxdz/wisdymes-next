package com.wisdytech.mes.production.feeding;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.production.feeding.FeedingDtos.AdjustRequest;
import com.wisdytech.mes.production.feeding.FeedingDtos.AdjustmentView;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckRecordSearch;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckRecordView;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckSetting;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadRequest;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadResult;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadSearch;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadView;
import com.wisdytech.mes.production.feeding.FeedingDtos.LotCandidate;
import com.wisdytech.mes.production.feeding.FeedingDtos.PointContext;
import com.wisdytech.mes.production.feeding.FeedingDtos.UnloadRequest;
import com.wisdytech.mes.production.support.Idempotency;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.wisdytech.mes.production.activation.ProductionDeclarations.FEED_CHECK_READ;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.FEEDING_ADJUST;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.FEEDING_READ;
import static com.wisdytech.mes.production.activation.ProductionDeclarations.FEEDING_USE;

/**
 * 上料、下料、上料点库存、投料记录、投料拦截记录接口（2026-11-26）。上料、下料可以带请求头
 * {@code Idempotency-Key}（客户端生成的唯一请求号），重试时返回第一次的结果，不会重复入账。
 */
@RestController
@RequestMapping("/api/production/feeding")
class FeedingController {

    private static final String READ_OR_USE = "hasAnyAuthority('" + FEEDING_READ + "', '" + FEEDING_USE + "')";

    private final FeedingService service;
    private final FeedCheckService checks;
    private final Idempotency idempotency;

    FeedingController(FeedingService service, FeedCheckService checks, Idempotency idempotency) {
        this.service = service;
        this.checks = checks;
        this.idempotency = idempotency;
    }

    /** 扫上料点：在哪、给哪道工序、当前的料、允许上什么料 */
    @GetMapping("/points/{code}")
    @PreAuthorize(READ_OR_USE)
    PointContext point(@PathVariable String code) {
        return service.context(code);
    }

    /** 给这台设备上料的上料点（工位终端用） */
    @GetMapping("/equipment-points")
    @PreAuthorize(READ_OR_USE)
    List<PointContext> equipmentPoints(@RequestParam String equipmentCode) {
        return service.forEquipment(equipmentCode);
    }

    /** 按批次号找批次（几个物料用同一个批次号时让人选） */
    @GetMapping("/lots")
    @PreAuthorize(READ_OR_USE)
    List<LotCandidate> lots(@RequestParam String pointCode, @RequestParam String lotNo) {
        return service.lots(pointCode, lotNo);
    }

    @PostMapping("/load")
    @PreAuthorize("hasAuthority('" + FEEDING_USE + "')")
    LoadResult load(@RequestHeader(name = Idempotency.HEADER, required = false) String key,
                    @Valid @RequestBody LoadRequest request) {
        return idempotency.run(key, "feeding.load", LoadResult.class, () -> service.load(request));
    }

    @PostMapping("/unload")
    @PreAuthorize("hasAuthority('" + FEEDING_USE + "')")
    LoadView unload(@RequestHeader(name = Idempotency.HEADER, required = false) String key,
                    @Valid @RequestBody UnloadRequest request) {
        return idempotency.run(key, "feeding.unload", LoadView.class, () -> service.unload(request));
    }

    /** 上料记录：status=LOADED 是上料点库存，不带 status 是全部投料记录 */
    @GetMapping("/loads")
    @PreAuthorize("hasAuthority('" + FEEDING_READ + "')")
    PageResult<LoadView> loads(LoadSearch search) {
        return service.search(search);
    }

    /** 上料点库存调整：平账（WRITE_OFF）或正常调整（TRANSFER） */
    @PostMapping("/loads/{id}/adjust")
    @PreAuthorize("hasAuthority('" + FEEDING_ADJUST + "')")
    LoadView adjust(@PathVariable long id, @Valid @RequestBody AdjustRequest request) {
        return service.adjust(id, request);
    }

    @GetMapping("/loads/{id}/adjustments")
    @PreAuthorize("hasAuthority('" + FEEDING_READ + "')")
    List<AdjustmentView> adjustments(@PathVariable long id) {
        return service.adjustments(id);
    }

    @GetMapping("/check-records")
    @PreAuthorize("hasAuthority('" + FEED_CHECK_READ + "')")
    PageResult<CheckRecordView> checkRecords(CheckRecordSearch search) {
        return checks.search(search);
    }

    /** 每个校验项现在是拦截、提醒还是关闭（在"系统配置 → 投料校验"里改） */
    @GetMapping("/check-settings")
    @PreAuthorize("hasAnyAuthority('" + FEED_CHECK_READ + "', '" + FEEDING_USE + "')")
    List<CheckSetting> checkSettings() {
        return checks.settings();
    }
}
