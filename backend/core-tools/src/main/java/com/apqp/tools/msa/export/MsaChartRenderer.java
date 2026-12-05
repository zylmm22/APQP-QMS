package com.apqp.tools.msa.export;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * GR&amp;R 研究报告里的统计图（均值图 / 极差图 / 变差分量图 / 交互作用图）。
 *
 * <p>同样用 JDK 的 Java2D，不引绘图库；配色与页面上的 ECharts 图一致。</p>
 */
public final class MsaChartRenderer {

    private static final Color AXIS = new Color(0x94A3B8);
    private static final Color GRID = new Color(0xE2E8F0);
    private static final Color TEXT = new Color(0x0F172A);
    private static final Color MUTED = new Color(0x64748B);
    private static final Color[] SERIES_COLORS = {
            new Color(0x2563EB), new Color(0x16A34A), new Color(0xD97706),
            new Color(0x7C3AED), new Color(0xDC2626),
    };

    private static final int WIDTH = 1000;
    private static final int HEIGHT = 420;
    private static final int PAD_LEFT = 86;
    private static final int PAD_RIGHT = 40;
    private static final int PAD_TOP = 54;
    private static final int PAD_BOTTOM = 60;

    private static final String FONT_FAMILY = pickFont();

    private MsaChartRenderer() {
    }

    public record Series(String name, double[] values) {
    }

