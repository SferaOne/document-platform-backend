package ru.mioasis.yaml.document;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Обёртка над YAML-документом — аналог DocxDocument / XlsxDocument.
 * Хранит исходный текст шаблона, который стратегии последовательно
 * переписывают, и дерево, полученное после разбора результата.
 */
public final class YamlDocument {

    private final Path templatePath;
    private final Map<String, String> resources;
    private final String baseDir;

    private String text;
    private Object tree;

    /**
     * @param templatePath путь к шаблону (может быть {@code null} при рендеринге строки)
     * @param text         исходный текст YAML-шаблона
     * @param resources    именованные YAML-ресурсы для include/import (может быть {@code null})
     * @param baseDir      каталог для include/import из файловой системы (может быть {@code null})
     */
    public YamlDocument(Path templatePath, String text, Map<String, String> resources, String baseDir) {
        this.templatePath = templatePath;
        this.text = text != null ? text : "";
        this.resources = resources != null ? resources : Map.of();
        this.baseDir = baseDir;
    }

    public Path getTemplatePath() {
        return templatePath;
    }

    public Map<String, String> getResources() {
        return resources;
    }

    public String getBaseDir() {
        return baseDir;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text != null ? text : "";
    }

    /** Дерево Map/List/scalar, полученное SnakeYAML после рендеринга. */
    public Object getTree() {
        return tree;
    }

    public void setTree(Object tree) {
        this.tree = tree;
    }

    public void save(Path outputPath) throws IOException {
        Files.writeString(outputPath, text, StandardCharsets.UTF_8);
    }
}
