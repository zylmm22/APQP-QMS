package com.apqp.tools.pfd.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 工序连线（PFD 画布上的流向边）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_step_link")
public class BizStepLink extends BaseEntity {

    private Long flowId;

    private Long sourceStepId;

    private Long targetStepId;

    private String label;
}
