package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.ai.AiConfigBootstrap;
import com.apqp.tools.ai.AiConfigService;
import com.apqp.tools.ai.AiProperties;
import com.apqp.tools.ai.dto.AiConfigSaveRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-config;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AiConfigTests {

    @Autowired AiConfigService configService;
    @Autowired AiConfigBootstrap bootstrap;
    @Autowired AiProperties properties;
    @Autowired JdbcTemplate jdbc;

    private long adminId;

    @BeforeAll
    void setUp() {
        adminId = jdbc.queryForObject("SELECT id FROM sys_user WHERE username='admin'", Long.class);
    }

    private MockedStatic<StpUtil> as(boolean admin) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(adminId);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(adminId));
        stp.when(() -> StpUtil.hasRole(anyString())).thenReturn(admin);
        SaSession session = new SaSession("test-admin");
        session.set("username", "admin");
        stp.when(StpUtil::getSession).thenReturn(session);
        return stp;
    }

    @Test
    void switchesProvidersWithoutCrossSendingKeysAndRestoresPersistedSnapshot() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedAuthorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> respond(exchange, capturedBody,
                capturedAuthorization));
        server.createContext("/v1/chat/completions", exchange -> respond(exchange, capturedBody,
                capturedAuthorization));
        server.start();

        try (var ignored = as(true)) {
            String cloudUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            String ollamaUrl = cloudUrl + "/v1";
            AiConfigService.View cloud = configService.save(new AiConfigSaveRequest(
                    "OPENAI_COMPATIBLE", true, cloudUrl, "mock-cloud",
                    "sk-cloud-secret-1234", false, "ollama-proxy-secret-9876", false, 30, 1000));

            assertEquals("OPENAI_COMPATIBLE", cloud.provider());
            assertTrue(cloud.apiKeyConfigured());
            assertEquals("sk-****1234", cloud.apiKeyMasked());
            assertTrue(cloud.ollamaApiKeyConfigured());
            assertEquals("oll****9876", cloud.ollamaApiKeyMasked());
            assertEquals("sk-cloud-secret-1234", properties.getApiKey());
            assertEquals("ollama-proxy-secret-9876", properties.getOllamaApiKey());

            AiConfigService.TestResult cloudTest = configService.test();
            assertTrue(cloudTest.ok(), cloudTest.message());
            assertEquals("Bearer sk-cloud-secret-1234", capturedAuthorization.get());

            // Switching mode preserves both credentials but uses only Ollama's own proxy key.
            AiConfigService.View ollama = configService.save(new AiConfigSaveRequest(
                    "OLLAMA", true, ollamaUrl, "llama3.2-vision",
                    null, false, null, false, 60, 2000));
            assertEquals("OLLAMA", ollama.provider());
            assertEquals("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions",
                    properties.endpoint());
            AiConfigService.TestResult ollamaTest = configService.test();
            assertTrue(ollamaTest.ok(), ollamaTest.message());
            assertEquals("Bearer ollama-proxy-secret-9876", capturedAuthorization.get());
            assertTrue(capturedBody.get().contains("llama3.2-vision"));
            assertEquals("sk-cloud-secret-1234", properties.getApiKey());

            // Ollama without an auth proxy key is still configured and emits no Authorization header.
            AiConfigService.View noOllamaKey = configService.save(new AiConfigSaveRequest(
                    "OLLAMA", true, ollamaUrl, "llama3.2-vision",
                    null, false, null, true, 60, 2000));
            assertFalse(noOllamaKey.ollamaApiKeyConfigured());
            assertTrue(properties.configured());
            AiConfigService.TestResult noKeyTest = configService.test();
            assertTrue(noKeyTest.ok(), noKeyTest.message());
            assertNull(capturedAuthorization.get());

            // Re-selecting cloud uses cloud credential only, never the locally configured key.
            AiConfigService.View switchedBack = configService.save(new AiConfigSaveRequest(
                    "OPENAI_COMPATIBLE", true, cloudUrl, "mock-cloud",
                    null, false, null, false, 30, 1000));
            assertTrue(switchedBack.apiKeyConfigured());
            AiConfigService.TestResult switchedBackTest = configService.test();
            assertTrue(switchedBackTest.ok(), switchedBackTest.message());
            assertEquals("Bearer sk-cloud-secret-1234", capturedAuthorization.get());

            // Startup bootstrap atomically restores the provider and both independent keys.
            properties.apply(new AiProperties.RuntimeConfig(false,
                    AiProperties.PROVIDER_OLLAMA, "http://invalid", "", "", "bad", 30, 1000));
            bootstrap.run(null);
            assertEquals(AiProperties.PROVIDER_OPENAI_COMPATIBLE, properties.snapshot().provider());
            assertEquals("sk-cloud-secret-1234", properties.getApiKey());
            assertEquals("", properties.getOllamaApiKey());
            assertEquals(30, properties.getTimeoutSeconds());
            assertEquals(1000, properties.getMaxTokens());
            assertNotNull(configService.get().updatedAt());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void v34MigrationDefaultsLegacyRowsToCloudCompatibleProvider() {
        jdbc.update("INSERT INTO sys_ai_config "
                        + "(id, enabled, base_url, api_key, model, timeout_seconds, max_tokens, deleted) "
                        + "VALUES (2, 1, 'https://api.deepseek.com', 'legacy-key', 'legacy-model', 60, 2000, 0)");
        assertEquals(AiProperties.PROVIDER_OPENAI_COMPATIBLE, jdbc.queryForObject(
                "SELECT provider FROM sys_ai_config WHERE id=2", String.class));
    }

    @Test
    void nonAdministratorCannotReadOrWriteAiConfig() {
        try (var ignored = as(false)) {
            BizException read = assertThrows(BizException.class, () -> configService.get());
            assertEquals(403, read.getCode());
            BizException write = assertThrows(BizException.class, () -> configService.save(
                    new AiConfigSaveRequest(AiProperties.PROVIDER_OPENAI_COMPATIBLE, true,
                            "https://api.deepseek.com", "deepseek-flash",
                            "sk-x", false, null, false, 30, 1000)));
            assertEquals(403, write.getCode());
        }
    }

    private void respond(HttpExchange exchange, AtomicReference<String> body,
                         AtomicReference<String> authorization) throws IOException {
        body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        byte[] response = ("{\"choices\":[{\"message\":{\"content\":"
                + "\"{\\\"ok\\\":true}\"},\"finish_reason\":\"stop\"}]}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
