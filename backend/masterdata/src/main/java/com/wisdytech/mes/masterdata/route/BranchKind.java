package com.wisdytech.mes.masterdata.route;

/**
 * 工艺流程里线的种类（2026-11-20 决策，同日改为"分段正向搭建"）。
 */
enum BranchKind {
    /**
     * 段：在同一组产线上连续做完的几道工序。段做完流向"下一段"的第一步；几段流向同一段就是合并（Y 型），
     * 没有下一段的那段是最后一段，产出流程所属的产品
     */
    SEGMENT,
    /** NG 分支：某一步判定 NG 时走的路径，例如 OCV 不合格 → 补电 */
    NG
}
