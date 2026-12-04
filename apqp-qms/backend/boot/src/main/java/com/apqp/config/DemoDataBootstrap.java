package com.apqp.config;

import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.spc.entity.MsaStudy;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.mapper.MsaStudyMapper;
import com.apqp.tools.spc.mapper.SpcMeasurementMapper;
import com.apqp.tools.spc.service.MsaService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.math.BigDecimal;

/**
 * MSA 演示数据（仅当表为空时写入）。
 *
 * <p><b>SPC 正式监控项不再预置演示子组</b>：提交外部审核的控制图必须来自实际录入的数据。
 * 需要演示 SPC 计算时，使用「Excel 临时分析」中的模拟功能——那里不落库，结果会标记为模拟。</p>
 *
 * <p><b>只在 dev profile 下生效</b>：单机 desktop 与生产 prod 都不再写入 MSA 演示研究，
 * 避免正式库出现非真实结论。{@code apqp.bootstrap.demo-data=false} 也可关闭。</p>
 */
@Slf4j
@Configuration
@Profile("dev")
@ConditionalOnProperty(name = "apqp.bootstrap.demo-data", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class DemoDataBootstrap {

    private static final long PROJECT_ID = 1L;

    private final SpcMeasurementMapper measurementMapper;
    private final MsaStudyMapper msaStudyMapper;
    private final MsaService msaService;
    private final ApqpProjectMapper projectMapper;

    @Bean
    public ApplicationRunner demoDataRunner() {
        return args -> {
            // 演示项目可能已被管理员清理（README 就要求上线前删除演示数据）：
            // 此时直接跳过，不能让“演示数据补种”失败拖垮整个启动。
            if (projectMapper.selectById(PROJECT_ID) == null) {
                log.info("跳过 MSA 演示数据：演示项目 {} 不存在或已删除", PROJECT_ID);
                return;
            }
            // 旧库兼容：已存在 SPC 监控项时不再补种任何演示数据，避免升级时突然写入。
            Long spcCount = measurementMapper.selectCount(
                    Wrappers.<SpcMeasurement>lambdaQuery().eq(SpcMeasurement::getProjectId, PROJECT_ID));
            if (spcCount != null && spcCount > 0) {
                return;
            }
            Long msaCount = msaStudyMapper.selectCount(
                    Wrappers.<MsaStudy>lambdaQuery().eq(MsaStudy::getProjectId, PROJECT_ID));
            if (msaCount != null && msaCount > 0) {
                return;
            }
            seedMsa();
            log.info("已写入 MSA 演示数据");
        };
    }

    private void seedMsa() {
        // 好的测量系统：数显千分尺（台账 G-001），用 ANOVA 法
        msaService.runGrr(PROJECT_ID, "MSA-0001", "数显千分尺", "G-001", "阻值精度",
                new BigDecimal("2.0"), 1L, "ANOVA",
                msaService.demoData(100.0, 0.30, 0.035, 101L), "admin");
        // 差的测量系统（ndc 不足，应判不接受）：游标卡尺（台账 G-002）
        msaService.runGrr(PROJECT_ID, "MSA-0002", "游标卡尺", "G-002", "成膜厚度",
                new BigDecimal("0.40"), 2L, "XR",
                msaService.demoData(2.93, 0.03, 0.028, 202L), "admin");
    }
}
