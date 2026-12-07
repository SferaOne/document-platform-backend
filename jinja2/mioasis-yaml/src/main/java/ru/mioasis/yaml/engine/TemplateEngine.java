package ru.mioasis.yaml.engine;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ru.mioasis.yaml.document.YamlDocument;
import ru.mioasis.yaml.engine.pipeline.EngineError;
import ru.mioasis.yaml.engine.pipeline.ErrorRenderer;
import ru.mioasis.yaml.engine.pipeline.PipelineContext;
import ru.mioasis.yaml.engine.pipeline.TagStrategy;
import ru.mioasis.yaml.engine.tag.includes.IncludeStrategy;
import ru.mioasis.yaml.engine.tag.jinjava.JinjavaStrategy;
import ru.mioasis.yaml.engine.tag.jinjava.ScalarEscapeStrategy;
import ru.mioasis.yaml.engine.tag.yaml.YamlValidationStrategy;

/**
 * Движок YAML-шаблонов.
 *
 * <p>Модель обработки: документ
 * последовательно проходит стратегии, отсортированные по приоритету, ошибки
 * накапливаются и не прерывают обработку.
 *
 * <pre>
 *   2  IncludeStrategy              {% include 'file.yaml' %} / {% from 'file.yaml' import key %}
 *   5  ScalarEscapeStrategy         {{ expr }} → {{ (expr) | yaml_scalar('double') }}
 *  12  JinjavaStrategy              {{ }}, {% if %}, {% for %}
 *  20  YamlValidationStrategy       разбор результата SnakeYAML
 * </pre>
 *
 * <p>Использование:
 * <pre>
 *   YamlRenderResult result = new TemplateEngine(Path.of("layout.yaml"), data).render();
 *   result.json();     // дерево результата
 *   result.errors();   // диагностика
 * </pre>
 */
public final class TemplateEngine {

    private static final Logger log = LoggerFactory.getLogger(TemplateEngine.class);

    private final Path templatePath;
    private final Map<String, Object> data;
    private final List<TagStrategy> customStrategies = new ArrayList<>();

    private String errorLanguage = "ru";
    private String baseDir;
    private Map<String, String> resources = Map.of();
    private boolean strict;
    private boolean errorsInOutput = true;

    public TemplateEngine(Path templatePath, Map<String, Object> data) {
        this.templatePath = templatePath;
        this.data = data != null ? data : new LinkedHashMap<>();
        if (templatePath != null && templatePath.getParent() != null) {
            this.baseDir = templatePath.getParent().toString();
        }
    }

    /** Дополнительная стратегия; выполняется вместе с остальными по приоритету. */
    public TemplateEngine withStrategy(TagStrategy strategy) {
        if (strategy != null) customStrategies.add(strategy);
        return this;
    }

    /** Язык сообщений об ошибках: {@code ru} (по умолчанию) или {@code en}. */
    public TemplateEngine withErrorLanguage(String language) {
        this.errorLanguage = language != null ? language : "ru";
        return this;
    }

    /** Каталог для include/import из файловой системы. */
    public TemplateEngine withBaseDir(String baseDir) {
        this.baseDir = baseDir;
        return this;
    }

    /** In-memory YAML-ресурсы для include/import (приоритетнее файловой системы). */
    public TemplateEngine withResources(Map<String, String> resources) {
        this.resources = resources != null ? resources : Map.of();
        return this;
    }

    /**
     * Строгий режим: первая ошибка выбрасывается как {@link YamlTemplateException}
     * вместо дописывания в результат.
     */
    public TemplateEngine withStrict(boolean strict) {
        this.strict = strict;
        return this;
    }

    /** Дописывать ли блок ошибок в результат (по умолчанию да). */
    public TemplateEngine withErrorsInOutput(boolean errorsInOutput) {
        this.errorsInOutput = errorsInOutput;
        return this;
    }

    /** Рендерит шаблон из файла. */
    public YamlRenderResult render() throws IOException {
        if (templatePath == null) throw new IllegalStateException("TEMPLATE_PATH_REQUIRED");
        if (!Files.exists(templatePath)) {
            throw new FileNotFoundException("Template not found: " + templatePath);
        }
        return render(Files.readString(templatePath, StandardCharsets.UTF_8));
    }

    /** Рендерит переданный текст шаблона. */
    public YamlRenderResult render(String source) {
        YamlDocument document = new YamlDocument(templatePath, source, resources, baseDir);
        PipelineContext context = new PipelineContext()
            .setData(data)
            .setDocument(document)
            .setErrorLanguage(errorLanguage);

        for (TagStrategy strategy : determineStrategies()) {
            context.addStrategy(strategy);
        }
        context.execute();

        List<EngineError> errors = List.copyOf(context.getErrors());
        if (!errors.isEmpty()) {
            log.warn("YAML template processed with {} error(s): {}", errors.size(), errors.get(0).message());
        }
        if (strict && !errors.isEmpty()) {
            throw new YamlTemplateException(errors.get(0));
        }

        String text = document.getText();
        if (!errors.isEmpty() && errorsInOutput) {
            text = new ErrorRenderer(errors, errorLanguage).render(text);
        }
        return new YamlRenderResult(text, document.getTree(), errors);
    }

    /** Рендерит файл и сохраняет результат. */
    public Path process(Path outputPath) throws IOException {
        YamlRenderResult result = render();
        Files.writeString(outputPath, result.text(), StandardCharsets.UTF_8);
        log.info("YAML template processed: {}", outputPath);
        return outputPath;
    }

    /**
     * Утилита для рендеринга строки без файла.
     */
    public static YamlRenderResult render(String source, Map<String, Object> data) {
        return new TemplateEngine(null, data).render(source);
    }

    /**
     * Полный pipeline. В отличие от mioasis-docx, где набор стратегий выбирается по
     * найденным тегам, здесь стратегии добавляются всегда: include может вставить
     * фрагмент с {@code {{ ... }}}, которого нет в исходном файле, поэтому решение
     * о наборе стратегий нельзя принимать только по тексту шаблона.
     * Каждая стратегия при отсутствии своих тегов возвращает текст без изменений.
     */
    private List<TagStrategy> determineStrategies() {
        List<TagStrategy> strategies = new ArrayList<>();
        strategies.add(new IncludeStrategy());
        strategies.add(new ScalarEscapeStrategy());
        strategies.add(new JinjavaStrategy());
        strategies.add(new YamlValidationStrategy());
        strategies.addAll(customStrategies);
        return strategies;
    }
}
