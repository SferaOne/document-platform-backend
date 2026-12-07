package ru.mioasis.yaml.engine.tag.jinjava;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.mioasis.yaml.document.YamlDocument;
import ru.mioasis.yaml.engine.pipeline.EngineError;
import ru.mioasis.yaml.engine.pipeline.PipelineContext;
import ru.mioasis.yaml.engine.pipeline.TagStrategy;
import ru.mioasis.yaml.engine.utils.YamlScalar;

/**
 * Экранирование подстановок под стиль YAML-скаляра (priority 5).
 *
 * <p>Каждое {@code {{ expr }}} переписывается в
 * {@code {{ (expr) | yaml_scalar('double') }}}: фильтр получает уже вычисленное
 * значение и возвращает строку, безопасную внутри кавычек (или JSON для plain).
 * Поэтому шаблоны никогда не пишут {@code | tojson} вручную.
 *
 */
public class ScalarEscapeStrategy implements TagStrategy {

    private static final Pattern EXPR = Pattern.compile("\\{\\{(.*?)\\}\\}", Pattern.DOTALL);

    @Override
    public int getPriority() {
        return 5;
    }

    @Override
    public void process(PipelineContext context) {
        YamlDocument document = context.getDocument();
        if (document == null) return;
        String prepared = prepare(document.getText(), context.getErrors());
        document.setText(prepared);
    }

    /**
     * Переписывает все {@code {{ ... }}} в вызов фильтра, кроме выражений
     * внутри аргументов модификатора: их рендерит Jinjava как есть, а результат
     * модификатора экранируется целиком.
     */
    private String prepare(String source, List<EngineError> errors) {
        Matcher matcher = EXPR.matcher(source);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String expression = matcher.group(1).trim();
            if (expression.isEmpty()) {
                errors.add(new EngineError(EngineError.ErrorType.RENDERING,
                    "TEMPLATE_EXPRESSION_EMPTY: пустое выражение {{ }}",
                    null, YamlScalar.lineOf(source, matcher.start())));
                out.append(source, last, matcher.end());
                last = matcher.end();
                continue;
            }
            String style = YamlScalar.style(source, matcher.start());
            out.append(source, last, matcher.start());
            if (YamlScalar.PLAIN.equals(style) && !YamlScalar.isWholeScalar(source, matcher.start(), matcher.end())) {
                errors.add(new EngineError(EngineError.ErrorType.SCALAR_STYLE,
                    "TEMPLATE_SCALAR_STYLE_UNSUPPORTED: {{ ... }} внутри plain scalar; "
                        + "используйте double-quoted scalar",
                    null, YamlScalar.lineOf(source, matcher.start())));
                out.append(source, matcher.start(), matcher.end());
            } else {
                String blockIndent = YamlScalar.BLOCK.equals(style)
                    ? ", '" + YamlScalar.lineIndent(source, matcher.start()) + "'"
                    : "";
                out.append("{{ (").append(expression).append(") | yaml_scalar('").append(style)
                    .append("'").append(blockIndent).append(") }}");
            }
            last = matcher.end();
        }
        out.append(source, last, source.length());
        return out.toString();
    }

}
