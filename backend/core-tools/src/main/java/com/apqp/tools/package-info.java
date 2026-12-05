/**
 * 五大质量工具核心模块。
 *
 * <p>规划中的包结构（按迁移任务书逐步落地）：</p>
 * <ul>
 *   <li>{@code com.apqp.tools.fmea} — AIAG-VDA 七步法、AP 查表引擎（Phase 4.3）</li>
 *   <li>{@code com.apqp.tools.pfd}  — 工艺流程图（Phase 2.1）</li>
 *   <li>{@code com.apqp.tools.cp}   — 控制计划与自动映射（Phase 4.2）</li>
 *   <li>{@code com.apqp.tools.spc}  — Xbar-R / Xbar-S、Cp/Cpk、WECO 判异（Phase 6.1）</li>
 *   <li>{@code com.apqp.tools.msa}  — GR&amp;R（ANOVA）、ndc（Phase 6.1）</li>
 *   <li>{@code com.apqp.tools.ppap} — EasyExcel 模板套打、打包（Phase 5）</li>
 * </ul>
 *
 * <p>统计计算统一使用 {@link com.apqp.common.util.BigDecimals}，保留 4 位小数。</p>
 */
package com.apqp.tools;
