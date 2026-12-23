/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cn.crowdos.simsys.export;

import cn.crowdos.simsys.experiment.AggregatedAlgorithmMetrics;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.MetricSummary;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.SweepPointResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure Java 8 publication-quality standalone SVG chart generator producing valid XML
 * bar charts (for multi-seed benchmarks) and multi-series line charts (for parameter sweeps),
 * featuring the Okabe-Ito colorblind-safe palette, distinct marker shapes, error bars
 * ({@code mean ± std}), clean gridlines, and legends.
 */
public final class SvgChartExporter {

    /**
     * Okabe-Ito colorblind-safe palette extended with additional print-safe academic hues.
     */
    private static final String[] PALETTE = new String[]{
            "#0072B2", // Blue
            "#D55E00", // Vermillion
            "#009E73", // Bluish green
            "#CC79A7", // Reddish purple
            "#E69F00", // Orange
            "#56B4E9", // Sky blue
            "#000000", // Black
            "#332288", // Indigo
            "#882255", // Wine
            "#44AA99", // Teal
            "#999933", // Olive
            "#661100"  // Maroon
    };

    private static final int CHART_WIDTH = 920;
    private static final int BAR_CHART_HEIGHT = 500;
    private static final int LINE_CHART_HEIGHT = 520;
    private static final int MARGIN_LEFT = 86;
    private static final int MARGIN_RIGHT = 32;
    private static final int MARGIN_TOP = 64;
    private static final int Y_TICK_COUNT = 5;

    private SvgChartExporter() {
    }

    /**
     * Renders a multi-seed {@link AggregatedBenchmarkReport} as a standalone publication SVG
     * bar chart with {@code mean ± std} error bars.
     *
     * @param report aggregated benchmark report
     * @param metric target evaluation metric
     * @return valid standalone XML SVG string
     */
    public static String toBenchmarkBarChartSvg(AggregatedBenchmarkReport report, MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }

        List<AggregatedAlgorithmMetrics> rows = report.getAggregatedResults();
        int legendRows = rows.isEmpty() ? 1 : (int) Math.ceil(rows.size() / 4.0);
        int legendHeight = 22 * legendRows + 16;
        int marginBottom = (rows.size() > 4 ? 92 : 62) + legendHeight;
        int height = Math.max(BAR_CHART_HEIGHT, MARGIN_TOP + 270 + marginBottom);
        int plotWidth = CHART_WIDTH - MARGIN_LEFT - MARGIN_RIGHT;
        int plotHeight = height - MARGIN_TOP - marginBottom;

        double scale = metric.isPercentage() ? 100.0 : 1.0;
        double maxVal = 0.0;
        boolean hasData = false;
        for (AggregatedAlgorithmMetrics row : rows) {
            MetricSummary ms = row.getMetric(metric);
            if (ms != null && ms.getSampleCount() > 0) {
                hasData = true;
                double upper = (ms.getMean() + ms.getStdDev()) * scale;
                if (upper > maxVal) {
                    maxVal = upper;
                }
            }
        }
        double yMax = computeNiceYMax(maxVal, metric.isPercentage());

        String title = metric.getLabel() + " — " + safeText(report.getScenarioName());
        String subtitle = "Multi-seed benchmark (" + report.getSeeds().size() + " seeds, "
                + report.getParticipantCount() + " participants, " + report.getTaskCount()
                + " tasks; error bars = ±1 SD)";
        String yAxisLabel = formatYAxisLabel(metric);

        StringBuilder sb = new StringBuilder(4096);
        appendSvgHeader(sb, CHART_WIDTH, height);
        appendTitleBlock(sb, CHART_WIDTH, title, subtitle);
        appendAxesAndGrid(sb, MARGIN_LEFT, MARGIN_TOP, plotWidth, plotHeight, yMax, metric.isPercentage(), yAxisLabel);

