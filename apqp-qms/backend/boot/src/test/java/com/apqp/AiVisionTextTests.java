package com.apqp;

import com.apqp.tools.ai.AiProperties;
import com.apqp.tools.ai.AiVisionService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiVisionTextTests {

    @Test
    void textCompletionUsesOpenAiCompatibleMessageAndParsesJson() throws Exception {
        AtomicReference<String> captured = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> respond(exchange, captured, authorization));
        server.start();
        try {
            AiProperties properties = properties(server, AiProperties.PROVIDER_OPENAI_COMPATIBLE);
            properties.setApiKey("test-key");
            AiVisionService service = new AiVisionService(properties, JsonMapper.builder().build());

            JsonNode result = service.complete("请输出候选");

            assertTrue(result.path("nodes").isArray());
            assertEquals("Bearer test-key", authorization.get());
            assertTrue(captured.get().contains("请输出候选"));
            assertTrue(captured.get().contains("\"role\":\"user\""));
            assertFalse(captured.get().contains("image_url"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void ollamaSupportsTextAndBase64VisionWithoutLeakingCloudCredential() throws Exception {
        AtomicReference<String> captured = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> respond(exchange, captured, authorization));
        server.start();
        try {
            AiProperties properties = properties(server, AiProperties.PROVIDER_OLLAMA);
            properties.setApiKey("cloud-key-must-not-leak");
            properties.setOllamaApiKey("");
            AiVisionService service = new AiVisionService(properties, JsonMapper.builder().build());

            assertTrue(properties.configured(), "Ollama does not require an API key");
            assertTrue(service.complete("local text prompt").path("nodes").isArray());
            assertNull(authorization.get(), "Ollama without proxy key must not receive Authorization");
            assertTrue(captured.get().contains("local text prompt"));

            String imageDataUrl = "data:" + "image/png;base64," + "QUFBQQ==";
            service.recognize(imageDataUrl, "recognize image");
            assertNull(authorization.get(), "cloud API key must not leak to Ollama");
            assertTrue(captured.get().contains("image_url"));
            assertTrue(captured.get().contains("QUFBQQ=="));
        } finally {
            server.stop(0);
        }
    }

    private AiProperties properties(HttpServer server, String provider) {
        AiProperties properties = new AiProperties();
        properties.setEnabled(true);
        properties.setProvider(provider);
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort()
                + (AiProperties.PROVIDER_OLLAMA.equals(provider) ? "/v1/" : ""));
        properties.setModel("mock-model");
        properties.setMaxTokens(1000);
        properties.setTimeoutSeconds(30);
        return properties;
    }

    private void respond(HttpExchange exchange, AtomicReference<String> body,
                         AtomicReference<String> authorization) throws IOException {
        body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        byte[] response = ("{\"choices\":[{\"message\":{\"content\":"
                + "\"{\\\"nodes\\\":[]}\"},\"finish_reason\":\"stop\"}]}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
