package io.mioasis.document.api.text;

import io.mioasis.document.model.ImagePlacement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Projects the platform's PMD overlay directives into painting operations for PDF output. */
final class PmdOverlayLayers {
    static final Pattern DIRECTIVE = Pattern.compile("(?<![\\\\`]):dp-overlay\\{asset=([a-z0-9._-]+) spec=\"([^\"]+)\"}");
    private static final double UNITS_PER_MM = 360_000.0 / 127;
    private static final String MARKER = "dp-paint-";

    private PmdOverlayLayers() {}

    record Overlay(String asset, ImagePlacement placement, double width, double height, long order) {}

    static Overlay read(String asset, String spec) {
        String[] parts = spec.split(",", -1);
        try {
            if (parts.length != 9 || !Set.of("page", "paragraph", "cell", "container").contains(parts[0])
                || !Set.of("front", "behind").contains(parts[1])
                || !Set.of("left", "center", "right").contains(parts[2])
                || !Set.of("top", "center", "bottom").contains(parts[3])) {
                throw new IllegalArgumentException();
            }
            double x = Double.parseDouble(parts[4]), y = Double.parseDouble(parts[5]);
            double width = Double.parseDouble(parts[6]), height = Double.parseDouble(parts[7]);
            long z = Long.parseLong(parts[8]);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0 || height <= 0 || z < 0 || z > 4294967295L) {
                throw new IllegalArgumentException();
            }
            return new Overlay(asset, new ImagePlacement("overlay", parts[0], parts[1], "none", parts[2], parts[3],
                x, y, 0, 1), width, height, z);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("PMD_OVERLAY_INVALID: expected valid image dimensions, offsets, anchor and layer", error);
        }
    }

    record Projection(String source, Map<String, Overlay> overlays) {
        String recorded(String layout) {
            var out = new StringBuilder();
            var page = new ArrayList<String>();
            for (String line : layout.lines().toList()) {
                if (line.startsWith("page ")) {
                    appendPage(out, page);
                    page.clear();
                }
                page.add(line);
            }
            appendPage(out, page);
            int end = source.lastIndexOf("%PMD:end");
            if (end < 0) throw new IllegalArgumentException("PMD_OVERLAY_INVALID: missing end section");
            return source.substring(0, end) + "%PMD:layout\n" + out + source.substring(end);
        }

        private void appendPage(StringBuilder out, List<String> lines) {
            if (lines.isEmpty()) return;
            String header = lines.getFirst();
            if (!header.startsWith("page ")) {
                lines.forEach(line -> out.append(line).append('\n'));
                return;
            }
            String[] dimensions = header.split(" ");
            long pageWidth = Long.parseLong(dimensions[1]), pageHeight = Long.parseLong(dimensions[2]);
            var paints = new ArrayList<Paint>();
            var body = new ArrayList<String>();
            for (String line : lines.subList(1, lines.size())) {
                if (line.startsWith("anchor ")) {
                    String[] anchor = line.split(" ", 4);
                    var overlay = overlays.get(anchor[3]);
                    if (overlay != null) {
                        paints.add(new Paint(overlay, Long.parseLong(anchor[1]), Long.parseLong(anchor[2])));
                        continue;
                    }
                }
                body.add(line);
            }
            paints.sort(Comparator.comparingLong(paint -> paint.overlay().order()));
            out.append(header).append('\n');
            for (Paint paint : paints) {
                if (paint.overlay().placement().layer().equals("behind")) appendPaint(out, paint, pageWidth, pageHeight);
            }
            body.forEach(line -> out.append(line).append('\n'));
            for (Paint paint : paints) {
                if (paint.overlay().placement().layer().equals("front")) appendPaint(out, paint, pageWidth, pageHeight);
            }
        }

        private void appendPaint(StringBuilder out, Paint paint, long pageWidth, long pageHeight) {
            var overlay = paint.overlay();
            var place = overlay.placement();
            boolean page = place.anchor().equals("page");
            long x = page ? 0 : paint.x(), y = page ? 0 : paint.y();
            double width = (pageWidth - x) / UNITS_PER_MM, height = page ? pageHeight / UNITS_PER_MM : 0;
            out.append("image ").append(x + units(place.leftMm(width, overlay.width())))
                .append(' ').append(y + units(place.topMm(height, overlay.height())))
                .append(' ').append(units(overlay.width())).append(' ').append(units(overlay.height()))
                .append(' ').append(overlay.asset()).append('\n');
        }
    }

    private record Paint(Overlay overlay, long x, long y) {}

    static Projection project(String source) {
        var matcher = DIRECTIVE.matcher(source);
        var overlays = new LinkedHashMap<String, Overlay>();
        String annotated = matcher.replaceAll(match -> {
            String id = MARKER + overlays.size();
            overlays.put(id, read(match.group(1), match.group(2)));
            return java.util.regex.Matcher.quoteReplacement(":dp-overlay{#" + id + " asset=" + match.group(1)
                + " spec=\"" + match.group(2) + "\"}");
        });
        return new Projection(annotated, overlays);
    }

    private static long units(double mm) { return Math.round(mm * UNITS_PER_MM); }
}