        if (!hasData || rows.isEmpty()) {
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" text-anchor=\"middle\" font-size=\"14\" fill=\"#64748b\">%s</text>\n",
                    MARGIN_LEFT + plotWidth * 0.5, MARGIN_TOP + plotHeight * 0.5,
                    escapeXml("No numeric observations available for " + metric.getLabel())));
        } else {
            int n = rows.size();
            double slotWidth = (double) plotWidth / n;
            double barWidth = Math.max(14.0, Math.min(56.0, slotWidth * 0.58));
            boolean rotateLabels = n > 4;

            sb.append("  <g class=\"bars\">\n");
            for (int i = 0; i < n; i++) {
                AggregatedAlgorithmMetrics row = rows.get(i);
                MetricSummary ms = row.getMetric(metric);
                String color = colorFor(i);
                double cx = MARGIN_LEFT + slotWidth * (i + 0.5);
                double x = cx - barWidth * 0.5;
                double baselineY = MARGIN_TOP + plotHeight;

                if (ms != null && ms.getSampleCount() > 0) {
                    double meanScaled = Math.max(0.0, ms.getMean() * scale);
                    double stdScaled = Math.max(0.0, ms.getStdDev() * scale);
                    double barTopY = mapY(meanScaled, yMax, MARGIN_TOP, plotHeight);
                    double barH = Math.max(1.0, baselineY - barTopY);

                    sb.append(String.format(Locale.US,
                            "    <rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" fill=\"%s\" fill-opacity=\"0.88\" stroke=\"%s\" stroke-width=\"1\" rx=\"2\"/>\n",
                            x, barTopY, barWidth, barH, color, color));

                    // Error bar (mean ± std)
                    double errHighVal = Math.min(yMax, meanScaled + stdScaled);
                    double errLowVal = Math.max(0.0, meanScaled - stdScaled);
                    double errTopY = mapY(errHighVal, yMax, MARGIN_TOP, plotHeight);
                    double errBotY = mapY(errLowVal, yMax, MARGIN_TOP, plotHeight);
                    double capHalf = Math.min(8.0, barWidth * 0.25);

                    sb.append("    <g class=\"error-bar\">\n");
                    sb.append(String.format(Locale.US,
                            "      <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"#1e293b\" stroke-width=\"1.6\"/>\n",
                            cx, errTopY, cx, errBotY));
                    sb.append(String.format(Locale.US,
                            "      <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"#1e293b\" stroke-width=\"1.6\"/>\n",
                            cx - capHalf, errTopY, cx + capHalf, errTopY));
                    sb.append(String.format(Locale.US,
                            "      <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"#1e293b\" stroke-width=\"1.6\"/>\n",
                            cx - capHalf, errBotY, cx + capHalf, errBotY));
                    sb.append("    </g>\n");

                    // Value label above error bar
                    double labelY = Math.max(MARGIN_TOP + 12.0, errTopY - 6.0);
                    sb.append(String.format(Locale.US,
                            "    <text x=\"%.2f\" y=\"%.2f\" text-anchor=\"middle\" font-size=\"10\" fill=\"#334155\">%s</text>\n",
                            cx, labelY, escapeXml(formatTickValue(meanScaled, metric.isPercentage()))));
                }

                // X-axis algorithm label
                double xLabelY = baselineY + (rotateLabels ? 16.0 : 20.0);
                if (rotateLabels) {
                    sb.append(String.format(Locale.US,
                            "    <text x=\"%.2f\" y=\"%.2f\" text-anchor=\"end\" font-size=\"11\" fill=\"#1e293b\" transform=\"rotate(-30 %.2f %.2f)\">%s</text>\n",
                            cx, xLabelY, cx, xLabelY, escapeXml(safeText(row.getAlgorithmName()))));
                } else {
                    sb.append(String.format(Locale.US,
                            "    <text x=\"%.2f\" y=\"%.2f\" text-anchor=\"middle\" font-size=\"11\" fill=\"#1e293b\">%s</text>\n",
                            cx, xLabelY, escapeXml(safeText(row.getAlgorithmName()))));
                }
            }
            sb.append("  </g>\n");

            List<String> names = new ArrayList<>(rows.size());
            for (AggregatedAlgorithmMetrics row : rows) {
                names.add(safeText(row.getAlgorithmName()));
            }
            double legendY = height - legendHeight + 10.0;
            appendLegend(sb, names, MARGIN_LEFT, legendY, plotWidth, false);
        }

        sb.append("</svg>\n");
        return sb.toString();
    }

    /**
     * Renders a {@link ParameterSweepReport} as a standalone publication SVG multi-series
     * line chart with distinct colorblind-safe markers and {@code mean ± std} error bars.
     *
     * @param report parameter sweep report
     * @param metric target evaluation metric
     * @return valid standalone XML SVG string
     */
    public static String toSweepLineChartSvg(ParameterSweepReport report, MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("ParameterSweepReport must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }

        List<SweepPointResult> points = report.getPoints();
        List<String> algorithms = report.getAlgorithms();
        int legendRows = algorithms.isEmpty() ? 1 : (int) Math.ceil(algorithms.size() / 4.0);
        int legendHeight = 22 * legendRows + 18;
        int marginBottom = 68 + legendHeight;
        int height = Math.max(LINE_CHART_HEIGHT, MARGIN_TOP + 290 + marginBottom);
        int plotWidth = CHART_WIDTH - MARGIN_LEFT - MARGIN_RIGHT;
        int plotHeight = height - MARGIN_TOP - marginBottom;

        double scale = metric.isPercentage() ? 100.0 : 1.0;
        double maxVal = 0.0;
        boolean hasData = false;
        for (SweepPointResult pt : points) {
            for (String algo : algorithms) {
                AggregatedAlgorithmMetrics m = pt.findAlgorithm(algo);
                MetricSummary ms = m == null ? null : m.getMetric(metric);
                if (ms != null && ms.getSampleCount() > 0) {
                    hasData = true;
                    double upper = (ms.getMean() + ms.getStdDev()) * scale;
                    if (upper > maxVal) {
                        maxVal = upper;
                    }
                }
            }
        }
        double yMax = computeNiceYMax(maxVal, metric.isPercentage());

        String title = metric.getLabel() + " vs. " + safeText(report.getParameterLabel());
        String subtitle = "Parameter sweep on " + safeText(report.getScenarioSource())
                + " (" + report.getSeeds().size() + " seeds/point; error bars = ±1 SD)";
        String yAxisLabel = formatYAxisLabel(metric);
        String xAxisLabel = safeText(report.getParameterLabel())
                + (report.getParameterUnit() == null || report.getParameterUnit().isEmpty()
                ? ""
                : (" (" + report.getParameterUnit() + ")"));

        StringBuilder sb = new StringBuilder(6144);
        appendSvgHeader(sb, CHART_WIDTH, height);
        appendTitleBlock(sb, CHART_WIDTH, title, subtitle);
        appendAxesAndGrid(sb, MARGIN_LEFT, MARGIN_TOP, plotWidth, plotHeight, yMax, metric.isPercentage(), yAxisLabel);

        double baselineY = MARGIN_TOP + plotHeight;
        // X-axis label
        sb.append(String.format(Locale.US,
                "  <text x=\"%.2f\" y=\"%.2f\" text-anchor=\"middle\" font-size=\"12\" font-weight=\"bold\" fill=\"#1e293b\">%s</text>\n",
                MARGIN_LEFT + plotWidth * 0.5, baselineY + 46.0, escapeXml(xAxisLabel)));

        if (!hasData || points.isEmpty() || algorithms.isEmpty()) {
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" text-anchor=\"middle\" font-size=\"14\" fill=\"#64748b\">%s</text>\n",
                    MARGIN_LEFT + plotWidth * 0.5, MARGIN_TOP + plotHeight * 0.5,
                    escapeXml("No numeric observations available for " + metric.getLabel())));
        } else {
            double[] xCoords = computeXCoordinates(points, MARGIN_LEFT, plotWidth);

            // X ticks and vertical subtle gridlines
            sb.append("  <g class=\"x-ticks\">\n");
            for (int p = 0; p < points.size(); p++) {
                double x = xCoords[p];
                SweepPointResult pt = points.get(p);
                String tickText = (pt.getParameterLabel() != null && !pt.getParameterLabel().isEmpty())
                        ? pt.getParameterLabel()
                        : String.format(Locale.US, "%.2f", pt.getParameterValue());
                sb.append(String.format(Locale.US,
                        "    <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"#f1f5f9\" stroke-width=\"1\"/>\n",
                        x, (double) MARGIN_TOP, x, baselineY));
                sb.append(String.format(Locale.US,
                        "    <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"#334155\" stroke-width=\"1\"/>\n",
                        x, baselineY, x, baselineY + 5.0));
                sb.append(String.format(Locale.US,
                        "    <text x=\"%.2f\" y=\"%.2f\" text-anchor=\"middle\" font-size=\"11\" fill=\"#334155\">%s</text>\n",
                        x, baselineY + 21.0, escapeXml(tickText)));
            }
            sb.append("  </g>\n");

            // Data series lines, error bars, and distinct markers
            sb.append("  <g class=\"series\">\n");
            for (int a = 0; a < algorithms.size(); a++) {
                String algo = algorithms.get(a);
                String color = colorFor(a);
                StringBuilder polyPoints = new StringBuilder();
                List<double[]> validCoords = new ArrayList<>();

                for (int p = 0; p < points.size(); p++) {
                    AggregatedAlgorithmMetrics m = points.get(p).findAlgorithm(algo);
                    MetricSummary ms = m == null ? null : m.getMetric(metric);
                    if (ms == null || ms.getSampleCount() <= 0) {
                        continue;
                    }
                    double meanScaled = Math.max(0.0, ms.getMean() * scale);
                    double stdScaled = Math.max(0.0, ms.getStdDev() * scale);
                    double x = xCoords[p];
                    double y = mapY(meanScaled, yMax, MARGIN_TOP, plotHeight);
                    double yTop = mapY(Math.min(yMax, meanScaled + stdScaled), yMax, MARGIN_TOP, plotHeight);
                    double yBot = mapY(Math.max(0.0, meanScaled - stdScaled), yMax, MARGIN_TOP, plotHeight);

                    if (polyPoints.length() > 0) {
                        polyPoints.append(' ');
                    }
                    polyPoints.append(String.format(Locale.US, "%.2f,%.2f", x, y));
                    validCoords.add(new double[]{x, y, yTop, yBot});
                }

                if (validCoords.isEmpty()) {
                    continue;
                }

                sb.append(String.format(Locale.US, "    <g class=\"series-item\" data-algorithm=\"%s\">\n",
                        escapeXml(algo)));
                if (validCoords.size() >= 2) {
                    sb.append(String.format(Locale.US,
                            "      <polyline fill=\"none\" stroke=\"%s\" stroke-width=\"2.2\" points=\"%s\"/>\n",
                            color, polyPoints.toString()));
                }

                for (double[] coord : validCoords) {
                    double x = coord[0];
                    double y = coord[1];
                    double yTop = coord[2];
                    double yBot = coord[3];
                    sb.append("      <g class=\"error-bar\">\n");
                    sb.append(String.format(Locale.US,
                            "        <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"%s\" stroke-width=\"1.3\" stroke-opacity=\"0.85\"/>\n",
                            x, yTop, x, yBot, color));
                    sb.append(String.format(Locale.US,
                            "        <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"%s\" stroke-width=\"1.3\"/>\n",
                            x - 4.0, yTop, x + 4.0, yTop, color));
                    sb.append(String.format(Locale.US,
                            "        <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"%s\" stroke-width=\"1.3\"/>\n",
                            x - 4.0, yBot, x + 4.0, yBot, color));
                    sb.append("      </g>\n");
                    appendMarker(sb, "      ", a, x, y, 4.5, color);
                }
                sb.append("    </g>\n");
            }
            sb.append("  </g>\n");

            double legendY = height - legendHeight + 10.0;
            appendLegend(sb, algorithms, MARGIN_LEFT, legendY, plotWidth, true);
        }

        sb.append("</svg>\n");
        return sb.toString();
    }

    /**
     * Writes a benchmark bar chart SVG to disk as UTF-8.
     */
    public static void exportBenchmarkBarChartSvg(
            AggregatedBenchmarkReport report,
            MetricKey metric,
            Path path) throws IOException {
        writeUtf8(path, toBenchmarkBarChartSvg(report, metric));
    }

    /**
     * Writes a parameter sweep line chart SVG to disk as UTF-8.
     */
    public static void exportSweepLineChartSvg(
            ParameterSweepReport report,
            MetricKey metric,
            Path path) throws IOException {
        writeUtf8(path, toSweepLineChartSvg(report, metric));
    }

    private static void appendSvgHeader(StringBuilder sb, int width, int height) {
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 %d %d\" width=\"%d\" height=\"%d\" font-family=\"Arial, Helvetica, sans-serif\">\n",
                width, height, width, height));
        sb.append("  <rect x=\"0\" y=\"0\" width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
    }

    private static void appendTitleBlock(StringBuilder sb, int width, String title, String subtitle) {
        sb.append(String.format(Locale.US,
                "  <text x=\"%.1f\" y=\"28\" text-anchor=\"middle\" font-size=\"16\" font-weight=\"bold\" fill=\"#0f172a\">%s</text>\n",
                width * 0.5, escapeXml(title)));
        sb.append(String.format(Locale.US,
                "  <text x=\"%.1f\" y=\"47\" text-anchor=\"middle\" font-size=\"11.5\" fill=\"#475569\">%s</text>\n",
                width * 0.5, escapeXml(subtitle)));
    }

    private static void appendAxesAndGrid(
            StringBuilder sb,
            int left,
            int top,
            int plotWidth,
            int plotHeight,
            double yMax,
            boolean percentage,
            String yAxisLabel) {
        double bottom = top + plotHeight;
        double right = left + plotWidth;

        sb.append("  <g class=\"grid-and-axes\">\n");
        for (int t = 0; t <= Y_TICK_COUNT; t++) {
            double val = yMax * t / Y_TICK_COUNT;
            double y = mapY(val, yMax, top, plotHeight);
            sb.append(String.format(Locale.US,
                    "    <line x1=\"%d\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"%s\" stroke-width=\"1\"%s/>\n",
                    left, y, right, y,
                    t == 0 ? "#334155" : "#e2e8f0",
                    t == 0 ? "" : " stroke-dasharray=\"3,3\""));
            sb.append(String.format(Locale.US,
                    "    <text x=\"%d\" y=\"%.2f\" text-anchor=\"end\" font-size=\"11\" fill=\"#334155\">%s</text>\n",
                    left - 10, y + 4.0, escapeXml(formatTickValue(val, percentage))));
        }
        // Y axis line
        sb.append(String.format(Locale.US,
                "    <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%.2f\" stroke=\"#334155\" stroke-width=\"1.4\"/>\n",
                left, top, left, bottom));
        // X axis line
        sb.append(String.format(Locale.US,
                "    <line x1=\"%d\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"#334155\" stroke-width=\"1.4\"/>\n",
                left, bottom, right, bottom));
        // Rotated Y-axis label
        double midY = top + plotHeight * 0.5;
        sb.append(String.format(Locale.US,
                "    <text x=\"22\" y=\"%.2f\" text-anchor=\"middle\" font-size=\"12\" font-weight=\"bold\" fill=\"#1e293b\" transform=\"rotate(-90 22 %.2f)\">%s</text>\n",
                midY, midY, escapeXml(yAxisLabel)));
        sb.append("  </g>\n");
    }

    private static void appendLegend(
            StringBuilder sb,
            List<String> names,
            int left,
            double startY,
            int plotWidth,
            boolean withLineAndMarker) {
        if (names == null || names.isEmpty()) {
            return;
        }
        int cols = Math.min(4, Math.max(1, names.size()));
        double colWidth = (double) plotWidth / cols;
        sb.append("  <g class=\"legend\">\n");
        for (int i = 0; i < names.size(); i++) {
            int row = i / cols;
            int col = i % cols;
            double x = left + col * colWidth;
            double y = startY + row * 22.0;
            String color = colorFor(i);
            if (withLineAndMarker) {
                sb.append(String.format(Locale.US,
                        "    <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" stroke=\"%s\" stroke-width=\"2.2\"/>\n",
                        x, y, x + 22.0, y, color));
                appendMarker(sb, "    ", i, x + 11.0, y, 4.0, color);
                sb.append(String.format(Locale.US,
                        "    <text x=\"%.2f\" y=\"%.2f\" font-size=\"11\" fill=\"#1e293b\">%s</text>\n",
                        x + 28.0, y + 4.0, escapeXml(names.get(i))));
            } else {
                sb.append(String.format(Locale.US,
                        "    <rect x=\"%.2f\" y=\"%.2f\" width=\"12\" height=\"12\" fill=\"%s\" rx=\"2\"/>\n",
                        x, y - 8.0, color));
                sb.append(String.format(Locale.US,
                        "    <text x=\"%.2f\" y=\"%.2f\" font-size=\"11\" fill=\"#1e293b\">%s</text>\n",
                        x + 18.0, y + 2.0, escapeXml(names.get(i))));
            }
        }
        sb.append("  </g>\n");
    }

    /**
     * Emits distinct marker shapes cycling across circle, square, triangle, and diamond.
     */
    private static void appendMarker(
            StringBuilder sb,
            String indent,
            int seriesIndex,
            double cx,
            double cy,
            double r,
            String color) {
        int shape = seriesIndex % 4;
        switch (shape) {
            case 0: // Circle
                sb.append(String.format(Locale.US,
                        "%s<circle cx=\"%.2f\" cy=\"%.2f\" r=\"%.2f\" fill=\"%s\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        indent, cx, cy, r, color));
                break;
            case 1: // Square
                sb.append(String.format(Locale.US,
                        "%s<rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" fill=\"%s\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        indent, cx - r, cy - r, r * 2.0, r * 2.0, color));
                break;
            case 2: // Triangle
                sb.append(String.format(Locale.US,
                        "%s<polygon points=\"%.2f,%.2f %.2f,%.2f %.2f,%.2f\" fill=\"%s\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        indent, cx, cy - r * 1.2, cx - r * 1.1, cy + r * 0.9, cx + r * 1.1, cy + r * 0.9, color));
                break;
            case 3: // Diamond
            default:
                sb.append(String.format(Locale.US,
                        "%s<polygon points=\"%.2f,%.2f %.2f,%.2f %.2f,%.2f %.2f,%.2f\" fill=\"%s\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        indent, cx, cy - r * 1.2, cx + r * 1.2, cy, cx, cy + r * 1.2, cx - r * 1.2, cy, color));
                break;
        }
    }

    private static double[] computeXCoordinates(List<SweepPointResult> points, int left, int plotWidth) {
        int n = points.size();
        double[] coords = new double[n];
        double pad = Math.min(48.0, plotWidth * 0.08);
        if (n == 1) {
            coords[0] = left + plotWidth * 0.5;
            return coords;
        }
        double minVal = Double.POSITIVE_INFINITY;
        double maxVal = Double.NEGATIVE_INFINITY;
        for (SweepPointResult pt : points) {
            double v = pt.getParameterValue();
            if (v < minVal) minVal = v;
            if (v > maxVal) maxVal = v;
        }
        double usable = Math.max(1.0, plotWidth - 2.0 * pad);
        if (maxVal - minVal > 1e-9) {
            for (int i = 0; i < n; i++) {
                double ratio = (points.get(i).getParameterValue() - minVal) / (maxVal - minVal);
                coords[i] = left + pad + ratio * usable;
            }
        } else {
            for (int i = 0; i < n; i++) {
                coords[i] = left + pad + ((double) i / (n - 1)) * usable;
            }
        }
        return coords;
    }

    private static double computeNiceYMax(double rawMax, boolean percentage) {
        if (percentage) {
            if (rawMax <= 100.0) {
                return 100.0;
            }
        }
        if (rawMax <= 1e-9) {
            return percentage ? 100.0 : 1.0;
        }
        double padded = rawMax * 1.15;
        double magnitude = Math.pow(10.0, Math.floor(Math.log10(padded)));
        double normalized = padded / magnitude;
        double nice;
        if (normalized <= 1.0) {
            nice = 1.0;
        } else if (normalized <= 2.0) {
            nice = 2.0;
        } else if (normalized <= 2.5) {
            nice = 2.5;
        } else if (normalized <= 5.0) {
            nice = 5.0;
        } else {
            nice = 10.0;
        }
        return nice * magnitude;
    }

    private static double mapY(double value, double yMax, int top, int plotHeight) {
        double clamped = Math.max(0.0, Math.min(yMax, value));
        return top + plotHeight * (1.0 - (clamped / yMax));
    }

    private static String formatYAxisLabel(MetricKey metric) {
        if (metric.getUnit() == null || metric.getUnit().isEmpty()) {
            return metric.getLabel();
        }
        return metric.getLabel() + " (" + metric.getUnit() + ")";
    }

    private static String formatTickValue(double value, boolean percentage) {
        if (percentage) {
            return String.format(Locale.US, "%.1f%%", value);
        }
        if (Math.abs(value) >= 100.0) {
            return String.format(Locale.US, "%.0f", value);
        }
        if (Math.abs(value) >= 10.0) {
            return String.format(Locale.US, "%.1f", value);
        }
        return String.format(Locale.US, "%.2f", value);
    }

    private static String colorFor(int index) {
        return PALETTE[Math.abs(index) % PALETTE.length];
    }

    private static String safeText(String text) {
        return text == null ? "" : text;
    }

    private static String escapeXml(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&apos;");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    private static void writeUtf8(Path path, String content) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Output path must not be null");
        }
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }
}
