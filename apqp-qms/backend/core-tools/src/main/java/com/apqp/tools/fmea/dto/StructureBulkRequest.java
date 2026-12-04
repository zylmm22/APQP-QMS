package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * AI 识别结果确认后批量建结构树。
 *
 * <p>parentIndex 指向同批节点的下标，服务端按依赖顺序插入；
 * 这样前端不用先把父节点建完再逐个建子节点。</p>
 */
public record StructureBulkRequest(@NotEmpty @Valid List<Node> nodes) {

    public record Node(String name, String nodeType, Integer parentIndex,
                       Double posX, Double posY) {
    }
}
