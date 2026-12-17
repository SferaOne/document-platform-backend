package io.mioasis.document.api.text;

import io.mioasis.document.model.DocumentFonts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Embeds the platform font for PMD sources that rely on the default family. */
public final class PmdFonts {
    private static final Pattern AFTER_BODY = Pattern.compile("(?m)^%PMD:(style|asset |layout|form|comments|signature |end)");
    private static final Pattern FIXED_SOURCE = Pattern.compile("(?m)^%PMD:(?:layout|signature)(?: |$)");
    private static final Pattern BODY_FONT = Pattern.compile("(?:^|})\\s*body\\s*\\{[^}]*\\bfont-family\\s*:");
    static final String LAYOUT_BODY = "body { line-height: 1.2; }";
    private static final String LEGACY_LAYOUT_BODY = "body { font-family: \"Document Sans\", \"Noto Serif\"; line-height: 1.2; }";
    private static final Pattern LEGACY_BODY = Pattern.compile(
        "body \\{ font-family: \"Noto Serif\"(?:, \"Noto Sans Symbols2\")?; \\}");
    private static final List<Fallback> FALLBACKS = List.of(
        new Fallback("Noto Serif", "dp-noto-serif-regular", "NotoSerif-Regular.ttf", Pattern.compile("\u2028")),
        new Fallback("Noto Sans Symbols2", "dp-noto-checkbox-symbols", "NotoSansSymbols2-Checkboxes.ttf",
            Pattern.compile("[☐☑☒✓✔]")));
    private static final String DEFAULT_ASSET = "asset:dp-default-regular";
    private static final Pattern MANAGED_BODY = Pattern.compile(
        "^body \\{ font-family: \"[^\"]+\"(?:, \"(?:Noto Serif|Noto Sans Symbols2)\")*; \\}\\n");
    private static final Pattern MANAGED_FACES = Pattern.compile(
        "(?m)^@font-face \\{[^\\n]*url\\(asset:dp-default-[a-z]+\\)[^\\n]*}\\n");
    private static final Pattern MANAGED_ASSETS = Pattern.compile(
        "(?m)^%PMD:asset dp-default-[a-z]+ font/ttf base64\\n[^%]*");
    private static final Map<DocumentFonts.Family, Fonts> DEFAULTS = new ConcurrentHashMap<>();

    private PmdFonts() {}

    public static String embedDefaults(String source) {
        if (!source.startsWith("%PMD-0.1\n") || !source.contains("\n%PMD:body\n") || FIXED_SOURCE.matcher(source).find()) {
            return source;
        }
        var marker = AFTER_BODY.matcher(source);
        if (!marker.find()) return source;
        boolean hasStyle = "style".equals(marker.group(1));
        int styleStart = hasStyle ? source.indexOf('\n', marker.start()) + 1 : marker.start();
        if (hasStyle && (styleStart == 0 || !marker.find())) return source;

        String style = source.substring(styleStart, marker.start());
        if (!style.contains("@font-face") || style.contains("asset:dp-document-sans-regular")) {
            style = style.replace(LEGACY_LAYOUT_BODY, LAYOUT_BODY)
                .replace(LEGACY_LAYOUT_BODY.replace("\"Noto Serif\"", "\"Noto Serif\", \"Noto Sans Symbols2\""), LAYOUT_BODY);
        }
        if (!style.contains(DEFAULT_ASSET) && style.contains("asset:dp-noto-serif-regular")) {
            style = LEGACY_BODY.matcher(style).replaceAll("");
        }
        if (!style.contains(DEFAULT_ASSET) && BODY_FONT.matcher(style).find() && style.contains("@font-face")) return source;

        var family = DocumentFonts.defaultFamily();
        String rest = source.substring(marker.start());
        if (style.contains(DEFAULT_ASSET)
                && !style.contains("font-family: \"" + family.name() + "\"; src: url(" + DEFAULT_ASSET + ")")) {
            style = MANAGED_FACES.matcher(MANAGED_BODY.matcher(style).replaceFirst("")).replaceAll("");
            rest = MANAGED_ASSETS.matcher(rest).replaceAll("");
        }
        var families = new ArrayList<String>();
        families.add(family.name());
        StringBuilder assets = new StringBuilder();
        if (style.contains(DEFAULT_ASSET)) {
            style = MANAGED_BODY.matcher(style).replaceFirst("");
        } else {
            var fonts = DEFAULTS.computeIfAbsent(family, PmdFonts::font);
            style = fonts.styles() + style;
            assets.append(fonts.assets());
        }
        for (Fallback fallback : FALLBACKS) {
            if (family.name().equals(fallback.family()) || !fallback.required().matcher(source).region(0, styleStart).find()) continue;
            families.add(fallback.family());
            if (!style.contains("asset:" + fallback.id())) {
                var fonts = FallbackFonts.FONTS.computeIfAbsent(fallback, PmdFonts::loadFallback);
                style += fonts.styles();
                assets.append(fonts.assets());
            }
        }
        String bodyRule = "body { font-family: \"" + String.join("\", \"", families) + "\"; }\n";
        return source.substring(0, styleStart) + (hasStyle ? "" : "%PMD:style\n") + bodyRule + style + assets
            + rest;
    }

