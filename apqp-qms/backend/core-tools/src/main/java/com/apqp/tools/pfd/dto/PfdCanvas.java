package com.apqp.tools.pfd.dto;

import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.entity.BizStepLink;

import java.util.List;

/** 画布一次性加载所需数据。 */
public record PfdCanvas(
        BizProcessFlow flow,
        List<BizProcessStep> steps,
        List<BizStepLink> links
) {
}
