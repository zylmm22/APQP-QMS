package com.apqp.tools.spc.export;

import com.apqp.tools.spc.AttributeCalculator;
import com.apqp.tools.spc.SpcCalculator;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 把控制图画成 PNG，供 Word / Excel 报告嵌入。
 *
 * <p>用 JDK 自带的 Java2D，不引绘图库：报告里的图只需要「点线 + 三条控制限 + 判异标红」，
 * 引一个 JFreeChart 会让 jar 多出几 MB，还得管字体与依赖冲突。
 * 配色跟页面上的 ECharts 图保持一致，打印出来和屏幕上看到的是同一张图。</p>
 */
public final class SpcChartRenderer {

    private static final Color BG = Color.WHITE;
    private static final Color AXIS = new Color(0x94A3B8);
    private static final Color GRID = new Color(0xE2E8F0);
    private static final Color LINE = new Color(0x2563EB);
    private static final Color DANGER = new Color(0xDC2626);
    private static final Color SUCCESS = new Color(0x16A34A);
    private static final Color TEXT = new Color(0x0F172A);
    private static final Color MUTED = new Color(0x64748B);

    private static final int WIDTH = 1200;
    private static final int HEIGHT = 470;
    private static final int PAD_LEFT = 92;
    private static final int PAD_RIGHT = 126;
    private static final int PAD_TOP = 58;
    private static final int PAD_BOTTOM = 60;

    /**
     * 报告里有中文标题（「X̄ 图」「移动极差 MR 图」），必须挑一个装了中文字形的字体，
     * 否则导出图里的中文会变成方框。按 Windows / Linux 常见字体依次探测。
     */
    private static final String FONT_FAMILY = pickFont();

    private SpcChartRenderer() {
    }

