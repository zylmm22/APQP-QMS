package com.apqp.tools.apqp.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("apqp_stage")
public class ApqpStage extends BaseEntity {

    private Long projectId;

    private Integer phase;

    private String name;

    private String objective;

    /** 未开始 / 进行中 / 已完成 */
    private String status;

    /** 待评审 / 已通过 / 已退回 */
    private String gateStatus;

    private String gateReviewer;

    private LocalDateTime gateReviewedAt;

    private String gateComment;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;
}
