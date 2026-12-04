package com.apqp.tools.apqp.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.apqp.dto.FormSchema;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 交付物表单模板注册表。
 *
 * <p>启动时一次性加载 {@code classpath:forms/*.json}，按交付物编号索引。
 * 模板是纯数据，改表单不需要改代码。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormSchemaService {

    private final ObjectMapper objectMapper;
    private volatile Map<String, FormSchema> registry;

    public FormSchema get(String code) {
        FormSchema schema = schemas().get(code);
        if (schema == null) {
            throw new BizException(404, "交付物 " + code + " 还没有配置表单模板");
        }
        return schema;
    }

    public Optional<FormSchema> find(String code) {
        return Optional.ofNullable(schemas().get(code));
    }

    public List<FormSchema> all() {
        return new ArrayList<>(schemas().values());
    }

    public long count() {
        return schemas().size();
    }

    private Map<String, FormSchema> schemas() {
        Map<String, FormSchema> local = registry;
        if (local == null) {
            local = load();
            registry = local;
        }
        return local;
    }

    private Map<String, FormSchema> load() {
        Map<String, FormSchema> result = new LinkedHashMap<>();
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:forms/*.json");
            for (Resource resource : resources) {
                try (InputStream in = resource.getInputStream()) {
                    List<FormSchema> schemas = objectMapper.readValue(in,
                            objectMapper.getTypeFactory().constructCollectionType(List.class, FormSchema.class));
                    for (FormSchema schema : schemas) {
                        if (schema.getCode() == null || schema.getCode().isBlank()) {
                            log.warn("表单模板缺少 code，已跳过：{}", resource.getFilename());
                            continue;
                        }
                        result.put(schema.getCode(), schema);
                    }
                } catch (Exception exception) {
                    log.error("表单模板解析失败：{} - {}", resource.getFilename(), exception.getMessage());
                }
            }
        } catch (Exception exception) {
            log.error("表单模板目录加载失败", exception);
        }
        log.info("已加载 {} 份交付物表单模板", result.size());
        return result;
    }
}
