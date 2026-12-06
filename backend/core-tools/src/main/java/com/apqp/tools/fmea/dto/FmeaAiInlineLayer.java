package com.apqp.tools.fmea.dto;

/**
 * 画布轻量 AI 菜单的生成层级。
 *
 * <p>结构类层级与功能/特性/失效链层级分开：前者只写 {@code fmea_structure}，
 * 后者写功能字段、特性或分析行。前端菜单项与这里的枚举一一对应。</p>
 */
public enum FmeaAiInlineLayer {
    /** DFMEA：系统 → 子系统、子系统 → 零件。 */
    STRUCTURE,
    /** PFMEA：过程项 → 过程步骤。 */
    PROCESS_STEP,
    /** PFMEA：过程步骤 → 工作要素。 */
    WORK_ELEMENT,
    FUNCTION,
    CHARACTERISTIC,
    FAILURE,
    CAUSE,
    EFFECT,
    PREVENTION,
    DETECTION
}