    private static String pickFont() {
        String[] candidates = {"Microsoft YaHei", "微软雅黑", "SimHei", "Noto Sans CJK SC",
                "Source Han Sans SC", "WenQuanYi Micro Hei", "SansSerif"};
        java.util.Set<String> available = new java.util.HashSet<>(
                java.util.Arrays.asList(java.awt.GraphicsEnvironment
                        .getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String candidate : candidates) {
            if (available.contains(candidate)) {
                return candidate;
            }
        }
        return Font.SANS_SERIF;
    }

    private static Font font(int size, boolean bold) {
        return new Font(FONT_FAMILY, bold ? Font.BOLD : Font.PLAIN, size);
    }

    /** 主图（X̄ / 单值）。±1σ / ±2σ 分区带按均值图自身的 σ 画。 */
    public static byte[] renderMain(SpcCalculator.Result result) {
        int n = Math.max(1, result.subgroupSize());
        BigDecimal sigma = result.sigmaWithin() == null ? null
                : result.sigmaWithin().divide(BigDecimal.valueOf(Math.sqrt(n)), 10,
                java.math.RoundingMode.HALF_UP);
        return render(result.xbarChart(), result.decimals(), true, sigma);
    }

    /** 副图（R / S / MR）。 */
    public static byte[] renderSecondary(SpcCalculator.Result result) {
        return render(result.secondaryChart(), result.decimals(), false);
    }

    /** 计数型（P / NP / C / U）：结构不同，这里转换成统一的点序列再画。 */
    public static byte[] renderAttribute(AttributeCalculator.Result result) {
        AttributeCalculator.ChartSeries chart = result.chart();
        List<SpcCalculator.Point> points = new ArrayList<>();
        for (AttributeCalculator.Point point : chart.points()) {
            points.add(new SpcCalculator.Point(point.index(), point.label(), point.value(),
                    point.violated(), point.reason()));
        }
        SpcCalculator.ChartSeries series = new SpcCalculator.ChartSeries(
                chart.title(), null, points, chart.center(), chart.ucl(), chart.lcl());
        return render(series, 4, true);
    }

    /**
     * @param series       控制图数据
     * @param decimals     显示位数
     * @param highlight    是否标出判异点（副图不标，避免误读）
     */
    public static byte[] render(SpcCalculator.ChartSeries series, int decimals, boolean highlight) {
        return render(series, decimals, highlight, null);
    }

    /**
     * @param zoneSigma 画 ±1σ / ±2σ 浅色分区带用的 σ；为空则不画（副图不画，
     *                  它的分布不满足 ±σ 分区的前提）
     */
    public static byte[] render(SpcCalculator.ChartSeries series, int decimals, boolean highlight,
                                BigDecimal zoneSigma) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(BG);
            g.fillRect(0, 0, WIDTH, HEIGHT);

            List<SpcCalculator.Point> points = series.points();
            if (points == null || points.isEmpty()) {
                drawText(g, "暂无数据", WIDTH / 2 - 24, HEIGHT / 2, 16, MUTED, true);
                return toPng(image);
            }

            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            for (SpcCalculator.Point point : points) {
                double value = point.value() == null ? 0 : point.value().doubleValue();
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
            for (BigDecimal bound : new BigDecimal[]{series.ucl(), series.lcl(), series.center()}) {
                if (bound != null) {
                    min = Math.min(min, bound.doubleValue());
                    max = Math.max(max, bound.doubleValue());
                }
            }
            if (max - min < 1e-9) {
                min -= 1;
                max += 1;
            }
            double padding = (max - min) * 0.10;
            min -= padding;
            max += padding;

            int plotW = WIDTH - PAD_LEFT - PAD_RIGHT;
            int plotH = HEIGHT - PAD_TOP - PAD_BOTTOM;
            double stepX = points.size() > 1 ? (double) plotW / (points.size() - 1) : plotW;

            // 标题与副标题
            drawText(g, series.title(), PAD_LEFT, 28, 15, TEXT, true);
            drawText(g, "CL " + fmt(series.center(), decimals)
                    + "    UCL " + fmt(series.ucl(), decimals)
                    + "    LCL " + fmt(series.lcl(), decimals),
                    WIDTH - PAD_RIGHT, 28, 11, MUTED, false, true);

            // ±1σ / ±2σ 分区带：极浅的底色，先画，网格压在上面。
            // 打印成黑白也能靠灰阶读出判异区间。
            if (zoneSigma != null && zoneSigma.signum() > 0 && series.center() != null) {
                BigDecimal twoSigma = zoneSigma.multiply(BigDecimal.valueOf(2));
                BigDecimal oneSigma = zoneSigma;
                int yUpper2 = plotY(series.center().add(twoSigma).doubleValue(), min, max, plotH);
                int yLower2 = plotY(series.center().subtract(twoSigma).doubleValue(), min, max, plotH);
                int yUpper1 = plotY(series.center().add(oneSigma).doubleValue(), min, max, plotH);
                int yLower1 = plotY(series.center().subtract(oneSigma).doubleValue(), min, max, plotH);
                g.setColor(new Color(0xF8FAFC));
                g.fillRect(PAD_LEFT, yUpper2, plotW, Math.max(0, yLower2 - yUpper2));
                g.setColor(new Color(0xF1F5F9));
                g.fillRect(PAD_LEFT, yUpper1, plotW, Math.max(0, yLower1 - yUpper1));
                g.setColor(new Color(0xE2E8F0));
                g.setStroke(new BasicStroke(0.8f));
                for (int y : new int[]{yUpper2, yLower2, yUpper1, yLower1}) {
                    g.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
                }
            }

            // 横向网格 + 纵轴刻度
            g.setFont(font(10, false));
            int ticks = 5;
            for (int i = 0; i <= ticks; i++) {
                double value = min + (max - min) * i / ticks;
                int y = plotY(value, min, max, plotH);
                g.setColor(GRID);
                g.setStroke(new BasicStroke(1f));
                g.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
                g.setColor(MUTED);
                String label = String.format("%." + Math.max(0, Math.min(6, decimals)) + "f", value);
                int textWidth = g.getFontMetrics().stringWidth(label);
                g.drawString(label, PAD_LEFT - textWidth - 8, y + 3);
            }

            // 控制限
            if (series.ucl() != null) {
                drawLimit(g, plotY(series.ucl().doubleValue(), min, max, plotH), plotW,
                        DANGER, "UCL " + fmt(series.ucl(), decimals), true);
            }
            if (series.center() != null) {
                drawLimit(g, plotY(series.center().doubleValue(), min, max, plotH), plotW,
                        SUCCESS, "CL " + fmt(series.center(), decimals), false);
            }
            if (series.lcl() != null) {
                drawLimit(g, plotY(series.lcl().doubleValue(), min, max, plotH), plotW,
                        DANGER, "LCL " + fmt(series.lcl(), decimals), true);
            }

            // 数据折线
            Path2D path = new Path2D.Double();
            for (int i = 0; i < points.size(); i++) {
                double x = PAD_LEFT + stepX * i;
                double y = plotY(points.get(i).value() == null ? 0 : points.get(i).value().doubleValue(),
                        min, max, plotH);
                if (i == 0) {
                    path.moveTo(x, y);
                } else {
                    path.lineTo(x, y);
                }
            }
            g.setColor(LINE);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path);

            // 数据点：判异的点标红并加一个字圈，黑白打印也能识别
            for (int i = 0; i < points.size(); i++) {
                SpcCalculator.Point point = points.get(i);
                double x = PAD_LEFT + stepX * i;
                double y = plotY(point.value() == null ? 0 : point.value().doubleValue(),
                        min, max, plotH);
                boolean violated = highlight && point.violated();
                g.setColor(violated ? DANGER : BG);
                g.fillOval((int) x - 4, (int) y - 4, 8, 8);
                g.setColor(violated ? DANGER : LINE);
                g.setStroke(new BasicStroke(1.4f));
                g.drawOval((int) x - 4, (int) y - 4, 8, 8);
            }

            // X 轴
            g.setColor(AXIS);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(PAD_LEFT, PAD_TOP, PAD_LEFT, PAD_TOP + plotH);
            g.drawLine(PAD_LEFT, PAD_TOP + plotH, PAD_LEFT + plotW, PAD_TOP + plotH);

            // X 轴标签：点太多时隔几个标一个，避免糊成一片
            g.setColor(MUTED);
            g.setFont(font(10, false));
            int labelStep = Math.max(1, points.size() / 12);
            for (int i = 0; i < points.size(); i += labelStep) {
                String label = points.get(i).label();
                int width = g.getFontMetrics().stringWidth(label);
                g.drawString(label, (int) (PAD_LEFT + stepX * i) - width / 2, PAD_TOP + plotH + 18);
            }

            if (highlight) {
                long violated = points.stream().filter(SpcCalculator.Point::violated).count();
                g.setColor(violated > 0 ? DANGER : MUTED);
                g.setFont(font(11, false));
                g.drawString(violated > 0 ? "判异点 " + violated + " 处（红色）" : "无判异点",
                        PAD_LEFT, HEIGHT - 14);
            }
            return toPng(image);
        } finally {
            g.dispose();
        }
    }

    private static int plotY(double value, double min, double max, int plotH) {
        double ratio = (value - min) / (max - min);
        return PAD_TOP + (int) Math.round(plotH - ratio * plotH);
    }

    private static void drawLimit(Graphics2D g, int y, int plotW, Color color,
                                  String label, boolean dashed) {
        g.setColor(color);
        g.setStroke(dashed
                ? new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                new float[]{6f, 5f}, 0f)
                : new BasicStroke(1.4f));
        g.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
        g.setFont(font(10, false));
        g.drawString(label, PAD_LEFT + plotW + 8, y + 4);
    }

    private static void drawText(Graphics2D g, String text, int x, int y, int size,
                                 Color color, boolean bold) {
        drawText(g, text, x, y, size, color, bold, false);
    }

    private static void drawText(Graphics2D g, String text, int x, int y, int size,
                                 Color color, boolean bold, boolean rightAlign) {
        g.setFont(font(size, bold));
        g.setColor(color);
        int width = rightAlign ? g.getFontMetrics().stringWidth(text) : 0;
        g.drawString(text, x - width, y);
    }

    private static String fmt(BigDecimal value, int decimals) {
        if (value == null) {
            return "—";
        }
        return value.setScale(Math.max(0, Math.min(6, decimals)),
                java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static byte[] toPng(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("控制图渲染失败：" + exception.getMessage(), exception);
        }
    }
}
