package com.apqp.flowable.dto;

public record ProcessDefinitionView(
        String id,
        String key,
        String name,
        int version,
        String deploymentId,
        boolean suspended
) {
}
