package com.apqp.tools.cp.dto;

import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.entity.CpRow;

import java.util.List;

public record ControlPlanView(
        ControlPlan plan,
        List<CpRow> rows
) {
}
