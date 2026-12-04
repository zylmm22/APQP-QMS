package com.apqp.config;

import com.apqp.tools.project.service.DemoDataService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 启动时提示演示项目仍存在。只记录日志，不自动删除。
 *
 * <p>生产部署还应由 preflight 脚本阻断，确认清理后再对外提供服务。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class DemoDataCheckRunner {

    private final DemoDataService demoDataService;

    @Value("${apqp.bootstrap.demo-check:warn}")
    private String mode;

    @Bean
    public ApplicationRunner demoDataCheck() {
        return args -> {
            if ("off".equalsIgnoreCase(mode)) {
                return;
            }
            DemoDataService.DemoInspect inspect = demoDataService.inspectRaw();
            if (!inspect.exists()) {
                return;
            }
            if (inspect.used()) {
                log.warn("检测到演示项目 {}（已使用）：{}。正式使用前请由管理员在“系统管理 → 项目管理”核查并清理。",
                        inspect.code(), String.join("；", inspect.reasons()));
            } else {
                log.warn("检测到演示项目 {}（仅迁移种子）。正式使用前请由管理员在“系统管理 → 项目管理”清理。",
                        inspect.code());
            }
        };
    }
}
