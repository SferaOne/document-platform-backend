package ru.mioasis.yaml.engine;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ru.mioasis.yaml.engine.pipeline.EngineError;

/**
 * Результат обработки YAML-шаблона.
 *
 * @param text   итоговый YAML (при наличии ошибок — с блоком комментариев в конце)
 * @param tree   дерево Map/List/scalar после разбора результата, {@code null} при ошибке разбора
 * @param errors накопленные ошибки pipeline
 */
public record YamlRenderResult(String text, Object tree, List<EngineError> errors) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public YamlRenderResult {
        errors = errors != null ? List.copyOf(errors) : List.of();
    }

    public boolean isValid() {
        return errors.isEmpty();
    }

    public Optional<EngineError> firstError() {
        return errors.isEmpty() ? Optional.empty() : Optional.of(errors.get(0));
    }

    /** Дерево результата в виде Jackson JsonNode (для интеграции с document-model). */
    public JsonNode json() {
        return tree == null ? null : JSON.valueToTree(tree);
    }
}
