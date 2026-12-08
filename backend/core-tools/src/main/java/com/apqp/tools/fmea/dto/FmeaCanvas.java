package com.apqp.tools.fmea.dto;

import com.apqp.tools.fmea.entity.FmeaHeader;

import java.util.List;
import java.util.Map;

public record FmeaCanvas(
        FmeaHeader header,
        List<StructureNodeView> structures,
        List<FmeaRowView> rows,
        List<FmeaRowLinkView> references,
        List<FmeaRelationLinkView> relations,
        Map<String, Long> apSummary
) {
}
