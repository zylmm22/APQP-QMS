package com.apqp.tools.ai.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 单行 AI 配置（id=1）；密钥只允许管理员通过掩码查看。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_ai_config")
public class AiConfig extends BaseEntity {

    /** OPENAI_COMPATIBLE / OLLAMA. */
    private String provider;

    /** 1 启用 / 0 关闭。 */
    private Integer enabled;

    private String baseUrl;

    /**
     * null 表示“未在系统内设置，沿用环境变量/默认值”；
     * 空字符串表示管理员明确清除；非空为实际密钥。
     */
    private String apiKey;

    /** Ollama reverse-proxy key; never reuse the cloud provider key. */
    private String ollamaApiKey;

    private String model;

    private Integer timeoutSeconds;

    private Integer maxTokens;

    private String updatedBy;
}
