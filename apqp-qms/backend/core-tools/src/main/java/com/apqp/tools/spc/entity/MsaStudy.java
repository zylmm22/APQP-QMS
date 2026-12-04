package com.apqp.tools.spc.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("msa_study")
public class MsaStudy extends BaseEntity {

    private Long projectId;

    private String code;

    private String gaugeName;

    private String gaugeCode;

    private String charName;

    private String studyType;

    private Integer parts;

    private Integer operators;

    private Integer trials;

    private BigDecimal tolerance;

    private String dataJson;

    private BigDecimal evValue;

    private BigDecimal avValue;

    private BigDecimal grrValue;

    private BigDecimal pvValue;

    private BigDecimal tvValue;

    private BigDecimal pctEv;

    private BigDecimal pctAv;

    private BigDecimal pctGrr;

    private BigDecimal pctTol;

    private BigDecimal pctOverall;

    private Integer ndc;

    private String judgment;

    private String judgmentReason;

    /** 量具台账 id（来自公司级台账）。 */
    private Long gaugeId;

    /** XR 均值-极差法 / ANOVA 方差分析法。 */
    private String grrMethod;

    /** ANOVA 的平方和、均方与方差分量（JSON），XR 法为空。 */
    private String anovaJson;

    private String studiedBy;

    private LocalDateTime studiedAt;
}
