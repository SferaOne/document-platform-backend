package ru.mioasis.yaml.engine.pipeline;

import java.util.List;

/**
 * Дописывает накопленные ошибки в результат в виде YAML-комментариев.
 * В отличие от DOCX/XLSX, где ошибки встраиваются в документ как комментарии Word
 * или текст ячейки, у YAML нет форматирования — единственный безопасный носитель
 * диагностики это комментарий: он не влияет на разбор документа SnakeYAML.
 */
public final class ErrorRenderer {

    private static final String RULE = "-".repeat(63);

    private final List<EngineError> errors;
    private final ErrorMessages messages;

    public ErrorRenderer(List<EngineError> errors, String language) {
        this.errors = errors != null ? errors : List.of();
        this.messages = new ErrorMessages(language);
    }

    /** Возвращает YAML с дописанным блоком ошибок (или исходный текст, если ошибок нет). */
    public String render(String yaml) {
        if (errors.isEmpty()) return yaml;
        StringBuilder sb = new StringBuilder(yaml != null ? yaml : "");
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
        sb.append("# ").append(RULE).append('\n');
        sb.append("# ").append(messages.getErrorSectionTitle()).append('\n');
        for (int i = 0; i < errors.size(); i++) {
            EngineError error = errors.get(i);
            sb.append("# ").append(i + 1).append(". [")
                .append(messages.getErrorTypeName(error.type())).append("] ")
                .append(error.message());
            if (error.line() > 0) {
                sb.append(" (").append(messages.getLineLabel()).append(": ").append(error.line()).append(')');
            } else if (error.source() != null && !error.source().isBlank()) {
                sb.append(" (").append(messages.getSourceLabel()).append(": ").append(error.source()).append(')');
            }
            sb.append('\n');
        }
        sb.append("# ").append(RULE).append('\n');
        return sb.toString();
    }
}
