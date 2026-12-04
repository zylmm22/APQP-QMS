package com.apqp.tools.ai;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时加载系统管理中保存的 AI 配置。
 *
 * <p>没有数据库记录时保留 application.yml / 环境变量；有记录时数据库优先。
 * 密钥不会写入日志。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiConfigBootstrap implements ApplicationRunner {

    private final AiConfigService configService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            configService.applyPersisted();
        } catch (Exception exception) {
            // 迁移未完成或旧数据库缺少表时不让启动失败，仍可使用环境变量配置。
            log.warn("未能从数据库加载 AI 配置：{}", exception.getMessage());
        }
    }
}
