package io.mioasis.document.pdf;

import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.FopFactoryBuilder;
import org.apache.fop.apps.io.ResourceResolverFactory;
import org.apache.fop.configuration.Configuration;
import org.apache.fop.configuration.ConfigurationException;
import org.apache.fop.configuration.DefaultConfigurationBuilder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Регистрирует системные TTF/OTF-шрифты в FOP.
 *
 * Без явной регистрации FOP использует встроенные Type 1 шрифты (Times, Helvetica, Courier)
 * с кодировкой WinAnsi: любой символ вне Latin-1 (например, кириллица) рисуется как '#'.
 * Здесь мы находим реальные файлы шрифтов на диске и встраиваем их в PDF.
 *
 * Каталоги поиска можно переопределить через -Ddocument.pdf.font.dirs=/path1:/path2,
 * семейство по умолчанию — через -Ddocument.pdf.font.family=DejaVu Sans.
 */
final class PdfFonts {
    static final String DIRS_PROPERTY = "document.pdf.font.dirs";
    static final String FAMILY_PROPERTY = "document.pdf.font.family";

    private record Family(String name, List<String> aliases,
                          String regular, String bold, String italic, String boldItalic) {}

    /** Точные семейства идут первыми, чтобы их имена не перекрывались алиасами метрических аналогов. */
    private static final List<Family> FAMILIES = List.of(
            new Family("Arial", List.of("Helvetica"),
                    "arial.ttf", "arialbd.ttf", "ariali.ttf", "arialbi.ttf"),
            new Family("Times New Roman", List.of("Times"),
                    "times.ttf", "timesbd.ttf", "timesi.ttf", "timesbi.ttf"),
            new Family("Courier New", List.of("Courier"),
                    "cour.ttf", "courbd.ttf", "couri.ttf", "courbi.ttf"),
            new Family("Liberation Sans", List.of("Helvetica", "sans-serif"),
                    "liberationsans-regular.ttf", "liberationsans-bold.ttf",
                    "liberationsans-italic.ttf", "liberationsans-bolditalic.ttf"),
            new Family("Liberation Serif", List.of("Times", "serif"),
                    "liberationserif-regular.ttf", "liberationserif-bold.ttf",
                    "liberationserif-italic.ttf", "liberationserif-bolditalic.ttf"),
            new Family("Liberation Mono", List.of("Courier", "monospace"),
                    "liberationmono-regular.ttf", "liberationmono-bold.ttf",
                    "liberationmono-italic.ttf", "liberationmono-bolditalic.ttf"),
            new Family("DejaVu Sans", List.of("sans-serif"),
                    "dejavusans.ttf", "dejavusans-bold.ttf", "dejavusans-oblique.ttf", "dejavusans-boldoblique.ttf"),
            new Family("DejaVu Serif", List.of("serif"),
                    "dejavuserif.ttf", "dejavuserif-bold.ttf", "dejavuserif-italic.ttf", "dejavuserif-bolditalic.ttf"),
            new Family("DejaVu Sans Mono", List.of("monospace"),
                    "dejavusansmono.ttf", "dejavusansmono-bold.ttf",
                    "dejavusansmono-oblique.ttf", "dejavusansmono-boldoblique.ttf"),
            new Family("Noto Sans", List.of("sans-serif"),
                    "notosans-regular.ttf", "notosans-bold.ttf", "notosans-italic.ttf", "notosans-bolditalic.ttf"),
            new Family("Noto Serif", List.of("serif"),
                    "notoserif-regular.ttf", "notoserif-bold.ttf", "notoserif-italic.ttf", "notoserif-bolditalic.ttf")
    );

    private static final List<String> FAMILY_PREFERENCE =
            List.of("Liberation Sans", "Arial", "DejaVu Sans", "Noto Sans");

    private static volatile FopFactory factory;
    private static volatile String defaultFamily;

    private PdfFonts() {}

    static synchronized FopFactory factory() {
        if (factory == null) {
            init();
        }
        return factory;
    }

    static synchronized String defaultFamily() {
        if (factory == null) {
            init();
        }
        return defaultFamily;
    }

    private static void init() {
        Map<String, Path> files = scanFontFiles();
        Set<String> found = new LinkedHashSet<>();
        for (Family family : FAMILIES) {
            if (files.containsKey(family.regular())) {
                found.add(family.name());
            }
        }

        String requested = System.getProperty(FAMILY_PROPERTY);
        if (requested != null && !requested.isBlank()) {
            if (!found.contains(requested.trim())) {
                throw new IllegalStateException("FONT_NOT_FOUND: " + requested + " (найдены: " + found
                        + "); каталоги поиска: " + dirs() + ", переопределение: -D" + DIRS_PROPERTY);
            }
            defaultFamily = requested.trim();
        } else {
            defaultFamily = FAMILY_PREFERENCE.stream().filter(found::contains).findFirst()
                    .orElseGet(() -> found.stream().findFirst().orElseThrow(() -> new IllegalStateException(
                            "FONT_NOT_FOUND: не найдено ни одного TTF/OTF шрифта в " + dirs()
                                    + "; укажите каталог через -D" + DIRS_PROPERTY)));
        }

        // Секция <fonts> должна находиться внутри <renderer>: именно оттуда PDF-рендерер
        // берёт список встраиваемых шрифтов. Глобальная <fonts> задаёт только подстановки.
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<fop version=\"1.0\"><renderers><renderer mime=\"application/pdf\"><fonts>");
        Set<String> taken = new HashSet<>();
        for (Family family : FAMILIES) {
            Path regular = files.get(family.regular());
            if (regular == null) {
                continue;
            }
            List<String> names = new ArrayList<>();
            names.add(family.name());
            if (family.name().equals(defaultFamily)) {
                names.add("any"); // fallback для неизвестных font-family
            }
            for (String alias : family.aliases()) {
                if (!taken.contains(alias)) {
                    names.add(alias);
                }
            }
            appendFont(xml, regular, names, "normal", "normal");
            appendFont(xml, files.get(family.bold()), names, "normal", "bold");
            appendFont(xml, files.get(family.italic()), names, "italic", "normal");
            appendFont(xml, files.get(family.boldItalic()), names, "italic", "bold");
            taken.addAll(names);
        }
        xml.append("</fonts></renderer></renderers></fop>");

        try {
            Configuration configuration = new DefaultConfigurationBuilder()
                    .build(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)));
            FopFactoryBuilder builder = new FopFactoryBuilder(new File(".").toURI(),
                    ResourceResolverFactory.createDefaultResourceResolver());
            builder.setConfiguration(configuration);
            factory = builder.build();
        } catch (ConfigurationException e) {
            throw new IllegalStateException("PDF_FONT_CONFIG_ERROR: " + e.getMessage(), e);
        }
    }

    private static void appendFont(StringBuilder xml, Path file, List<String> names,
                                   String style, String weight) {
        if (file == null) {
            return;
        }
        xml.append("<font embed-url=\"").append(escape(file.toUri().toString())).append("\">");
        for (String name : names) {
            xml.append("<font-triplet name=\"").append(escape(name))
                    .append("\" style=\"").append(style)
                    .append("\" weight=\"").append(weight).append("\"/>");
        }
        xml.append("</font>");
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

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
