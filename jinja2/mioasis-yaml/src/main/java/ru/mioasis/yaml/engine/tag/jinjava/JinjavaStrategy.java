package ru.mioasis.yaml.engine.tag.jinjava;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.hubspot.jinjava.Jinjava;
import com.hubspot.jinjava.JinjavaConfig;
import com.hubspot.jinjava.interpret.RenderResult;
import com.hubspot.jinjava.interpret.TemplateError;

import ru.mioasis.yaml.document.YamlDocument;
import ru.mioasis.yaml.engine.pipeline.EngineError;
import ru.mioasis.yaml.engine.pipeline.ErrorMessages;
import ru.mioasis.yaml.engine.pipeline.PipelineContext;
import ru.mioasis.yaml.engine.pipeline.TagStrategy;
import ru.mioasis.yaml.engine.utils.DataTracker;
import ru.mioasis.yaml.engine.utils.YamlScalar;

/**
 * Рендеринг Jinja2-синтаксиса в тексте YAML (priority 12).
 *
 * <p>Модель mioasis-docx JinjavaStrategy: документ целиком отдаётся Jinjava,
 * поэтому {@code {{ }}}, {@code {% if %}}, {@code {% for %}} работают на уровне
 * строк YAML — блоки повторяют и размножают фрагменты документа, включая
 * вложенные списки и вставки include.
 *
 * <p>Отличия от DOCX/XLSX: нет ZIP и XML-нормализации (YAML — обычный текст),
 * а данные обёрнуты {@link DataTracker}, чтобы обращение к отсутствующему полю
 * давало {@code TEMPLATE_UNDEFINED_VARIABLE} вместо пустой строки.
 */
public class JinjavaStrategy implements TagStrategy {

    @Override
    public int getPriority() {
        return 12;
    }

    @Override
    public void process(PipelineContext context) {
        YamlDocument document = context.getDocument();
        if (document == null) return;

        ErrorMessages messages = new ErrorMessages(context.getErrorLanguage());
        List<EngineError> errors = context.getErrors();
        String source = document.getText();
        Map<String, Object> data = context.getData() != null ? context.getData() : Map.of();

        Set<String> missing = DataTracker.newMissingSet();
        Map<String, Object> tracked = DataTracker.wrapAll(data, missing);
        // Данные доступны и как корень контекста ({{ customer.name }} — модель mioasis-docx/xlsx),
        // и как переменная data ({{ data.customer.name }} — соглашение YAML-сценариев платформы).
        if (!tracked.containsKey("data")) {
            tracked.put("data", DataTracker.wrap(data, "data", missing));
        }

        Jinjava jinjava = new Jinjava(JinjavaConfig.newBuilder()
            .withTrimBlocks(true)
            .withLstripBlocks(true)
            .withFailOnUnknownTokens(false)
            .build());
        jinjava.getGlobalContext().registerFilter(new YamlScalarFilter(errors));
        DocumentFilters.register(jinjava);

        String rendered;
        try {
            RenderResult result = jinjava.renderForResult(source, tracked);
            for (TemplateError error : result.getErrors()) {
                // Отсутствующие переменные отчитываются через DataTracker: путь точнее, чем имя токена.
                if (isUndefinedReference(error.getMessage())) continue;
                errors.add(new EngineError(
                    EngineError.ErrorType.RENDERING,
                    messages.getRenderErrorPrefix() + ": " + messages.translateJinjavaError(error.getMessage()),
                    error.getFieldName(),
                    -1
                ));
            }
            rendered = result.getOutput();
        } catch (RuntimeException e) {
            errors.add(new EngineError(
                EngineError.ErrorType.RENDERING,
                messages.getRenderErrorPrefix() + ": " + messages.translateJinjavaError(e.getMessage()),
                null,
                -1
            ));
            return;
        }

        if (rendered == null || rendered.isEmpty()) {
            errors.add(new EngineError(EngineError.ErrorType.RENDERING, messages.getEmptyRender(), null, -1));
            return;
        }
        document.setText(rendered);

        Set<String> unresolved = DataTracker.unresolved(missing, source);
        if (!unresolved.isEmpty()) {
            String paths = String.join(", ", unresolved);
            int position = source.indexOf(unresolved.iterator().next());
            errors.add(new EngineError(
                EngineError.ErrorType.UNDEFINED_VARIABLE,
                messages.getUndefined(paths),
                paths,
                position >= 0 ? YamlScalar.lineOf(source, position) : -1
            ));
        }
    }

    private static boolean isUndefinedReference(String message) {
        if (message == null) return false;
        return message.matches("(?s).*[Rr]eference\\s+.+\\s+is\\s+undefined.*")
            || message.matches("(?s).*\\S+\\s+is\\s+not\\s+defined.*")
            || message.matches("(?s).*Unknown\\s+token.*");
    }
}
