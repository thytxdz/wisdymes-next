package com.wisdytech.mes.planning.plan;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 生产计划的入参出参（2026-11-24 决策：月度 / 季度计划，可以随时调整，只用来汇总进度）。
 */
final class PlanDtos {

    private PlanDtos() {
    }

    /**
     * 计划里的一个产品。
     *
     * @param orderedQuantity 挂在这个计划下、这个产品的订单数量合计（草稿除外）
     * @param gap             计划数量 − 已下订单数量（可以是负数：订单合计可以超过计划，只显示差额）
     */
    record PlanItemView(long id, long productId, String productCode, String productName, String unit,
                        BigDecimal quantity, BigDecimal orderedQuantity, BigDecimal gap, String remark) {
    }

    record PlanView(long id, String code, String name, LocalDate startDate, LocalDate endDate, String remark,
                    List<PlanItemView> items, int orderCount, int version) {
    }

    record PlanItemInput(@NotNull Long productId,
                         @NotNull @DecimalMin(value = "0", inclusive = false, message = "{planning.quantityPositive}")
                         BigDecimal quantity,
                         @Size(max = 500) String remark) {
    }

    record PlanInput(@NotBlank @Size(max = 64)
                     @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "{planning.plan.codeInvalid}") String code,
                     @NotBlank @Size(max = 200) String name,
                     @NotNull LocalDate startDate,
                     @NotNull LocalDate endDate,
                     @Size(max = 500) String remark,
                     @NotNull @Valid List<PlanItemInput> items,
                     Integer version) {
    }

    record PlanOption(long id, String code, String name) {
    }
}
