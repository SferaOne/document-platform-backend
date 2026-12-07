package io.mioasis.document.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

@Configuration
public class OpenApiConfiguration {

    /** Endpoints whose body is the Data JSON itself (merged into the fixture's data.json). */
    private static final List<String> DATA_BODY_PATHS = List.of(
        "/api/v1/scenarios/{name}/resolve",
        "/api/v1/scenarios/{name}/compose",
        "/api/v1/scenarios/{name}/render/pdf",
        "/api/v1/scenarios/{name}/render/docx"
    );

    private static final String DATA_BODY_DESCRIPTION =
        "Data JSON, без обёртки: глубоко сливается с data.json сценария. "
            + "Пустое тело, null и {} оставляют данные фикстуры. Пример: {\"customer\":{\"name\":\"Иван Иванов\"}}";

    @Bean
    public OpenAPI documentPlatformOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Document Platform PoC API")
                .version("0.9-M0")
                .description("Экспериментальный API: Layout Processing → Composition → Document Model → PDF/DOCX. "
                        + "Для проверки M0 используйте одну сохранённую Document Model для обоих рендереров."));
    }

    /**
     * JsonNode в схеме springdoc не имеет типа, поэтому Swagger UI подставляет в тело строку
     * {@code "string"} и запрос отвечает 422 INVALID_DATA. Схема тела задаётся явно как object
     * с примером, чтобы кнопка "Try it out" отправляла корректный JSON.
     */
    @Bean
    public OpenApiCustomizer scenarioDataBodyCustomizer() {
        // Пример задаётся Map, а не JsonNode: JsonNode сериализуется в схему как строка,
        // и Swagger UI снова подставил бы тело-строку вместо объекта.
        Map<String, Object> example = Map.of();
        ObjectSchema dataSchema = new ObjectSchema();
        dataSchema.setDescription("Data JSON: произвольный объект, доступный в шаблоне как {{ data.* }}");
        dataSchema.setExample(example);
        return openApi -> {
            if (openApi.getPaths() == null) return;
            for (String path : DATA_BODY_PATHS) {
                var pathItem = openApi.getPaths().get(path);
                if (pathItem == null || pathItem.getPost() == null) continue;
                Operation operation = pathItem.getPost();
                operation.setRequestBody(new RequestBody()
                    .required(false)
                    .description(DATA_BODY_DESCRIPTION)
                    .content(new Content().addMediaType("application/json",
                        new io.swagger.v3.oas.models.media.MediaType().schema(dataSchema))));
            }
        };
    }
}

