package io.mioasis.document.api;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

public class TableAlignmentValidationTest {
    @Test void tableAlignIsAllowedInSourceAndResolvedLayout() {
        var scenario = new ScenarioRepository(Path.of("../scenarios")).load("51-table-width-alignment");
        assertTrue(new SourceLayoutValidator().inspect(scenario.template().path("source")).isEmpty());
        var pipeline = new ScenarioPipeline();
        var resolved = pipeline.resolve(scenario, Json.object());
        assertTrue(new LayoutValidator().inspect(resolved,scenario.canvas()).isEmpty());
    }
}