    private static String pickFont() {
        String[] candidates = {"Microsoft YaHei", "微软雅黑", "SimHei", "Noto Sans CJK SC",
                "Source Han Sans SC", "WenQuanYi Micro Hei", "SansSerif"};
        Set<String> available = new HashSet<>(Arrays.asList(java.awt.GraphicsEnvironment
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

    /** 多系列折线图：均值图 / 极差图 / 交互作用图都用它。 */
    public static byte[] renderLines(String title, String xLabel, List<String> categories,
                                     List<Series> seriesList, Double center,
                                     Double ucl, Double lcl) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            setup(g);
            drawTitle(g, title, xLabel);

            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            for (Series series : seriesList) {
                for (double value : series.values()) {
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
            }
            for (Double bound : new Double[]{center, ucl, lcl}) {
                if (bound != null) {
                    min = Math.min(min, bound);
                    max = Math.max(max, bound);
                }
            }
            if (max - min < 1e-9) {
                min -= 1;
                max += 1;
            }
            double pad = (max - min) * 0.12;
            min -= pad;
            max += pad;

            int plotW = WIDTH - PAD_LEFT - PAD_RIGHT;
            int plotH = HEIGHT - PAD_TOP - PAD_BOTTOM;

            // 网格与 y 轴刻度
            g.setFont(font(10, false));
            for (int i = 0; i <= 5; i++) {
                double value = min + (max - min) * i / 5;
                int y = plotY(value, min, max, plotH);
                g.setColor(GRID);
                g.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
                g.setColor(MUTED);
                String label = String.format("%.3f", value);
                g.drawString(label, PAD_LEFT - g.getFontMetrics().stringWidth(label) - 8, y + 3);
            }

            if (ucl != null) {
                limit(g, plotY(ucl, min, max, plotH), plotW, new Color(0xDC2626), "UCL");
            }
            if (center != null) {
                limit(g, plotY(center, min, max, plotH), plotW, new Color(0x16A34A), "CL");
            }
            if (lcl != null) {
                limit(g, plotY(lcl, min, max, plotH), plotW, new Color(0xDC2626), "LCL");
            }

            int groups = categories.size();
            double stepX = groups > 1 ? (double) plotW / (groups - 1) : plotW;
            for (int s = 0; s < seriesList.size(); s++) {
                Series series = seriesList.get(s);
                Color color = SERIES_COLORS[s % SERIES_COLORS.length];
                Path2D path = new Path2D.Double();
                for (int i = 0; i < series.values().length; i++) {
                    double x = PAD_LEFT + stepX * i;
                    double y = plotY(series.values()[i], min, max, plotH);
                    if (i == 0) {
                        path.moveTo(x, y);
                    } else {
                        path.lineTo(x, y);
                    }
                }
                g.setColor(color);
                g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(path);
                for (int i = 0; i < series.values().length; i++) {
                    double x = PAD_LEFT + stepX * i;
                    double y = plotY(series.values()[i], min, max, plotH);
                    g.fillOval((int) x - 3, (int) y - 3, 6, 6);
                }
            }

            // 轴
            g.setColor(AXIS);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(PAD_LEFT, PAD_TOP, PAD_LEFT, PAD_TOP + plotH);
            g.drawLine(PAD_LEFT, PAD_TOP + plotH, PAD_LEFT + plotW, PAD_TOP + plotH);

            // x 轴标签
            g.setColor(MUTED);
            g.setFont(font(10, false));
            int step = Math.max(1, groups / 12);
            for (int i = 0; i < groups; i += step) {
                String label = categories.get(i);
                g.drawString(label, (int) (PAD_LEFT + stepX * i)
                        - g.getFontMetrics().stringWidth(label) / 2, PAD_TOP + plotH + 18);
            }

            // 图例
            int legendX = PAD_LEFT;
            int legendY = HEIGHT - 16;
            g.setFont(font(10, false));
            for (int s = 0; s < seriesList.size(); s++) {
                g.setColor(SERIES_COLORS[s % SERIES_COLORS.length]);
                g.fillRect(legendX, legendY - 8, 14, 3);
                g.setColor(MUTED);
                String name = seriesList.get(s).name();
                g.drawString(name, legendX + 18, legendY - 2);
                legendX += 22 + g.getFontMetrics().stringWidth(name);
            }
            return toPng(image);
        } finally {
            g.dispose();
        }
    }

    /** 变差分量条形图：%EV / %AV / %GRR / %PV。 */
    public static byte[] renderBars(String title, List<String> categories, double[] values) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            setup(g);
            drawTitle(g, title, "%");

            double max = Math.max(10, Arrays.stream(values).max().orElse(10) * 1.2);
            int plotW = WIDTH - PAD_LEFT - PAD_RIGHT;
            int plotH = HEIGHT - PAD_TOP - PAD_BOTTOM;

            g.setFont(font(10, false));
            for (int i = 0; i <= 5; i++) {
                double value = max * i / 5;
                int y = plotY(value, 0, max, plotH);
                g.setColor(GRID);
                g.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
                g.setColor(MUTED);
                String label = String.format("%.0f%%", value);
                g.drawString(label, PAD_LEFT - g.getFontMetrics().stringWidth(label) - 8, y + 3);
            }

            int slot = plotW / Math.max(1, values.length);
            int barWidth = (int) (slot * 0.5);
            for (int i = 0; i < values.length; i++) {
                int x = PAD_LEFT + slot * i + (slot - barWidth) / 2;
                int y = plotY(values[i], 0, max, plotH);
                int height = PAD_TOP + plotH - y;
                g.setColor(values[i] > 30 ? new Color(0xDC2626)
                        : values[i] > 10 ? new Color(0xD97706) : new Color(0x2563EB));
                g.fillRect(x, y, barWidth, Math.max(0, height));
                g.setColor(TEXT);
                g.setFont(font(11, true));
                String label = String.format("%.1f%%", values[i]);
                g.drawString(label, x + barWidth / 2 - g.getFontMetrics().stringWidth(label) / 2, y - 6);
                g.setFont(font(10, false));
                String name = categories.get(i);
                g.setColor(MUTED);
                g.drawString(name, x + barWidth / 2 - g.getFontMetrics().stringWidth(name) / 2,
                        PAD_TOP + plotH + 18);
            }
            g.setColor(AXIS);
            g.drawLine(PAD_LEFT, PAD_TOP + plotH, PAD_LEFT + plotW, PAD_TOP + plotH);
            return toPng(image);
        } finally {
            g.dispose();
        }
    }

    private static void setup(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, WIDTH, HEIGHT);
    }

    private static void drawTitle(Graphics2D g, String title, String subtitle) {
        g.setFont(font(15, true));
        g.setColor(TEXT);
        g.drawString(title, PAD_LEFT, 28);
        g.setFont(font(10, false));
        g.setColor(MUTED);
        g.drawString(subtitle, WIDTH - PAD_RIGHT - g.getFontMetrics().stringWidth(subtitle), 28);
    }

    private static int plotY(double value, double min, double max, int plotH) {
        double ratio = max - min < 1e-12 ? 0.5 : (value - min) / (max - min);
        return PAD_TOP + (int) Math.round(plotH - ratio * plotH);
    }

    private static void limit(Graphics2D g, int y, int plotW, Color color, String label) {
        g.setColor(color);
        g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                new float[]{6f, 5f}, 0f));
        g.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
        g.setFont(font(9, false));
        g.drawString(label, PAD_LEFT + plotW + 6, y + 3);
    }

    private static byte[] toPng(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("MSA 图表渲染失败：" + exception.getMessage(), exception);
        }
    }
}
