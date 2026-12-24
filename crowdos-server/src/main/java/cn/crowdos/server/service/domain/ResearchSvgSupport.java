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
 * imitations under the License.
 */
package cn.crowdos.server.service.domain;

import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.PrivacyTradeoffPoint;

import java.util.List;
import java.util.Locale;

/**
 * Standalone publication-ready SVG chart generators for Geo-DP privacy-utility tradeoffs
 * and incentive mechanism comparisons.
 */
public final class ResearchSvgSupport {

    private ResearchSvgSupport() {
    }

    public static String renderPrivacyTradeoffSvg(
            String algorithm,
            String preset,
            long seed,
            int seedsPerPoint,
            List<PrivacyTradeoffPoint> points) {
        int width = 760;
        int height = 340;
        int padL = 68;
        int padR = 72;
        int padT = 56;
        int padB = 64;
        int plotW = width - padL - padR;
        int plotH = height - padT - padB;

        double maxPert = 1.0;
        double maxDist = 1.0;
        for (PrivacyTradeoffPoint pt : points) {
            if (Double.isFinite(pt.getMeanPerturbationDistance()) && pt.getMeanPerturbationDistance() > maxPert) {
                maxPert = pt.getMeanPerturbationDistance();
            }
            if (Double.isFinite(pt.getTotalTravelDistance()) && pt.getTotalTravelDistance() > maxDist) {
                maxDist = pt.getTotalTravelDistance();
            }
        }
        maxPert *= 1.15;
        maxDist *= 1.15;

        StringBuilder sb = new StringBuilder(4096);
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width)
                .append("\" height=\"").append(height)
                .append("\" viewBox=\"0 0 ").append(width).append(" ").append(height)
                .append("\" font-family=\"'Segoe UI', Arial, sans-serif\">\n");
        sb.append("  <rect x=\"0\" y=\"0\" width=\"").append(width).append("\" height=\"").append(height)
                .append("\" fill=\"#ffffff\"/>\n");
        sb.append("  <text x=\"").append(padL).append("\" y=\"24\" font-size=\"14\" font-weight=\"700\" fill=\"#0f172a\">")
                .append(escapeXml("Geo-DP Privacy-Utility Tradeoff (" + algorithm + " on " + preset + ")"))
                .append("</text>\n");
        sb.append("  <text x=\"").append(padL).append("\" y=\"42\" font-size=\"11\" fill=\"#475569\">")
                .append(escapeXml("Planar Laplace perturbation vs. true physical travel distance (seed="
                        + seed + ", " + seedsPerPoint + " seeds/point)"))
                .append("</text>\n");

