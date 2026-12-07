package ru.mioasis.yaml.engine.pipeline;

/**
 * Ошибка, возникшая при обработке YAML-шаблона.
 * Ошибки накапливаются в {@link PipelineContext} и по умолчанию
 * дописываются в результат в виде YAML-комментариев.
 *
 * @param type       тип ошибки
 * @param message    сообщение с машинным кодом в начале ({@code CODE: details})
 * @param source     переменная, тег или файл, вызвавший ошибку
 * @param stackTrace усечённый стек (только для внутренних сбоев стратегий)
 * @param line       строка исходного шаблона (1-based) или -1
 */
public record EngineError(ErrorType type, String message, String source, String stackTrace, int line) {

    public EngineError(ErrorType type, String message, String source, int line) {
        this(type, message, source, null, line);
    }

    public EngineError(ErrorType type, String message) {
        this(type, message, null, null, -1);
    }

    /** Машинный код ошибки — часть сообщения до первого двоеточия. */
    public String code() {
        if (message == null) return "INTERNAL_ERROR";
        int colon = message.indexOf(':');
        return colon > 0 ? message.substring(0, colon) : message;
    }

    public enum ErrorType {
        /** Ошибка рендеринга Jinjava (синтаксис выражения, неизвестный фильтр). */
        RENDERING,
        /** Обращение к отсутствующей переменной или полю данных. */
        UNDEFINED_VARIABLE,
        /** Значение нельзя безопасно подставить в скаляр выбранного стиля. */
        SCALAR_STYLE,
        /** Ошибка модификатора (фильтра Jinjava) или обращения к нему. */
        MODIFIER,
        /** Ошибка include/import. */
        INCLUDE,
        /** Результат рендеринга не является корректным YAML. */
        YAML_SYNTAX,
        /** Прочая ошибка (внутренний сбой стратегии). */
        OTHER
    }
}
