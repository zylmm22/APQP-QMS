package com.apqp.tools.cp.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("control_plan")
public class ControlPlan extends BaseEntity {

    private Long projectId;

    /** PROTOTYPE 样件 / PRE_LAUNCH 试生产 / PRODUCTION 量产 */
    private String stage;

    private String version;

    private String status;

    private String partNo;

    private String partName;

    private String customer;

    private String preparedBy;

    private String approvedBy;

    private LocalDateTime approvedAt;

    /**
     * 上游（PFMEA / PFD）在其批准之后被改动过时写入的原因。
     *
     * <p>只做标记不自动退回草稿：自动改状态会把审批人/时间冲掉，
     * 而那是质量体系要留档的证据。为 null 表示来源未变更。</p>
     */
    private String staleReason;
}
