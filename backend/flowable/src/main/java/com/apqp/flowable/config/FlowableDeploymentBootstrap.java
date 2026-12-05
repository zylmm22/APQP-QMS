package com.apqp.flowable.config;

import com.apqp.flowable.service.ApqpFlowService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 启动时部署内置的 APQP 门径流程。
 *
 * <p>Flowable 的自动部署（flowable.check-process-definitions）已关闭：
 * 自动部署无法关闭 BPMN 的 XSD Schema 校验，而该 XSD 在可执行 jar 的嵌套 jar 中
 * 无法被 JDK 解析。改为这里显式部署，可调用 {@code disableSchemaValidation()}。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class FlowableDeploymentBootstrap {

    private static final String APQP_GATE_RESOURCE = "processes/apqp-gate.bpmn20.xml";
    private static final String APQP_GATE_KEY = "apqpGate";

    private final ApqpFlowService flowService;

    @Bean
    public ApplicationRunner apqpProcessDeploymentRunner() {
        return args -> {
            try {
                flowService.deployIfAbsent(APQP_GATE_RESOURCE, APQP_GATE_KEY);
            } catch (Exception exception) {
                log.error("内置流程部署失败，流程相关功能不可用：{}", exception.getMessage());
            }
        };
    }
}
