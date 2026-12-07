package ru.mioasis.yaml.engine.pipeline;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ru.mioasis.yaml.document.YamlDocument;

/**
 * Контекст выполнения pipeline обработки YAML-шаблона.
 * Передаётся между стратегиями для обмена данными.
 */
public class PipelineContext {

    /** Данные для подстановки в шаблон. */
    private Map<String, Object> data = new HashMap<>();

    /** Активные стратегии, выполняются в порядке приоритета. */
    private final List<TagStrategy> strategies = new ArrayList<>();

    /** Обрабатываемый документ. */
    private YamlDocument document;

    /** Временное хранилище для обмена данными между стратегиями. */
    private final Map<String, Object> scratch = new HashMap<>();

    /** Накопленные ошибки. */
    private final List<EngineError> errors = new ArrayList<>();

    /** Язык сообщений об ошибках (en или ru). */
    private String errorLanguage = "ru";

    public Map<String, Object> getData() {
        return data;
    }

    public PipelineContext setData(Map<String, Object> data) {
        this.data = data != null ? data : new HashMap<>();
        return this;
    }

    public List<TagStrategy> getStrategies() {
        return strategies;
    }

    public YamlDocument getDocument() {
        return document;
    }

    public PipelineContext setDocument(YamlDocument document) {
        this.document = document;
        return this;
    }

    public List<EngineError> getErrors() {
        return errors;
    }

    public String getErrorLanguage() {
        return errorLanguage;
    }

    public PipelineContext setErrorLanguage(String errorLanguage) {
        this.errorLanguage = errorLanguage != null ? errorLanguage : "ru";
        return this;
    }

    /** Добавляет стратегию, сохраняя уникальность по классу. */
    public PipelineContext addStrategy(TagStrategy strategy) {
        if (strategy == null) return this;
        for (TagStrategy existing : strategies) {
            if (existing.getClass() == strategy.getClass()) return this;
        }
        strategies.add(strategy);
        return this;
    }

    public void addError(EngineError error) {
        if (error != null) errors.add(error);
    }

    /**
     * Выполняет все стратегии в порядке приоритета.
     * Сбой стратегии не прерывает pipeline: ошибка сохраняется,
     * обработка продолжается следующей стратегией.
     */
    public void execute() {
        strategies.sort(Comparator.comparingInt(TagStrategy::getPriority));
        ErrorMessages messages = new ErrorMessages(errorLanguage);
        for (TagStrategy strategy : strategies) {
            try {
                strategy.process(this);
            } catch (RuntimeException e) {
                errors.add(new EngineError(
                    EngineError.ErrorType.OTHER,
                    messages.getStrategyFailed(strategy.getClass().getSimpleName(), e.getMessage()),
                    strategy.getClass().getSimpleName(),
                    truncateStackTrace(e),
                    -1
                ));
            }
        }
    }

    @SuppressWarnings("unchecked")
    public <T> T getScratch(String key, T defaultValue) {
        return (T) scratch.getOrDefault(key, defaultValue);
    }

    public void setScratch(String key, Object value) {
        scratch.put(key, value);
    }

    private static String truncateStackTrace(RuntimeException e) {
        StackTraceElement[] elements = e.getStackTrace();
        if (elements == null || elements.length == 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(elements.length, 5); i++) {
            sb.append(elements[i]).append('\n');
        }
        return sb.toString();
    }
}
