package com.apqp.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

/**
 * Jackson 全局配置。
 *
 * <p><b>Long → String：</b>主键由 MyBatis-Plus 雪花算法生成（19 位），
 * 超过 JavaScript 的 Number.MAX_SAFE_INTEGER（2^53-1）。若按数字下发，
 * 浏览器解析后会丢精度，前端再拿这个 id 调接口就会 404 / 改错对象。
 * 因此所有 Long 统一序列化为字符串；请求参数仍按 Long 解析（Spring 自动转换）。</p>
 */
@Configuration
public class JacksonConfig {

    @Bean
    public JsonMapperBuilderCustomizer longToStringCustomizer() {
        return builder -> builder.addModule(new SimpleModule()
                .addSerializer(Long.class, ToStringSerializer.instance)
                .addSerializer(Long.TYPE, ToStringSerializer.instance));
    }
}
