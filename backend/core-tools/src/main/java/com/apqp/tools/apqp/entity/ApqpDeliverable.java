package com.apqp.tools.apqp.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("apqp_deliverable")
public class ApqpDeliverable extends BaseEntity {

    private Long projectId;

    private Long stageId;

    private Integer phase;

    private String code;

    private String name;

    private String owner;

    private Integer isRequired;

    /** 未开始 / 编制中 / 待审批 / 已批准 / 已退回 */
    private String status;

    private String version;

    /** 一句话结论；结构化内容在 dataJson */
    private String content;

    /** 表单数据：{"fields":{...},"tables":{...},"sign":{...}} */
    private String dataJson;

    /** 生成该数据所用的表单模板版本 */
    private String formRev;

    private String submittedBy;

    private LocalDateTime submittedAt;

    private String approvedBy;

    private LocalDateTime approvedAt;

    /** 退回人 / 退回时间：与批准字段分开，避免退回被当成一次审批。 */
    private String rejectedBy;

    private LocalDateTime rejectedAt;

    private String rejectReason;
}
