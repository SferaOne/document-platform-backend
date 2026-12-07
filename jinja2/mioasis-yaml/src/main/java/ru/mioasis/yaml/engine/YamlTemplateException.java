package ru.mioasis.yaml.engine;

import ru.mioasis.yaml.engine.pipeline.EngineError;

/**
 * Исключение строгого режима: pipeline собрал ошибки, и результат
 * нельзя считать валидным.
 *
 * <p>Сообщение сохраняет формат {@code CODE: details}, поэтому
 * ScenarioController платформы отдаёт его как 422 с полем {@code code}.
 */
public class YamlTemplateException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    private final transient String code;
    private final int line;
    private final transient EngineError error;

    public YamlTemplateException(EngineError error) {
        super(error != null ? error.message() : "INTERNAL_ERROR");
        this.error = error;
        this.code = error != null ? error.code() : "INTERNAL_ERROR";
        this.line = error != null ? error.line() : -1;
    }

    public String code() {
        return code;
    }

    /** Строка шаблона (1-based) или -1. */
    public int line() {
        return line;
    }

    public EngineError error() {
        return error;
    }
}
