package com.apqp.tools.fmea.dto;

/**
 * 建立关系树关联。
 *
 * <p>实体类型由 linkKind 推导（FUNCTION → STRUCTURE，FAILURE → ROW），
 * 前端只传业务身份，避免类型与 ID 对不上。</p>
 */
public record FmeaRelationLinkRequest(
        String linkKind,
        String direction,
        Long sourceId,
        Long targetId
) {
}
