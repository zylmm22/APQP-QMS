package com.apqp.tools.ai;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiVisionServiceJsonTests {

    private final AiVisionService service = new AiVisionService(null,
            JsonMapper.builder().build());

    @Test
    void parsesMarkdownFencedObjectAndToleratesTrailingComma() {
        JsonNode result = service.parseJson("""
                结果如下：
                ```json
                {"functions":[{"functionName":"密封冷却液","severity":8,},]}
                ```
                请工程师复核。
                """);

        assertEquals("密封冷却液", result.path("functions").path(0).path("functionName").asText());
        assertEquals(8, result.path("functions").path(0).path("severity").asInt());
    }

    @Test
    void parsesTopLevelJsonArrayWithoutMarkdown() {
        JsonNode result = service.parseJson("""
                前缀说明
                [{"causeType":"MACHINE","occurrence":3},{"causeType":"METHOD","occurrence":4}]
                后缀说明
                """);

        assertTrue(result.isArray());
        assertEquals(2, result.size());
        assertEquals("METHOD", result.get(1).path("causeType").asText());
    }
}
