package ru.mioasis.yaml.engine.pipeline;

/**
 * Локализованные сообщения об ошибках обработки шаблона (en / ru).
 * Набор сообщений повторяет ErrorMessages из mioasis-docx/mioasis-xlsx,
 * дополненный YAML-специфичными кодами.
 */
public class ErrorMessages {

    private final String language;

    public ErrorMessages(String language) {
        this.language = language != null && language.toLowerCase().startsWith("ru") ? "ru" : "en";
    }

    public ErrorMessages() {
        this("ru");
    }

    public String getLanguage() {
        return language;
    }

    public boolean isRussian() {
        return "ru".equals(language);
    }

    // ==================== Типы ошибок ====================

    public String getErrorTypeName(EngineError.ErrorType type) {
        if (isRussian()) {
            return switch (type) {
                case RENDERING -> "Ошибка рендеринга";
                case UNDEFINED_VARIABLE -> "Переменная не найдена";
                case SCALAR_STYLE -> "Ошибка стиля YAML-скаляра";
                case MODIFIER -> "Ошибка модификатора";
                case INCLUDE -> "Ошибка включения";
                case YAML_SYNTAX -> "Ошибка синтаксиса YAML";
                case OTHER -> "Прочая ошибка";
            };
        }
        return switch (type) {
            case RENDERING -> "Rendering Error";
            case UNDEFINED_VARIABLE -> "Undefined Variable";
            case SCALAR_STYLE -> "YAML Scalar Style Error";
            case MODIFIER -> "Modifier Error";
            case INCLUDE -> "Include Error";
            case YAML_SYNTAX -> "YAML Syntax Error";
            case OTHER -> "Other Error";
        };
    }

    // ==================== Заголовки и метки ====================

    public String getErrorSectionTitle() {
        return isRussian() ? "Ошибки обработки шаблона" : "Template Processing Errors";
    }

    public String getLineLabel() {
        return isRussian() ? "строка" : "line";
    }

    public String getSourceLabel() {
        return isRussian() ? "источник" : "source";
    }

    // ==================== Сообщения стратегий ====================

    public String getRenderErrorPrefix() {
        return isRussian() ? "Ошибка рендеринга" : "Render error";
    }

    public String getStrategyFailed(String strategyName, String details) {
        String prefix = isRussian()
            ? "Стратегия " + strategyName + " завершилась с ошибкой"
            : "Strategy " + strategyName + " failed";
        return "STRATEGY_FAILED: " + prefix + ": " + details;
    }

    public String getIncludeFailed(String file, String details) {
        return isRussian()
            ? "INCLUDE_FAILED: Не удалось включить " + file + ": " + details
            : "INCLUDE_FAILED: Failed to include " + file + ": " + details;
    }

    public String getModifierNotFound(String name) {
        return isRussian()
            ? "MODIFIER_NOT_FOUND: модификатор '" + name + "' не зарегистрирован"
            : "MODIFIER_NOT_FOUND: modifier '" + name + "' is not registered";
    }

    public String getModifierFailed(String name, String details) {
        return isRussian()
            ? "MODIFIER_FAILED: модификатор '" + name + "': " + details
            : "MODIFIER_FAILED: modifier '" + name + "': " + details;
    }

    public String getYamlSyntax(String details) {
        return isRussian()
            ? "YAML_SYNTAX_ERROR: " + details
            : "YAML_SYNTAX_ERROR: " + details;
    }

    public String getEmptyRender() {
        return isRussian()
            ? "TEMPLATE_RENDER_ERROR: рендеринг вернул пустой результат"
            : "TEMPLATE_RENDER_ERROR: rendering produced an empty result";
    }

    public String getUndefined(String paths) {
        return "TEMPLATE_UNDEFINED_VARIABLE: " + paths;
    }

    // ==================== Перевод сообщений Jinjava ====================

    /**
     * Переводит типовые сообщения Jinjava на русский язык.
     * Незнакомые сообщения возвращаются без изменений.
     */
    public String translateJinjavaError(String englishMessage) {
        if (englishMessage == null || !isRussian()) return englishMessage;
        String trimmed = englishMessage.trim();

        if (trimmed.matches("Reference\\s+'[^']+'\\s+is\\s+undefined\\.?")) {
            return trimmed.replaceAll("Reference\\s+'([^']+)'\\s+is\\s+undefined\\.?", "Ссылка на '$1' не определена");
        }
        if (trimmed.matches("Reference\\s+\"[^\"]+\"\\s+is\\s+undefined\\.?")) {
            return trimmed.replaceAll("Reference\\s+\"([^\"]+)\"\\s+is\\s+undefined\\.?", "Ссылка на \"$1\" не определена");
        }
        if (trimmed.matches("\\S+\\s+has\\s+no\\s+such\\s+function\\.?")) {
            return trimmed.replaceAll("(\\S+)\\s+has\\s+no\\s+such\\s+function\\.?", "'$1' не является функцией");
        }
        if (trimmed.matches("Unknown\\s+token\\s+found\\s*:\\s*.+")) {
            return trimmed.replaceAll("Unknown\\s+token\\s+found\\s*:\\s*(.+)", "Неизвестный токен: $1");
        }
        if (trimmed.matches("Unknown\\s+token\\s*:\\s*.+")) {
            return trimmed.replaceAll("Unknown\\s+token\\s*:\\s*(.+)", "Неизвестный токен: $1");
        }
        if (trimmed.matches("Cannot\\s+parse\\s+.+")) {
            return trimmed.replaceAll("Cannot\\s+parse\\s+(.+)", "Не удалось разобрать: $1");
        }
        if (trimmed.matches("Expected\\s+.+")) {
            return trimmed.replaceAll("Expected\\s+(.+)", "Ожидалось: $1");
        }
        if (trimmed.matches("\\S+\\s+is\\s+not\\s+defined\\.?")) {
            return trimmed.replaceAll("(\\S+)\\s+is\\s+not\\s+defined\\.?", "'$1' не определена");
        }
        return englishMessage;
    }
}
