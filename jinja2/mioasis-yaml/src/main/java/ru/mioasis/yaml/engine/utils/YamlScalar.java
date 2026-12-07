package ru.mioasis.yaml.engine.utils;

import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Работа со скалярами YAML: определение стиля кавычек вокруг плейсхолдера
 * и экранирование подставленного значения под этот стиль.
 *
 * <p>Логика перенесена из LayoutProcessor (модуль layout-processing), где она
 * проверена на сценариях 01–12: значение подставляется в YAML-скаляр и должно
 * быть экранировано именно под его стиль, иначе документ ломается.
 */
public final class YamlScalar {

    public static final String DOUBLE = "double";
    public static final String SINGLE = "single";
    public static final String BLOCK = "block";
    public static final String PLAIN = "plain";


    private static final Pattern BLOCK_SCALAR_HEAD = Pattern.compile("[|>][-+]?[0-9]*$");
    private static final ObjectMapper JSON = new ObjectMapper();

    private YamlScalar() {
    }

    /**
     * Стиль YAML-скаляра, внутри которого находится позиция {@code pos}:
     * {@code double}, {@code single}, {@code block} или {@code plain}.
     */
    public static String style(String source, int pos) {
        int lineStart = source.lastIndexOf('\n', pos - 1) + 1;
        String previous = previousNonEmptyLine(source, lineStart);
        if (previous != null && BLOCK_SCALAR_HEAD.matcher(previous.stripTrailing()).find()) return BLOCK;

        String prefix = source.substring(lineStart, pos);
        char quote = 0;
        for (int i = 0; i < prefix.length(); i++) {
            char c = prefix.charAt(i);
            if (quote == '"') {
                if (c == '\\') i++;
                else if (c == '"') quote = 0;
            } else if (quote == '\'') {
                if (c == '\'') {
                    if (i + 1 < prefix.length() && prefix.charAt(i + 1) == '\'') i++;
                    else quote = 0;
                }
            } else if (c == '"') {
                quote = '"';
            } else if (c == '\'') {
                quote = '\'';
            } else if (c == '#' && (i == 0 || Character.isWhitespace(prefix.charAt(i - 1)))) {
                break;
            }
        }
        if (quote == '"') return DOUBLE;
        if (quote == '\'') return SINGLE;
        return PLAIN;
    }

    /**
     * Проверяет, что выражение занимает весь plain-скаляр целиком
     * ({@code key: {{ x }}}, {@code - {{ x }}}, {@code [{{ x }}]}).
     * Внутри plain-скаляра произвольная склейка недопустима: значение
     * неизвестного типа может изменить структуру документа.
     */
    public static boolean isWholeScalar(String source, int start, int end) {
        int lineEnd = source.indexOf('\n', end);
        String tail = source.substring(end, lineEnd < 0 ? source.length() : lineEnd).strip();
        if (!tail.isEmpty() && !tail.startsWith("#")) return false;
        int lineStart = source.lastIndexOf('\n', start - 1) + 1;
        String before = source.substring(lineStart, start).stripTrailing();
        return before.endsWith(":") || before.endsWith("-") || before.endsWith("[") || before.endsWith(",");
    }

    /**
     * Экранирует значение под стиль скаляра.
     *
     * @throws IllegalArgumentException если значение нельзя представить в стиле
     */
    public static String escape(Object value, String style) {
        return escape(value, style, null);
    }

    /**
     * Экранирует значение под стиль скаляра.
     *
     * @param indent отступ строки плейсхолдера: используется для block-скаляра,
     *               чтобы каждая строка многострочного значения сохранила отступ
     * @throws IllegalArgumentException если значение нельзя представить в стиле
     */
    public static String escape(Object value, String style, String indent) {
        String actual = style != null ? style : DOUBLE;
        switch (actual) {
            case BLOCK: {
                String text = value == null ? "" : String.valueOf(value).replace("\r\n", "\n");
                if (indent == null || indent.isEmpty()) return text;
                return text.replace("\n", "\n" + indent);
            }
            case SINGLE: {
                String text = value == null ? "" : String.valueOf(value);
                if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
                    throw new IllegalArgumentException(
                        "TEMPLATE_SCALAR_STYLE_UNSUPPORTED: перенос строки в single-quoted scalar; "
                            + "используйте double-quoted scalar");
                }
                return text.replace("'", "''");
            }
            case PLAIN:
                return json(value);
            default: {
                String escaped = json(value == null ? "" : String.valueOf(value));
                return escaped.substring(1, escaped.length() - 1);
            }
        }
    }

    /** JSON-представление значения — валидный YAML-скаляр с сохранением типа. */
    public static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("YAML_SCALAR_ESCAPE_ERROR", e);
        }
    }

    /** Номер строки (1-based) для позиции в тексте. */
    public static int lineOf(String text, int pos) {
        if (text == null || pos < 0) return -1;
        int line = 1;
        int limit = Math.min(pos, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') line++;
        }
        return line;
    }

    /** Ведущие пробелы/табуляции строки, в которой находится позиция. */
    public static String lineIndent(String text, int pos) {
        if (text == null || pos < 0) return "";
        int lineStart = text.lastIndexOf('\n', pos - 1) + 1;
        int i = lineStart;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '	')) i++;
        return text.substring(lineStart, i);
    }

    private static String previousNonEmptyLine(String source, int lineStart) {
        int end = lineStart - 1;
        while (end > 0) {
            int start = source.lastIndexOf('\n', end - 1) + 1;
            String line = source.substring(start, end);
            if (!line.isBlank()) return line;
            end = start - 1;
        }
        return null;
    }
}
