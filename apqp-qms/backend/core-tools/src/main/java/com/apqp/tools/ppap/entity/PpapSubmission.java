package com.apqp.tools.ppap.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ppap_submission")
public class PpapSubmission extends BaseEntity {

    private Long projectId;

    /** 提交等级 1-5 */
    private Integer level;

    private String submissionReason;

    private String customer;

    private String organization;

    private String partRevision;

    private String status;

    private String requestedBy;

    private LocalDateTime requestedAt;

    private String approvedBy;

    private LocalDateTime approvedAt;
}
