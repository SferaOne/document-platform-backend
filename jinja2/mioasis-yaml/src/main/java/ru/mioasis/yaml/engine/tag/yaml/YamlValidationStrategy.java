package ru.mioasis.yaml.engine.tag.yaml;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;

import ru.mioasis.yaml.document.YamlDocument;
import ru.mioasis.yaml.engine.pipeline.EngineError;
import ru.mioasis.yaml.engine.pipeline.ErrorMessages;
import ru.mioasis.yaml.engine.pipeline.PipelineContext;
import ru.mioasis.yaml.engine.pipeline.TagStrategy;

/**
 * Проверка результата рендеринга и получение дерева значений (priority 20).
 *
 * <p>Аналог финального шага LayoutProcessor: результат разбирается SnakeYAML
 * с безопасным конструктором и ограничениями (запрет дублей ключей, алиасов,
 * глубокая вложенность, лимит размера). Ошибка разбора не выбрасывается,
 * а попадает в общий список ошибок pipeline с номером строки.
 */
public class YamlValidationStrategy implements TagStrategy {

    private static final int MAX_NESTING_DEPTH = 80;
    private static final int MAX_CODE_POINTS = 2_000_000;

    @Override
    public int getPriority() {
        return 20;
    }

    @Override
    public void process(PipelineContext context) {
        YamlDocument document = context.getDocument();
        if (document == null) return;
        ErrorMessages messages = new ErrorMessages(context.getErrorLanguage());

        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(MAX_NESTING_DEPTH);
        options.setCodePointLimit(MAX_CODE_POINTS);

        try {
            Object tree = new Yaml(new SafeConstructor(options)).load(document.getText());
            document.setTree(tree);
        } catch (MarkedYAMLException e) {
            int line = e.getProblemMark() != null ? e.getProblemMark().getLine() + 1 : -1;
            String problem = e.getProblem() != null ? e.getProblem() : e.getMessage();
            context.addError(new EngineError(EngineError.ErrorType.YAML_SYNTAX,
                messages.getYamlSyntax(problem), null, line));
        } catch (RuntimeException e) {
            context.addError(new EngineError(EngineError.ErrorType.YAML_SYNTAX,
                messages.getYamlSyntax(e.getMessage()), null, -1));
        }
    }
}
