package com.apqp.flowable.dto;

import java.util.Date;

public record TaskView(
        String id,
        String name,
        String taskDefinitionKey,
        String processInstanceId,
        String assignee,
        Date createTime
) {
}
