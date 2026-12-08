package com.apqp.tools.fmea.dto;

import com.apqp.tools.fmea.entity.FmeaRelationLink;

/** 关系树关联视图：只带身份，文本由前端从 structures / rows 解析。 */
public record FmeaRelationLinkView(
        Long id,
        String linkKind,
        String sourceType,
        Long sourceId,
        String targetType,
        Long targetId,
        String direction
) {
    public static FmeaRelationLinkView of(FmeaRelationLink link) {
        return new FmeaRelationLinkView(
                link.getId(),
                link.getLinkKind(),
                link.getSourceType(),
                link.getSourceId(),
                link.getTargetType(),
                link.getTargetId(),
                link.getDirection());
    }
}
