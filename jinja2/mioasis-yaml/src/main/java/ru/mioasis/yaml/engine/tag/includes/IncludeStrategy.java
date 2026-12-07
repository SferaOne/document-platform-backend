package ru.mioasis.yaml.engine.tag.includes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.mioasis.yaml.document.YamlDocument;
import ru.mioasis.yaml.engine.pipeline.EngineError;
import ru.mioasis.yaml.engine.pipeline.ErrorMessages;
import ru.mioasis.yaml.engine.pipeline.PipelineContext;
import ru.mioasis.yaml.engine.pipeline.TagStrategy;
import ru.mioasis.yaml.engine.utils.YamlScalar;

/**
 * Include / import для YAML (priority 2).
 *
 * <pre>
 *   - {% include 'note.yaml' %}
 *   - {% from 'components.yaml' import block_2 %}
 * </pre>
 *
 * <p>Модель повторяет mioasis-docx IncludeStrategy (включение файла целиком и
 * импорт именованного блока), но на уровне строк YAML, а не параграфов DOCX:
 * директива должна занимать строку целиком, отступ строки сохраняется,
 * маркер списка переносится на первую строку вставки.
 *
 * <p>Импорт блока — это верхнеуровневый ключ YAML-файла, текстовый фрагмент
 * которого вставляется со снятием двух пробелов отступа (как в LayoutProcessor).
 * Текст читается до рендеринга, поэтому плейсхолдеры и {% if %} внутри
 * подключаемого файла обрабатываются общим pipeline.
 */
public class IncludeStrategy implements TagStrategy {

    private static final int MAX_DEPTH = 12;

    private static final Pattern INCLUDE = Pattern.compile(
        "(?m)^([ \\t]*)(?:- )?\\{%\\s*include\\s+['\"]([^'\"]+)['\"]\\s*%\\}[ \\t]*$");

    private static final Pattern IMPORT = Pattern.compile(
        "(?m)^([ \\t]*)(?:- )?\\{%\\s*from\\s+['\"]([^'\"]+)['\"]\\s+import\\s+(\\w+)\\s*%\\}[ \\t]*$");

    @Override
    public int getPriority() {
        return 2;
    }

    @Override
    public void process(PipelineContext context) {
        YamlDocument document = context.getDocument();
        if (document == null) return;
        String expanded = expand(document.getText(), context, new ArrayDeque<>(), 0);
        document.setText(expanded);
    }

    private String expand(String source, PipelineContext context, Deque<String> stack, int depth) {
        ErrorMessages messages = new ErrorMessages(context.getErrorLanguage());
        if (depth > MAX_DEPTH) {
            context.addError(new EngineError(EngineError.ErrorType.INCLUDE,
                "INCLUDE_DEPTH_LIMIT: превышена глубина вложенности include", null, -1));
            return source;
        }
        String included = expandMatches(source, context, stack, depth, INCLUDE, false, messages);
        return expandMatches(included, context, stack, depth, IMPORT, true, messages);
    }

    private String expandMatches(String source, PipelineContext context, Deque<String> stack, int depth,
                                 Pattern pattern, boolean imported, ErrorMessages messages) {
        Matcher matcher = pattern.matcher(source);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            String name = matcher.group(2);
            String indent = matcher.group(1);
            try {
                if (name.startsWith("/") || name.contains("..") || name.contains(":")) {
                    throw new IllegalArgumentException("INCLUDE_NOT_ALLOWED: " + name);
                }
                if (stack.contains(name)) {
                    throw new IllegalArgumentException("INCLUDE_CYCLE: " + name);
                }
                String fragment = load(name, context);
                if (imported) fragment = extractBlock(fragment, matcher.group(3));
                stack.push(name);
                try {
                    fragment = expand(fragment, context, stack, depth + 1);
                } finally {
                    stack.pop();
                }
                boolean listItem = matcher.group().substring(indent.length()).startsWith("- ");
                matcher.appendReplacement(out, Matcher.quoteReplacement(insert(fragment, indent, listItem)));
            } catch (IOException | RuntimeException e) {
                context.addError(new EngineError(EngineError.ErrorType.INCLUDE,
                    messages.getIncludeFailed(name, e.getMessage()),
                    name, YamlScalar.lineOf(source, matcher.start())));
                matcher.appendReplacement(out, "");
            }
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Вставляет фрагмент с сохранением отступа строки-директивы.
     * Директива в списке ({@code - {% include %}}) сохраняет маркер {@code - }
     * на первой строке вставки, остальные строки получают выравнивающий отступ.
     */
    private String insert(String fragment, String indent, boolean listItem) {
        String[] lines = fragment.stripTrailing().split("\n", -1);
        StringBuilder insertion = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) insertion.append('\n');
            insertion.append(indent);
            if (listItem) insertion.append(i == 0 ? "- " : "  ");
            insertion.append(lines[i]);
        }
        return insertion.toString();
    }

    /** Читает YAML-ресурс: сначала из in-memory карты, затем из baseDir. */
    private String load(String name, PipelineContext context) throws IOException {
        YamlDocument document = context.getDocument();
        Map<String, String> resources = document.getResources();
        if (resources.containsKey(name)) return resources.get(name);

        String baseDir = document.getBaseDir();
        Path root = Path.of(baseDir != null ? baseDir : ".").toAbsolutePath().normalize();
        Path file = root.resolve(name).normalize();
        if (!file.startsWith(root)) throw new IllegalArgumentException("INCLUDE_NOT_ALLOWED: " + name);
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("INCLUDE_NOT_FOUND: " + name);
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /**
     * Извлекает верхнеуровневый блок {@code key: ...} из YAML-текста,
     * снимая два пробела отступа (как LayoutProcessor.extractBlock).
     */
    private String extractBlock(String source, String key) {
        StringBuilder block = new StringBuilder();
        boolean found = false;
        for (String line : source.split("\n", -1)) {
            if (!line.startsWith(" ") && !line.startsWith("#")
                && line.matches("[A-Za-z_][A-Za-z0-9_-]*:.*")) {
                if (found) break;
                found = line.startsWith(key + ":");
                continue;
            }
            if (found) block.append(line.startsWith("  ") ? line.substring(2) : line).append('\n');
        }
        if (!found) throw new IllegalArgumentException("IMPORTED_BLOCK_NOT_FOUND: " + key);
        return block.toString();
    }
}