        // Horizontal gridlines and dual Y-axis ticks
        int ticks = 4;
        for (int t = 0; t <= ticks; t++) {
            double frac = (double) t / ticks;
            double y = padT + plotH * (1.0 - frac);
            sb.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.2f\" x2=\"%d\" y2=\"%.2f\" stroke=\"#e2e8f0\" stroke-width=\"1\"/>\n",
                    padL, y, padL + plotW, y));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.2f\" text-anchor=\"end\" font-size=\"10\" fill=\"#9333ea\">%.1f</text>\n",
                    padL - 8, y + 3.5, maxPert * frac));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.2f\" text-anchor=\"start\" font-size=\"10\" fill=\"#0072B2\">%.1f</text>\n",
                    padL + plotW + 8, y + 3.5, maxDist * frac));
        }

        // Axes
        sb.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#64748b\" stroke-width=\"1.2\"/>\n",
                padL, padT, padL, padT + plotH));
        sb.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#64748b\" stroke-width=\"1.2\"/>\n",
                padL, padT + plotH, padL + plotW, padT + plotH));
        sb.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#64748b\" stroke-width=\"1.2\"/>\n",
                padL + plotW, padT, padL + plotW, padT + plotH));

        if (!points.isEmpty()) {
            StringBuilder pertPolyline = new StringBuilder();
            StringBuilder distPolyline = new StringBuilder();
            int n = points.size();
            for (int i = 0; i < n; i++) {
                PrivacyTradeoffPoint pt = points.get(i);
                double x = padL + (n == 1 ? plotW * 0.5 : (plotW * i) / (double) (n - 1));
                double yPert = padT + plotH - (Math.max(0.0, pt.getMeanPerturbationDistance()) / maxPert) * plotH;
                double yDist = padT + plotH - (Math.max(0.0, pt.getTotalTravelDistance()) / maxDist) * plotH;
                if (i > 0) {
                    pertPolyline.append(' ');
                    distPolyline.append(' ');
                }
                pertPolyline.append(String.format(Locale.US, "%.2f,%.2f", x, yPert));
                distPolyline.append(String.format(Locale.US, "%.2f,%.2f", x, yDist));
            }

            sb.append("  <polyline fill=\"none\" stroke=\"#CC79A7\" stroke-width=\"2.6\" points=\"")
                    .append(pertPolyline).append("\"/>\n");
            sb.append("  <polyline fill=\"none\" stroke=\"#0072B2\" stroke-width=\"2.6\" stroke-dasharray=\"6 4\" points=\"")
                    .append(distPolyline).append("\"/>\n");

            for (int i = 0; i < n; i++) {
                PrivacyTradeoffPoint pt = points.get(i);
                double x = padL + (n == 1 ? plotW * 0.5 : (plotW * i) / (double) (n - 1));
                double yPert = padT + plotH - (Math.max(0.0, pt.getMeanPerturbationDistance()) / maxPert) * plotH;
                double yDist = padT + plotH - (Math.max(0.0, pt.getTotalTravelDistance()) / maxDist) * plotH;
                sb.append(String.format(Locale.US,
                        "  <circle cx=\"%.2f\" cy=\"%.2f\" r=\"4.5\" fill=\"#CC79A7\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        x, yPert));
                sb.append(String.format(Locale.US,
                        "  <rect x=\"%.2f\" y=\"%.2f\" width=\"8\" height=\"8\" fill=\"#0072B2\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        x - 4.0, yDist - 4.0));
                sb.append(String.format(Locale.US,
                        "  <text x=\"%.2f\" y=\"%d\" text-anchor=\"middle\" font-size=\"10.5\" fill=\"#334155\">%s</text>\n",
                        x, padT + plotH + 18, escapeXml("eps=" + pt.getEpsilon())));
            }
        }

        // Legend
        int legendY = height - 16;
        sb.append(String.format(Locale.US,
                "  <circle cx=\"%d\" cy=\"%d\" r=\"4.5\" fill=\"#CC79A7\"/>\n", padL + 8, legendY - 4));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"11\" fill=\"#334155\">Mean Perturbation Distance (left axis)</text>\n",
                padL + 18, legendY));
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"8\" height=\"8\" fill=\"#0072B2\"/>\n", padL + 260, legendY - 8));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"11\" fill=\"#334155\">Total Physical Travel Distance (right axis)</text>\n",
                padL + 274, legendY));

        sb.append("</svg>\n");
        return sb.toString();
    }

    public static String renderIncentiveComparisonSvg(
            double budgetLimit,
            int bidderCount,
            String source,
            List<IncentiveMechanismSummary> mechanisms) {
        int width = 760;
        int rowHeight = 68;
        int padL = 188;
        int padR = 96;
        int padT = 56;
        int padB = 42;
        int rows = Math.max(1, mechanisms.size());
        int height = padT + rows * rowHeight + padB;
        int barMaxW = width - padL - padR;

        double maxVal = 1.0;
        for (IncentiveMechanismSummary m : mechanisms) {
            maxVal = Math.max(maxVal, Math.max(0.0, m.getPlatformUtility()));
            maxVal = Math.max(maxVal, Math.max(0.0, m.getTotalWorkerUtility()));
            maxVal = Math.max(maxVal, Math.max(0.0, m.getTotalPayment()));
        }

        StringBuilder sb = new StringBuilder(4096);
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width)
                .append("\" height=\"").append(height)
                .append("\" viewBox=\"0 0 ").append(width).append(" ").append(height)
                .append("\" font-family=\"'Segoe UI', Arial, sans-serif\">\n");
        sb.append("  <rect x=\"0\" y=\"0\" width=\"").append(width).append("\" height=\"").append(height)
                .append("\" fill=\"#ffffff\"/>\n");
        sb.append("  <text x=\"18\" y=\"24\" font-size=\"14\" font-weight=\"700\" fill=\"#0f172a\">")
                .append(escapeXml("Incentive Mechanism Comparison (IR / DSIC Truthfulness Audit)"))
                .append("</text>\n");
        sb.append("  <text x=\"18\" y=\"42\" font-size=\"11\" fill=\"#475569\">")
                .append(escapeXml(String.format(Locale.US,
                        "Budget B=%.1f | Bidders=%d | Source=%s", budgetLimit, bidderCount, source)))
                .append("</text>\n");

        for (int i = 0; i < mechanisms.size(); i++) {
            IncentiveMechanismSummary m = mechanisms.get(i);
            int y = padT + i * rowHeight;
            double pu = Math.max(0.0, m.getPlatformUtility());
            double wu = Math.max(0.0, m.getTotalWorkerUtility());
            double pay = Math.max(0.0, m.getTotalPayment());
            double puW = (pu / maxVal) * barMaxW;
            double wuW = (wu / maxVal) * barMaxW;
            double payW = (pay / maxVal) * barMaxW;

            String icColor = m.isIncentiveCompatible() ? "#009E73" : "#D55E00";
            String icLabel = m.isIncentiveCompatible()
                    ? String.format(Locale.US, "IC PASS | IR=%.0f%%", m.getIrSatisfactionRate() * 100.0)
                    : String.format(Locale.US, "IC FAIL (reg=%.2f)", m.getMaxTruthfulnessRegret());

            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%d\" text-anchor=\"end\" font-size=\"11.5\" font-weight=\"700\" fill=\"#0f172a\">%s</text>\n",
                    padL - 12, y + 20, escapeXml(m.getMechanismName() == null ? "Mechanism" : m.getMechanismName())));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%d\" text-anchor=\"end\" font-size=\"10\" font-weight=\"600\" fill=\"%s\">%s</text>\n",
                    padL - 12, y + 38, icColor, escapeXml(icLabel)));

            sb.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%d\" width=\"%.2f\" height=\"13\" rx=\"2\" fill=\"#0072B2\"/>\n",
                    padL, y + 4, Math.max(2.0, puW)));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%d\" font-size=\"10\" fill=\"#0072B2\">U0=%.2f</text>\n",
                    padL + Math.max(2.0, puW) + 6.0, y + 14, pu));

            sb.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%d\" width=\"%.2f\" height=\"13\" rx=\"2\" fill=\"#009E73\"/>\n",
                    padL, y + 21, Math.max(2.0, wuW)));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%d\" font-size=\"10\" fill=\"#009E73\">Uw=%.2f</text>\n",
                    padL + Math.max(2.0, wuW) + 6.0, y + 31, wu));

            sb.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%d\" width=\"%.2f\" height=\"13\" rx=\"2\" fill=\"#E69F00\"/>\n",
                    padL, y + 38, Math.max(2.0, payW)));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%d\" font-size=\"10\" fill=\"#b45309\">Pay=%.2f</text>\n",
                    padL + Math.max(2.0, payW) + 6.0, y + 48, pay));
        }

        int legendY = height - 14;
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"10\" height=\"10\" fill=\"#0072B2\"/>\n", padL, legendY - 9));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"10.5\" fill=\"#334155\">Platform Utility (U0)</text>\n",
                padL + 15, legendY));
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"10\" height=\"10\" fill=\"#009E73\"/>\n", padL + 160, legendY - 9));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"10.5\" fill=\"#334155\">Worker Utility (Uw)</text>\n",
                padL + 175, legendY));
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"10\" height=\"10\" fill=\"#E69F00\"/>\n", padL + 315, legendY - 9));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"10.5\" fill=\"#334155\">Total Payment</text>\n",
                padL + 330, legendY));

        sb.append("</svg>\n");
        return sb.toString();
    }

    private static String escapeXml(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&apos;");
                    break;
                default:
                    out.append(c);
                    break;
            }
        }
        return out.toString();
    }
}
