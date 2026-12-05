package com.apqp.tools.apqp.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.apqp.dto.FormSchema;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表单数据装配、校验与完整度计算。
 *
 * <p>数据格式：{@code {"fields":{k:v},"tables":{k:[{col:v}]},"sign":{k:v}}}，
 * 字段与列的 key 由模板定义，前后端共用同一份 schema。</p>
 */
@Service
@RequiredArgsConstructor
public class FormDataBinder {

    private final ObjectMapper objectMapper;

    public record Completeness(int filled, int total, int percent, List<String> missing) {
    }

    /**
     * 把请求体装配成 JSON 字符串。
     *
     * <p>请求未携带 fields / tables（null）时沿用 {@code oldJson} 里的内容：
     * 部分保存（例如只改一句话结论）不应把已录入的整份表单清空；
     * 显式传空对象或空数组才表示清空。</p>
     */
    public String build(FormSchema schema,
                        Map<String, String> fields,
                        Map<String, List<Map<String, String>>> tables,
                        Map<String, String> sign,
                        String oldJson) {
        ObjectNode root = objectMapper.createObjectNode();
        JsonNode previous = parse(oldJson);

        if (fields == null && previous.get("fields") instanceof ObjectNode previousFields) {
            root.set("fields", previousFields);
        } else {
            ObjectNode fieldNode = root.putObject("fields");
            if (fields != null) {
                fields.forEach((key, value) -> fieldNode.put(key, value == null ? "" : value));
            }
        }

        if (tables == null && previous.get("tables") instanceof ObjectNode previousTables) {
            root.set("tables", previousTables);
        } else {
            ObjectNode tableNode = root.putObject("tables");
            if (tables != null) {
                tables.forEach((key, rows) -> {
                    var array = tableNode.putArray(key);
                    if (rows == null) {
                        return;
                    }
                    for (Map<String, String> row : rows) {
                        ObjectNode rowNode = array.addObject();
                        if (row == null) {
                            continue;
                        }
                        row.forEach((column, value) -> rowNode.put(column, value == null ? "" : value));
                    }
                });
            }
        }

        ObjectNode signNode = root.putObject("sign");
        if (sign != null) {
            sign.forEach((key, value) -> signNode.put(key, value == null ? "" : value));
        }

        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception exception) {
            throw new BizException("表单数据序列化失败：" + exception.getMessage());
        }
    }

    /**
     * 保存时保留同步元数据。
     *
     * <p>{@link #build} 只写 fields / tables / sign，普通保存会把 {@code _sync}
     * 冲掉；而「上次从哪个工具同步、什么时候同步」是判断数据是否过期的依据，
     * 不能因为用户改了错别字就丢失。</p>
     */
    public String preserveSync(String oldJson, String newJson) {
        JsonNode oldRoot = parse(oldJson);
        if (!oldRoot.has("_sync")) {
            return newJson;
        }
        JsonNode newRoot = parse(newJson);
        if (newRoot instanceof ObjectNode objectNode) {
            objectNode.set("_sync", oldRoot.get("_sync"));
            try {
                return objectMapper.writeValueAsString(objectNode);
            } catch (Exception exception) {
                return newJson;
            }
        }
        return newJson;
    }

    /** 解析已存数据；空值返回空结构而不是 null，前端无需判空。 */
    public JsonNode parse(String dataJson) {
        if (dataJson == null || dataJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(dataJson);
        } catch (Exception exception) {
            return objectMapper.createObjectNode();
        }
    }

    /**
     * 必填校验：required 字段必须有值；required 表格至少一行有效数据，
     * 若模板声明 requireAllRows 则每一行都必须判定。
     * 行「有效」指该行至少有一个非固定列的非空单元格——预置的标准条目不算填写。
     */
    public void validate(FormSchema schema, String dataJson) {
        List<String> missing = new ArrayList<>();
        JsonNode root = parse(dataJson);
        JsonNode fields = root.path("fields");
        JsonNode tables = root.path("tables");

        for (FormSchema.Section section : schema.getSections()) {
            if ("fields".equals(section.getType())) {
                for (FormSchema.Field field : section.getFields()) {
                    if (!field.isRequired()) {
                        continue;
                    }
                    String value = fields.path(field.getK()).asText("");
                    if (value.isBlank()) {
                        missing.add(section.getTitle() + " · " + field.getLabel());
                    }
                }
            } else if ("table".equals(section.getType())) {
                missing.addAll(tableGaps(section, tables));
            }
        }

        if (!missing.isEmpty()) {
            throw new BizException("以下必填项未完成，无法提交：" + String.join("；", missing));
        }
    }

    /** 完整度：必填字段 + 必填表格，用于列表进度与门径评审提示。 */
    public Completeness completeness(FormSchema schema, String dataJson) {
        JsonNode root = parse(dataJson);
        JsonNode fields = root.path("fields");
        JsonNode tables = root.path("tables");
        List<String> missing = new ArrayList<>();
        int filled = 0;
        int total = 0;

        for (FormSchema.Section section : schema.getSections()) {
            if ("fields".equals(section.getType())) {
                for (FormSchema.Field field : section.getFields()) {
                    if (!field.isRequired()) {
                        continue;
                    }
                    total++;
                    if (!fields.path(field.getK()).asText("").isBlank()) {
                        filled++;
                    } else {
                        missing.add(field.getLabel());
                    }
                }
            } else if ("table".equals(section.getType()) && section.isRequired()) {
                List<JsonNode> rows = rowsFor(section, tables);
                if (section.isRequireAllRows()) {
                    // 逐行判定的清单：每一行都是一项必填
                    total += rows.size();
                    for (int index = 0; index < rows.size(); index++) {
                        if (rowFilled(rows.get(index), section, index)) {
                            filled++;
                        } else {
                            missing.add(rowLabel(section, rows.get(index), index));
                        }
                    }
                } else {
                    total++;
                    if (anyRowFilled(section, rows)) {
                        filled++;
                    } else {
                        missing.add(section.getTitle());
                    }
                }
            }
        }

        int percent = total == 0 ? 100 : Math.round(filled * 100f / total);
        return new Completeness(filled, total, percent, missing);
    }

    /** 表格未完成项：要么至少一行有效，要么每行都判定。 */
    private List<String> tableGaps(FormSchema.Section section, JsonNode tables) {
        if (!section.isRequired()) {
            return List.of();
        }
        List<JsonNode> rows = rowsFor(section, tables);
        if (!section.isRequireAllRows()) {
            return anyRowFilled(section, rows)
                    ? List.of()
                    : List.of(section.getTitle() + "（至少填写一行）");
        }
        List<String> gaps = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            if (!rowFilled(rows.get(index), section, index)) {
                gaps.add(rowLabel(section, rows.get(index), index));
            }
        }
        return gaps;
    }

    private boolean anyRowFilled(FormSchema.Section section, List<JsonNode> rows) {
        for (int index = 0; index < rows.size(); index++) {
            if (rowFilled(rows.get(index), section, index)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 导出用：返回已解析的行（未填写时用模板预置行铺开），并按模板列顺序取值。
     * 导出必须包含标准条目，否则打印出来是空表。
     */
    public List<Map<String, String>> resolvedRows(FormSchema.Section section, String dataJson) {
        JsonNode tables = parse(dataJson).path("tables");
        List<Map<String, String>> result = new ArrayList<>();
        for (JsonNode node : rowsFor(section, tables)) {
            Map<String, String> row = new LinkedHashMap<>();
            for (FormSchema.Column column : section.getColumns()) {
                row.put(column.getK(), node.path(column.getK()).asText(""));
            }
            result.add(row);
        }
        return result;
    }

    /** 导出用：单个字段的值，未填返回空串。 */
    public String fieldValue(String dataJson, String key) {
        return parse(dataJson).path("fields").path(key).asText("");
    }

    /** 导出用：签署栏的值（role0 / date0 …），未填返回空串。 */
    public String signValue(String dataJson, String key) {
        return parse(dataJson).path("sign").path(key).asText("");
    }

    /** 已存行；若尚未填写，用模板的预置行代替。 */
    private List<JsonNode> rowsFor(FormSchema.Section section, JsonNode tables) {
        JsonNode node = tables.path(section.getKey());
        List<JsonNode> rows = new ArrayList<>();
        if (node.isArray()) {
            node.forEach(rows::add);
        }
        if (rows.isEmpty() && section.getDefaultRows() != null) {
            for (Map<String, String> row : section.getDefaultRows()) {
                rows.add(objectMapper.valueToTree(row));
            }
        }
        return rows;
    }

    /**
     * 该行是否已判定。预置行只看「非模板列」——标准条目与预置基线文本都是模板给的，
     * 不算填写；用户自己追加的行没有预置内容，全部列都算。
     */
    private boolean rowFilled(JsonNode row, FormSchema.Section section, int index) {
        if (row == null || !row.isObject()) {
            return false;
        }
        if (section.getColumns() == null || section.getColumns().isEmpty()) {
            return rowIsFilled(row);
        }
        boolean preset = index < (section.getDefaultRows() == null ? 0 : section.getDefaultRows().size());
        for (FormSchema.Column column : section.getColumns()) {
            if ((column.isFixed() || column.isPrefilled()) && preset) {
                continue;
            }
            if (!row.path(column.getK()).asText("").isBlank()) {
                return true;
            }
        }
        return false;
    }

    private String rowLabel(FormSchema.Section section, JsonNode row, int index) {
        for (FormSchema.Column column : section.getColumns()) {
            if (column.isFixed()) {
                String value = row.path(column.getK()).asText("");
                if (!value.isBlank()) {
                    return section.getTitle() + " · " + value;
                }
            }
        }
        return section.getTitle() + " · 第" + (index + 1) + "行";
    }

    /** 返回字段与表格的纯文本摘要，用于导出或列表显示。 */
    public Map<String, String> flatten(FormSchema schema, String dataJson) {
        Map<String, String> result = new LinkedHashMap<>();
        JsonNode root = parse(dataJson);
        JsonNode fields = root.path("fields");
        for (FormSchema.Section section : schema.getSections()) {
            if ("fields".equals(section.getType())) {
                for (FormSchema.Field field : section.getFields()) {
                    String value = fields.path(field.getK()).asText("");
                    if (!value.isBlank()) {
                        result.put(section.getTitle() + " · " + field.getLabel(), value);
                    }
                }
            }
        }
        return result;
    }

    /** 取表格数据为行对象列表，供报表/导出使用。 */
    public List<Map<String, String>> tableRows(String dataJson, String tableKey) {
        JsonNode rows = parse(dataJson).path("tables").path(tableKey);
        if (!rows.isArray()) {
            return List.of();
        }
        List<Map<String, String>> result = new ArrayList<>();
        for (JsonNode row : rows) {
            if (!rowIsFilled(row)) {
                continue;
            }
            Map<String, String> map = new LinkedHashMap<>();
            row.properties().forEach(entry -> map.put(entry.getKey(), entry.getValue().asText("")));
            result.add(map);
        }
        return result;
    }

    private boolean rowIsFilled(JsonNode row) {
        if (row == null || !row.isObject()) {
            return false;
        }
        var iterator = row.properties().iterator();
        while (iterator.hasNext()) {
            if (!iterator.next().getValue().asText("").isBlank()) {
                return true;
            }
        }
        return false;
    }

    /** 兼容旧数据：把纯文本 content 当作 fields.content。 */
    public String legacyContent(String dataJson) {
        JsonNode root = parse(dataJson);
        return root.path("fields").path("content").asText("");
    }

    public Map<String, Object> asMap(String dataJson) {
        try {
            return objectMapper.readValue(dataJson == null ? "{}" : dataJson,
                    new TypeReference<Map<String, Object>>() {
                    });
        } catch (Exception exception) {
            return Map.of();
        }
    }
}
