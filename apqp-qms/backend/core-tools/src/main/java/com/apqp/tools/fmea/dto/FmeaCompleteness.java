package com.apqp.tools.fmea.dto;

import java.util.List;

/** FMEA 七步完成度；只读计算结果，不写回业务表。 */
public record FmeaCompleteness(
        boolean publishable,
        List<Step> steps,
        List<String> blocking,
        List<String> warnings
) {
    public record Step(int number, String name, int completed, int total,
                       boolean complete, List<String> messages, List<StepTarget> targets) {
        public Step(int number, String name, int completed, int total,
                    boolean complete, List<String> messages) {
            this(number, name, completed, total, complete, messages, List.of());
        }
    }

    /** 发布检查中的可定位节点；只暴露结构 ID 与显示名称。 */
    public record StepTarget(String structureId, String name) {
    }
}
