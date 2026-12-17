package io.mioasis.document.model;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Resolves the installed font family shared by the document renderers. */
public final class DocumentFonts {
    public record Family(String name, List<String> aliases, Path regular, Path bold, Path italic, Path boldItalic) {}

    private static final String DIRS_PROPERTY = "document.pdf.font.dirs";
    private static final String FAMILY_PROPERTY = "document.pdf.font.family";

    private record FontNames(String name, List<String> aliases,
                          String regular, String bold, String italic, String boldItalic) {}

    /** Точные семейства идут первыми, чтобы их имена не перекрывались алиасами метрических аналогов. */
    private static final List<FontNames> FAMILIES = List.of(
            new FontNames("Arial", List.of("Helvetica"),
                    "arial.ttf", "arialbd.ttf", "ariali.ttf", "arialbi.ttf"),
            new FontNames("Times New Roman", List.of("Times"),
                    "times.ttf", "timesbd.ttf", "timesi.ttf", "timesbi.ttf"),
            new FontNames("Courier New", List.of("Courier"),
                    "cour.ttf", "courbd.ttf", "couri.ttf", "courbi.ttf"),
            new FontNames("Liberation Sans", List.of("Helvetica", "sans-serif"),
                    "liberationsans-regular.ttf", "liberationsans-bold.ttf",
                    "liberationsans-italic.ttf", "liberationsans-bolditalic.ttf"),
            new FontNames("Liberation Serif", List.of("Times", "serif"),
                    "liberationserif-regular.ttf", "liberationserif-bold.ttf",
                    "liberationserif-italic.ttf", "liberationserif-bolditalic.ttf"),
            new FontNames("Liberation Mono", List.of("Courier", "monospace"),
                    "liberationmono-regular.ttf", "liberationmono-bold.ttf",
                    "liberationmono-italic.ttf", "liberationmono-bolditalic.ttf"),
            new FontNames("DejaVu Sans", List.of("sans-serif"),
                    "dejavusans.ttf", "dejavusans-bold.ttf", "dejavusans-oblique.ttf", "dejavusans-boldoblique.ttf"),
            new FontNames("DejaVu Serif", List.of("serif"),
                    "dejavuserif.ttf", "dejavuserif-bold.ttf", "dejavuserif-italic.ttf", "dejavuserif-bolditalic.ttf"),
            new FontNames("DejaVu Sans Mono", List.of("monospace"),
                    "dejavusansmono.ttf", "dejavusansmono-bold.ttf",
                    "dejavusansmono-oblique.ttf", "dejavusansmono-boldoblique.ttf"),
            new FontNames("Noto Sans", List.of("sans-serif"),
                    "notosans-regular.ttf", "notosans-bold.ttf", "notosans-italic.ttf", "notosans-bolditalic.ttf"),
            new FontNames("Noto Serif", List.of("serif"),
                    "notoserif-regular.ttf", "notoserif-bold.ttf", "notoserif-italic.ttf", "notoserif-bolditalic.ttf")
    );

    private static final List<String> FAMILY_PREFERENCE =
            List.of("Liberation Sans", "Arial", "DejaVu Sans", "Noto Sans");

    private DocumentFonts() {}

    public static List<Family> installed() {
        return Installed.FAMILIES;
    }

    private static final class Installed {
        static final List<Family> FAMILIES = scanFamilies();
    }

    public static Family defaultFamily() {
        String requested = System.getProperty(FAMILY_PROPERTY, "").trim();
        if (!requested.isEmpty()) {
            return installed().stream().filter(font -> font.name().equals(requested)).findFirst()
                .orElseThrow(() -> new IllegalStateException("FONT_NOT_FOUND: " + requested
                    + "; найдены: " + installed().stream().map(Family::name).toList()
                    + "; каталоги поиска: " + dirs() + "; переопределение: -D" + DIRS_PROPERTY));
        }
        for (String preferred : FAMILY_PREFERENCE) {
            for (Family family : installed()) {
                if (preferred.equals(family.name())) return family;
            }
        }
        return installed().stream().findFirst().orElseThrow(() -> new IllegalStateException(
            "FONT_NOT_FOUND: не найдено ни одного TTF/OTF шрифта в " + dirs()
                + "; укажите каталог через -D" + DIRS_PROPERTY));
    }

    private static List<Family> scanFamilies() {
        Map<String, Path> files = scanFontFiles();
        var installed = new ArrayList<Family>();
        for (FontNames family : FAMILIES) {
            Path regular = files.get(family.regular());
            if (regular != null) {
                installed.add(new Family(family.name(), family.aliases(), regular, files.get(family.bold()),
                    files.get(family.italic()), files.get(family.boldItalic())));
            }
        }
        return List.copyOf(installed);
    }

    private static Map<String, Path> scanFontFiles() {
        Map<String, Path> files = new HashMap<>();
        for (Path dir : dirs()) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(dir, 8)) {
                walk.filter(Files::isRegularFile).forEach(path -> {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.endsWith(".ttf") || name.endsWith(".otf")) {
                        files.putIfAbsent(name, path);
                    }
                });
            } catch (IOException | RuntimeException ignored) {
                // каталог недоступен — пропускаем
            }
        }
        return files;
    }

    private static List<Path> dirs() {
        String configured = System.getProperty(DIRS_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            List<Path> custom = new ArrayList<>();
            for (String part : configured.split(File.pathSeparator)) {
                if (!part.isBlank()) {
                    custom.add(Path.of(part.trim()));
                }
            }
            return custom;
        }
        String home = System.getProperty("user.home", "");
        return List.of(
                Path.of("/usr/share/fonts"),
                Path.of("/usr/local/share/fonts"),
                Path.of("/usr/share/X11/fonts"),
                Path.of(home, ".fonts"),
                Path.of(home, ".local/share/fonts"),
                Path.of("/Library/Fonts"),
                Path.of("/System/Library/Fonts"),
                Path.of("/System/Library/Fonts/Supplemental"),
                Path.of("C:/Windows/Fonts")
        );
    }

}
