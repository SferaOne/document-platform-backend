package ru.mioasis.yaml.engine.tag.jinjava;

import java.util.List;

import com.hubspot.jinjava.interpret.JinjavaInterpreter;
import com.hubspot.jinjava.lib.filter.Filter;

import ru.mioasis.yaml.engine.pipeline.EngineError;
import ru.mioasis.yaml.engine.utils.YamlScalar;

/**
 * Фильтр {@code | yaml_scalar('double')}: экранирует значение под стиль
 * YAML-скаляра, в который оно подставляется.
 *
 * <p>Повторяет YamlScalarFilter из LayoutProcessor — единственное отличие
 * в том, что ошибка не выбрасывается сразу, а складывается в общий список
 * ошибок pipeline.
 */
class YamlScalarFilter implements Filter {

    private final List<EngineError> errors;

    YamlScalarFilter(List<EngineError> errors) {
        this.errors = errors;
    }

    @Override
    public String getName() {
        return "yaml_scalar";
    }

    @Override
    public Object filter(Object value, JinjavaInterpreter interpreter, String... args) {
        String style = args.length > 0 && args[0] != null ? args[0].trim() : YamlScalar.DOUBLE;
        String indent = args.length > 1 ? args[1] : null;
        try {
            return YamlScalar.escape(value, style, indent);
        } catch (IllegalArgumentException e) {
            if (errors != null) {
                errors.add(new EngineError(EngineError.ErrorType.SCALAR_STYLE, e.getMessage(), null, -1));
            }
            return "";
        }
    }
}
