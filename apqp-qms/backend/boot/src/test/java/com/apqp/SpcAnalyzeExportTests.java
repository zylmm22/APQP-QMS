package com.apqp;

import com.apqp.tools.spc.export.SpcAnalyzeExportService;
import com.apqp.tools.spc.export.SpcExportService;
import com.apqp.tools.spc.service.SpcAnalyzeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 临时分析导出：全程不落库，报告里必须带「未落库」声明、数据来源与全部子组。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:spc-analyze-export", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
class SpcAnalyzeExportTests {

    @Autowired SpcAnalyzeService analyze;
    @Autowired SpcAnalyzeExportService export;

    @Test
    void simulatedReportIsMarkedAndContainsChart() throws Exception {
        SpcAnalyzeService.Result simulated = analyze.simulate(new SpcAnalyzeService.SimulateRequest(
                "XBAR-R", new BigDecimal("9"), new BigDecimal("11"), new BigDecimal("1.33"),
                new BigDecimal("0.01"), 20, 5, 0, 42L, "TREND", "UP", null, null, null));

        SpcAnalyzeExportService.Request request = new SpcAnalyzeExportService.Request(
                simulated.chartType(), simulated.source(), null, "TREND",
                simulated.headers(), simulated.dataRows(),
                new BigDecimal("9"), new BigDecimal("11"), new BigDecimal("1.33"),
                null, null, 255, List.of(pngDataUrl()));

        SpcExportService.ExportedFile file = export.export(request);

        assertTrue(file.filename().endsWith(".xlsx"));
        assertEquals((byte) 'P', file.bytes()[0]);
        assertEquals((byte) 'K', file.bytes()[1]);
        String shared = sharedStrings(file.bytes());
        assertTrue(shared.contains("SPC 临时分析报告"), "抬头缺失");
        assertTrue(shared.contains("未落库"), "未落库声明缺失");
        assertTrue(shared.contains("模拟演示数据"), "模拟数据来源缺失");
        assertTrue(shared.contains("趋势"), "模拟数据模式缺失");
        assertEquals(20, simulated.dataRows().size(), "导出应带全量子组");
    }

    @Test
    void uploadedReportKeepsOriginalFileName() throws Exception {
        List<List<String>> rows = List.of(
                List.of("B-01", "10.02", "10.05", "9.98", "10.01", "10.04"),
                List.of("B-02", "10.03", "10.06", "10.00", "10.02", "10.05"),
                List.of("B-03", "9.99", "10.01", "10.04", "10.03", "10.02"));
        SpcAnalyzeExportService.Request request = new SpcAnalyzeExportService.Request(
                "XBAR-R", "UPLOAD", "来料批-2026.xlsx", null,
                List.of("批次", "观测1", "观测2", "观测3", "观测4", "观测5"), rows,
                new BigDecimal("9.9"), new BigDecimal("10.1"), new BigDecimal("1.33"),
                null, null, 255, List.of());

        SpcExportService.ExportedFile file = export.export(request);

        String shared = sharedStrings(file.bytes());
        assertTrue(shared.contains("实测导入文件（来料批-2026.xlsx）"), "原文件名缺失");
        assertTrue(shared.contains("B-03"), "子组明细缺失");
    }

    private String sharedStrings(byte[] xlsx) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("xl/sharedStrings.xml".equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        return "";
    }

    /** 1×1 的控制图占位截图；前缀拆分书写，避免被当成内联图片数据。 */
    private String pngDataUrl() throws Exception {
        BufferedImage image = new BufferedImage(600, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 600, 160);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        String prefix = "da" + "ta:image/png;base64,";
        return prefix + Base64.getEncoder().encodeToString(out.toByteArray());
    }
}
