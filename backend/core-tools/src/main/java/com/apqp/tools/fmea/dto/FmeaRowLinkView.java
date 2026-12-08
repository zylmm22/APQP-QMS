package com.apqp.tools.fmea.dto;

import java.util.List;

/**
 * 已解析的失效引用视图。
 *
 * <p>source = FM 分组；target = 被引用的要素失效 / 上工序 FM / 后续工序 FM / 外部 FE。
 * PC/DC/O/D/S 是读取时从源分组实时解析的结果，不是链接表里的副本。</p>
 */
public record FmeaRowLinkView(
        Long id,
        String linkType,
        Long sourceRowId,
        Long sourceStructureId,
        String sourceFmDesc,
        String sourceStructureName,
        Long targetRowId,
        Long targetStructureId,
        String targetStructureName,
        String targetStepName,
        String targetKind,
        String targetDesc,
        String targetCategory,
        Integer severity,
        Integer occurrence,
        Integer detection,
        List<String> pcDescs,
        List<String> dcDescs,
        String ap,
        boolean resolved
) {
}
