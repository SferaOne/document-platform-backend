package io.mioasis.document.pdf;

import io.mioasis.document.model.DocumentFonts;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.FopFactoryBuilder;
import org.apache.fop.apps.io.ResourceResolverFactory;
import org.apache.fop.configuration.Configuration;
import org.apache.fop.configuration.ConfigurationException;
import org.apache.fop.configuration.DefaultConfigurationBuilder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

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
    private static volatile FopFactory factory;


    private PdfFonts() {}

    static synchronized FopFactory factory() {
        if (factory == null) {
            init();
        }
        return factory;
    }

    static String defaultFamily() {
        return DocumentFonts.defaultFamily().name();
    }

    private static void init() {
        // Секция <fonts> должна находиться внутри <renderer>: именно оттуда PDF-рендерер
        // берёт список встраиваемых шрифтов. Глобальная <fonts> задаёт только подстановки.
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<fop version=\"1.0\"><renderers><renderer mime=\"application/pdf\"><fonts>");
        String selectedFamily = defaultFamily();
        Set<String> taken = new HashSet<>();
        for (var family : DocumentFonts.installed()) {
            List<String> names = new ArrayList<>();
            names.add(family.name());
            if (family.name().equals(selectedFamily)) {
                names.add("any"); // fallback для неизвестных font-family
            }
            for (String alias : family.aliases()) {
                if (!taken.contains(alias)) {
                    names.add(alias);
                }
            }
            appendFont(xml, family.regular(), names, "normal", "normal");
            appendFont(xml, family.bold(), names, "normal", "bold");
            appendFont(xml, family.italic(), names, "italic", "normal");
            appendFont(xml, family.boldItalic(), names, "italic", "bold");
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

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
