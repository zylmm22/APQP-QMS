package com.apqp.tools.msa.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 公司级 MSA 计划。
 *
 * <p>计划是「量具台账」与「项目 MSA 研究」之间的桥：台账里点「加入 MSA 计划」生成一行待研究项，
 * 项目里做完研究后回写结论，公司层面能看到每个项目用了哪台量具、结果如何。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("msa_plan")
public class MsaPlan extends BaseEntity {

    private String code;

    private Long gaugeId;

    private String gaugeCode;

    private String gaugeName;

    /** 被测量的特性，如 阻值厚度。 */
    private String charName;

    private BigDecimal tolerance;

    /** GRR / 线性 / 偏倚 / 稳定性。 */
    private String studyType;

    /** 计划 / 进行中 / 已完成。 */
    private String status;

    /** 台账（公司级下发）/ 项目（研究完成后回写）。 */
    private String source;

    private Long projectId;

    private String projectName;

    /** 关联的项目 MSA 研究。 */
    private Long studyId;

    /** 来源交付物（P3-09）与行键；为空的表示台账手工下发或项目研究回写。 */
    private Long originDeliverableId;

    private String originRowKey;

    private LocalDate plannedDate;

    private LocalDateTime completedAt;

    private String owner;

    private String remark;
}
