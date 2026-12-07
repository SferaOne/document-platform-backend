package ru.mioasis.yaml.engine.pipeline;

/**
 * Интерфейс стратегии обработки YAML-шаблона.
 * Каждая стратегия отвечает за свой этап: include/import, модификаторы,
 * экранирование скаляров, рендеринг Jinjava, валидация YAML.
 */
public interface TagStrategy {

    /**
     * Выполняет этап обработки над документом из контекста.
     */
    void process(PipelineContext context);

    /**
     * Приоритет выполнения: меньший выполняется раньше.
     */
    default int getPriority() {
        return Integer.MAX_VALUE;
    }
}
