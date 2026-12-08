package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 关系树的显式关联。
 *
 * <p>FUNCTION：结构功能 ↔ 结构功能；FAILURE：FM 分析行 ↔ 上级 FE 行 / 下级要素失效行。
 * 只存关联身份，功能与失效文本在读取时从结构树和分析行实时解析。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_relation_link")
public class FmeaRelationLink extends BaseEntity {

    private Long fmeaId;

    /** FUNCTION / FAILURE */
    private String linkKind;

    /** STRUCTURE / ROW */
    private String sourceType;

    private Long sourceId;

    /** STRUCTURE / ROW */
    private String targetType;

    private Long targetId;

    /** UP / DOWN：目标相对创建时聚焦对象的方位 */
    private String direction;

    private Integer seq;
}
