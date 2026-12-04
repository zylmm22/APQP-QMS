package com.apqp.tools.ai;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.ai.dto.AiConfigSaveRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统管理 → AI 配置。
 *
 * <p>权限点只作为第一层拦截；服务层还会强制要求启用中的 admin 角色，
 * 避免把密钥配置权限下放给普通 user.manage 用户。</p>
 */
@RestController
@RequestMapping("/api/system/ai-config")
@RequiredArgsConstructor
@SaCheckPermission("user.manage")
public class AiConfigController {

    private final AiConfigService configService;

    @GetMapping
    public R<AiConfigService.View> get() {
        return R.ok(configService.get());
    }

    @PutMapping
    public R<AiConfigService.View> save(@Valid @RequestBody AiConfigSaveRequest request) {
        return R.ok(configService.save(request));
    }

    /** 用当前生效配置做一次最小请求，验证地址/模型/密钥是否可用。 */
    @PostMapping("/test")
    public R<AiConfigService.TestResult> test() {
        return R.ok(configService.test());
    }
}
