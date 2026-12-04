package com.apqp.tools.ai;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.service.AdminSecurityService;
import com.apqp.tools.ai.dto.AiConfigSaveRequest;
import com.apqp.tools.ai.entity.AiConfig;
import com.apqp.tools.ai.mapper.AiConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.LocalDateTime;

/**
 * 系统管理中的 AI Provider 配置。
 *
 * <p>只有系统管理员可以读写；接口只返回密钥掩码。保存后原子更新运行时快照，
 * 不需要重启。云端 API Key 与 Ollama 代理 Key 独立存储，切换 Provider 不串用凭证。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiConfigService {

    private static final long CONFIG_ID = 1L;

    private final AiConfigMapper configMapper;
    private final AiProperties properties;
    private final AiVisionService visionService;
    private final AdminSecurityService adminSecurity;

    public View get() {
        requireAdmin();
        return view(configMapper.selectById(CONFIG_ID));
    }

    @Transactional
    public View save(AiConfigSaveRequest request) {
        requireAdmin();
        String baseUrl = request.baseUrl() == null ? "" : request.baseUrl().trim();
        String model = request.model() == null ? "" : request.model().trim();
        validateBaseUrl(baseUrl);
        if (!StringUtils.hasText(model)) {
            throw new BizException("模型名称不能为空");
        }

        AiConfig config = configMapper.selectById(CONFIG_ID);
        boolean created = config == null;
        if (created) {
            config = new AiConfig();
            config.setId(CONFIG_ID);
        }
        AiProperties.RuntimeConfig current = properties.snapshot();
        String provider = StringUtils.hasText(request.provider())
                ? normalizeAndValidateProvider(request.provider())
                : config != null && StringUtils.hasText(config.getProvider())
                ? normalizeAndValidateProvider(config.getProvider()) : current.provider();
        boolean enabled = request.enabled() == null ? current.enabled() : request.enabled();
        config.setProvider(provider);
        config.setEnabled(enabled ? 1 : 0);
        config.setBaseUrl(baseUrl);
        config.setModel(model);
        config.setTimeoutSeconds(request.timeoutSeconds() == null ? 180 : request.timeoutSeconds());
        config.setMaxTokens(request.maxTokens() == null ? 40000 : request.maxTokens());
        applyKeyUpdate(config, request);
        config.setUpdatedBy(operator());

        if (created) {
            configMapper.insert(config);
        } else {
            configMapper.updateById(config);
        }
        AiConfig saved = config;
        AiProperties.RuntimeConfig savedRuntime = runtimeConfig(saved, properties.snapshot());
        // 只在数据库提交成功后替换运行时快照，避免提交失败时内存配置与持久化配置分叉。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                properties.apply(savedRuntime);
                log.info("AI 配置已更新：provider={}, enabled={}, model={}, baseUrl={}, credentialConfigured={}",
                        savedRuntime.provider(), savedRuntime.enabled(), savedRuntime.model(),
                        savedRuntime.baseUrl(), savedRuntime.configured());
            }
        });
        return view(config, savedRuntime);
    }

    /** 用当前生效 Provider 发最小文本请求；不写业务数据，也不保存测试结果。 */
    public TestResult test() {
        requireAdmin();
        AiProperties.RuntimeConfig config = properties.snapshot();
        if (!config.configured()) {
            throw new BizException("AI 未启用或凭证未配置，请检查 Provider 设置");
        }
        long started = System.nanoTime();
        try {
            visionService.complete("请只输出 JSON：{\"ok\":true}");
            long elapsed = (System.nanoTime() - started) / 1_000_000;
            return new TestResult(true, config.provider(), config.model(), elapsed,
                    "文本 API 连接成功，模型已返回结果；此测试不验证图片/视觉能力");
        } catch (Exception exception) {
            long elapsed = (System.nanoTime() - started) / 1_000_000;
            log.warn("AI 配置测试失败：provider={}, model={}, error={}",
                    config.provider(), config.model(), exception.getMessage());
            return new TestResult(false, config.provider(), config.model(), elapsed,
                    exception.getMessage() == null ? "连接失败" : exception.getMessage());
        }
    }

    /** 启动时把系统设置应用到运行时；没有记录时保留 application.yml/环境变量值。 */
    @Transactional
    public void applyPersisted() {
        AiConfig config = configMapper.selectById(CONFIG_ID);
        if (config == null) {
            return;
        }
        applyRuntime(config);
        AiProperties.RuntimeConfig applied = properties.snapshot();
        log.info("AI 配置已从数据库加载：provider={}, enabled={}, model={}",
                applied.provider(), applied.enabled(), applied.model());
    }

    private void applyKeyUpdate(AiConfig config, AiConfigSaveRequest request) {
        if (Boolean.TRUE.equals(request.clearApiKey())) {
            config.setApiKey("");
        } else if (StringUtils.hasText(request.apiKey())) {
            config.setApiKey(request.apiKey().trim());
        }
        if (Boolean.TRUE.equals(request.clearOllamaApiKey())) {
            config.setOllamaApiKey("");
        } else if (StringUtils.hasText(request.ollamaApiKey())) {
            config.setOllamaApiKey(request.ollamaApiKey().trim());
        }
    }

    private void applyRuntime(AiConfig config) {
        properties.apply(runtimeConfig(config, properties.snapshot()));
    }

    private AiProperties.RuntimeConfig runtimeConfig(AiConfig config, AiProperties.RuntimeConfig current) {
        String provider = StringUtils.hasText(config.getProvider())
                ? normalizeAndValidateProvider(config.getProvider()) : current.provider();
        return new AiProperties.RuntimeConfig(
                Integer.valueOf(1).equals(config.getEnabled()),
                provider,
                StringUtils.hasText(config.getBaseUrl()) ? config.getBaseUrl() : current.baseUrl(),
                config.getApiKey() == null ? current.apiKey() : config.getApiKey(),
                config.getOllamaApiKey() == null ? current.ollamaApiKey() : config.getOllamaApiKey(),
                StringUtils.hasText(config.getModel()) ? config.getModel() : current.model(),
                config.getTimeoutSeconds() == null ? current.timeoutSeconds() : config.getTimeoutSeconds(),
                config.getMaxTokens() == null ? current.maxTokens() : config.getMaxTokens());
    }

    private View view(AiConfig config) {
        return view(config, properties.snapshot());
    }

    private View view(AiConfig config, AiProperties.RuntimeConfig current) {
        return new View(current.provider(), current.enabled(), current.baseUrl(), current.model(),
                StringUtils.hasText(current.apiKey()), mask(current.apiKey()),
                StringUtils.hasText(current.ollamaApiKey()), mask(current.ollamaApiKey()),
                current.timeoutSeconds(), current.maxTokens(),
                config == null ? null : config.getUpdatedBy(),
                config == null ? null : config.getUpdatedAt());
    }

    private String normalizeAndValidateProvider(String value) {
        if (!StringUtils.hasText(value)) {
            return AiProperties.PROVIDER_OPENAI_COMPATIBLE;
        }
        String provider = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!AiProperties.PROVIDER_OPENAI_COMPATIBLE.equals(provider)
                && !AiProperties.PROVIDER_OLLAMA.equals(provider)) {
            throw new BizException("AI Provider 只能是 OPENAI_COMPATIBLE / OLLAMA");
        }
        return provider;
    }

    private void validateBaseUrl(String baseUrl) {
        if (!StringUtils.hasText(baseUrl)) {
            throw new BizException("API 地址不能为空");
        }
        try {
            URI uri = URI.create(baseUrl);
            String scheme = uri.getScheme();
            if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                    || !StringUtils.hasText(uri.getHost())) {
                throw new BizException("API 地址必须是 http/https URL");
            }
        } catch (IllegalArgumentException exception) {
            throw new BizException("API 地址格式不正确");
        }
    }

    private String mask(String key) {
        if (!StringUtils.hasText(key)) {
            return null;
        }
        if (key.length() <= 8) {
            return "****";
        }
        return key.substring(0, 3) + "****" + key.substring(key.length() - 4);
    }

    private String operator() {
        try {
            Object username = StpUtil.getSession().get("username");
            if (username != null && StringUtils.hasText(username.toString())) {
                return username.toString();
            }
        } catch (Exception ignored) {
            // 测试或会话存储不可用时退回登录 ID
        }
        return StpUtil.getLoginIdAsString();
    }

    private void requireAdmin() {
        adminSecurity.requireAdmin("只有系统管理员可以配置 AI API");
    }

    public record View(String provider, boolean enabled, String baseUrl, String model,
                       boolean apiKeyConfigured, String apiKeyMasked,
                       boolean ollamaApiKeyConfigured, String ollamaApiKeyMasked,
                       int timeoutSeconds, int maxTokens, String updatedBy, LocalDateTime updatedAt) {
    }

    public record TestResult(boolean ok, String provider, String model,
                             long latencyMs, String message) {
    }
}