    /** Excludes only the exact font assets added by this service from the source length limit. */
    public static int embeddedDefaultLength(String source) {
        if (!source.contains(DEFAULT_ASSET)) return 0;
        var fonts = DEFAULTS.computeIfAbsent(DocumentFonts.defaultFamily(), PmdFonts::font);
        return source.contains(fonts.assets()) ? fonts.assets().length() : 0;
    }

    private static Fonts font(DocumentFonts.Family family) {
        var style = new StringBuilder();
        var assets = new StringBuilder();
        appendFont(style, assets, family.name(), "regular", family.regular(), "400", "normal");
        appendFont(style, assets, family.name(), "bold", family.bold(), "700", "normal");
        appendFont(style, assets, family.name(), "italic", family.italic(), "400", "italic");
        appendFont(style, assets, family.name(), "bolditalic", family.boldItalic(), "700", "italic");
        return new Fonts(style.toString(), assets.toString());
    }

    private static void appendFont(StringBuilder style, StringBuilder assets, String family, String face, Path file,
                                   String weight, String slant) {
        if (file == null) return;
        String id = "dp-default-" + face;
        appendFace(style, family, id, weight, slant);
        try {
            assets.append(fontAsset(id, Files.readAllBytes(file)));
        } catch (IOException error) {
            throw new IllegalStateException("PMD_FONT_RESOURCE_INVALID: " + file, error);
        }
    }

    private static final class FallbackFonts {
        static final Map<Fallback, Fonts> FONTS = new ConcurrentHashMap<>();
    }

    private static Fonts loadFallback(Fallback fallback) {
        var style = new StringBuilder();
        appendFace(style, fallback.family(), fallback.id(), "400", "normal");
        if (!"Noto Serif".equals(fallback.family())) {
            appendFace(style, fallback.family(), fallback.id(), "700", "normal");
            appendFace(style, fallback.family(), fallback.id(), "400", "italic");
            appendFace(style, fallback.family(), fallback.id(), "700", "italic");
        }
        try (var font = PmdFonts.class.getResourceAsStream("/pmd-fonts/" + fallback.file())) {
            if (font == null) throw new IllegalStateException("PMD_FONT_RESOURCE_MISSING: " + fallback.id());
            return new Fonts(style.toString(), fontAsset(fallback.id(), font.readAllBytes()));
        } catch (IOException error) {
            throw new IllegalStateException("PMD_FONT_RESOURCE_INVALID: " + fallback.id(), error);
        }
    }

    private record Fallback(String family, String id, String file, Pattern required) {}

    private static void appendFace(StringBuilder style, String family, String id, String weight, String slant) {
        style.append("@font-face { font-family: \"").append(family).append("\"; src: url(asset:")
            .append(id).append("); font-weight: ").append(weight).append("; font-style: ").append(slant).append("; }\n");
    }

    private static String fontAsset(String id, byte[] bytes) {
        return "%PMD:asset " + id + " font/ttf base64\n"
            + Base64.getMimeEncoder(76, new byte[]{'\n'}).encodeToString(bytes) + "\n";
    }

    private record Fonts(String styles, String assets) {}
}
