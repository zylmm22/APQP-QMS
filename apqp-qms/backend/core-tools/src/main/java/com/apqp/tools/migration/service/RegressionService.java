package com.apqp.tools.migration.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.msa.GrrCalculator;
import com.apqp.tools.migration.dto.RegressionReport;
import com.apqp.tools.spc.SpcCalculator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * 精度回归：用旧系统 JS 引擎算出的基准值（regression.json），
 * 校验新引擎 BigDecimal 实现的结果是否 100% 吻合（4 位小数）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegressionService {

    /**
     * 允许误差：新引擎对外只发布 4 位小数，因此判定标准是
     * 「新值四舍五入到 4 位小数后与旧引擎的未取整原值相差不超过半个末位」。
     * 旧系统对 cp/cpk 只发布 2 位，那条比对会被这条更宽的规则覆盖。
     */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.00005");

    private final SpcCalculator spcCalculator;
    private final GrrCalculator grrCalculator;
    private final ObjectMapper objectMapper;

    @Value("${apqp.migration.legacy-dir:../legacy-export}")
    private String legacyDir;

    public RegressionReport run() {
        Path file = Paths.get(legacyDir, "regression.json").toAbsolutePath().normalize();
        if (!Files.exists(file)) {
            throw new BizException("找不到回归基准文件：" + file
                    + "（请先运行 .migration/build-golden.js）");
        }
        JsonNode golden;
        try {
            golden = objectMapper.readTree(Files.readAllBytes(file));
        } catch (IOException exception) {
            throw new BizException("读取基准文件失败：" + exception.getMessage());
        }

        List<String> diffs = new ArrayList<>();
        String spcLine = compareSpc(golden.path("spc"), diffs);
        String msaLine = compareMsa(golden.path("msa"), diffs);
        return new RegressionReport(diffs.isEmpty(), spcLine, msaLine, diffs);
    }

    private String compareSpc(JsonNode node, List<String> diffs) {
        List<List<BigDecimal>> subgroups = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        int index = 0;
        for (JsonNode group : node.path("input").path("subgroups")) {
            List<BigDecimal> values = new ArrayList<>();
            group.forEach(value -> values.add(new BigDecimal(value.asText())));
            subgroups.add(values);
            labels.add("S" + (++index));
        }
        List<SpcCalculator.Subgroup> input = new ArrayList<>();
        for (int i = 0; i < subgroups.size(); i++) {
            input.add(new SpcCalculator.Subgroup(labels.get(i), subgroups.get(i)));
        }
        JsonNode input2 = node.path("input");
        SpcCalculator.Result result = spcCalculator.compute(
                input2.path("chartType").asText("XBAR-R"), input,
                new BigDecimal(input2.path("lsl").asText()),
                new BigDecimal(input2.path("usl").asText()),
                new BigDecimal("1.33"));

        JsonNode expected = node.path("expected");
        check(diffs, "SPC.Xbb", expected.path("xbb"), result.xbarChart().center());
        check(diffs, "SPC.Rb", expected.path("rb"), result.secondaryChart().center());
        check(diffs, "SPC.sigmaWithin", expected.path("sigmaWithin"), result.sigmaWithin());
        check(diffs, "SPC.sigmaOverall", expected.path("sigmaOverall"), result.sigmaOverall());
        check(diffs, "SPC.uclX", expected.path("uclX"), result.xbarChart().ucl());
        check(diffs, "SPC.lclX", expected.path("lclX"), result.xbarChart().lcl());
        check(diffs, "SPC.uclR", expected.path("uclR"), result.secondaryChart().ucl());
        check(diffs, "SPC.lclR", expected.path("lclR"), result.secondaryChart().lcl());
        check(diffs, "SPC.cp", expected.path("cp"), result.cp());
        check(diffs, "SPC.cpk", expected.path("cpk"), result.cpk());
        check(diffs, "SPC.ppk", expected.path("ppk"), result.ppk());
        return "Cpk 旧=" + expected.path("cpk").asText() + " 新=" + result.cpk()
                + "；sigmaWithin 旧=" + expected.path("sigmaWithin").asText()
                + " 新=" + result.sigmaWithin();
    }

    private String compareMsa(JsonNode node, List<String> diffs) {
        JsonNode input = node.path("input");
        List<List<List<BigDecimal>>> data = objectMapper.convertValue(
                input.path("data"), new tools.jackson.core.type.TypeReference<>() {
                });
        GrrCalculator.Result result = grrCalculator.compute(new GrrCalculator.Input(
                input.path("parts").asInt(), input.path("operators").asInt(),
                input.path("trials").asInt(), new BigDecimal(input.path("tolerance").asText()),
                data));
        JsonNode expected = node.path("expected");
        check(diffs, "MSA.EV", expected.path("ev"), result.ev());
        check(diffs, "MSA.AV", expected.path("av"), result.av());
        check(diffs, "MSA.GRR", expected.path("grr"), result.grr());
        check(diffs, "MSA.PV", expected.path("pv"), result.pv());
        check(diffs, "MSA.TV", expected.path("tv"), result.tv());
        check(diffs, "MSA.pctEV", expected.path("pctEv"), result.pctEv());
        check(diffs, "MSA.pctAV", expected.path("pctAv"), result.pctAv());
        check(diffs, "MSA.pctGRR", expected.path("pctGrr"), result.pctGrr());
        check(diffs, "MSA.pctTol", expected.path("pctTol"), result.pctTol());
        check(diffs, "MSA.pctOverall", expected.path("pctOverall"), result.pctOverall());
        if (expected.path("ndc").asInt() != result.ndc()) {
            diffs.add("MSA.ndc 旧=" + expected.path("ndc").asInt() + " 新=" + result.ndc());
        }
        if (!expected.path("judgment").asText("").isBlank()
                && !expected.path("judgment").asText().equals(result.judgment())) {
            diffs.add("MSA.judgment 旧=" + expected.path("judgment").asText()
                    + " 新=" + result.judgment());
        }
        return "GRR 旧=" + expected.path("grr").asText() + " 新=" + result.grr()
                + "；ndc 旧=" + expected.path("ndc").asInt() + " 新=" + result.ndc();
    }

    private void check(List<String> diffs, String label, JsonNode expected, BigDecimal actual) {
        if (expected.isMissingNode() || expected.isNull()) {
            return;
        }
        BigDecimal want = new BigDecimal(expected.asText());
        if (actual == null) {
            diffs.add(label + " 旧=" + want.toPlainString() + " 新=null");
            return;
        }
        BigDecimal published = actual.setScale(4, java.math.RoundingMode.HALF_UP);
        BigDecimal delta = want.subtract(published).abs();
        if (delta.compareTo(TOLERANCE) > 0) {
            diffs.add(label + " 旧=" + want.toPlainString() + " 新(4位)=" + published.toPlainString()
                    + " 差=" + delta.toPlainString());
        }
    }
}
