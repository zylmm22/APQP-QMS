package com.apqp.config;

import com.apqp.tools.fmea.service.ApMatrixService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 启动时补齐 AP 矩阵 1000 格。
 *
 * <p>缺格按内置规则补齐，保证不同安装的 AP 结果一致；
 * 若后续按 AIAG-VDA 原表逐格校正过数据库，这里不会覆盖已有值。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ApMatrixBootstrap {

    private final ApMatrixService apMatrixService;

    @Bean
    public ApplicationRunner apMatrixRunner() {
        return args -> {
            int inserted = apMatrixService.heal();
            log.info("AP 矩阵就绪，本次补齐 {} 格", inserted);
        };
    }
}
