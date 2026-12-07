package io.mioasis.document.api;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class TableFillValidationTest {
    private static final String CONTENT="""
      {"type":"section","children":[
        {"type":"table","columnWidthsMm":[30,30,30],"format":{"widthMode":"fill"},
         "rows":[{"cells":[{},{},{}]}]},
        {"type":"table","rows":[{"cells":[{},{},{}]}]}
      ]}
    """;
    @Test void validatesExplicitFillAndImplicitEqualColumns() throws Exception {
        var tree=Json.M.readTree(CONTENT);
        var canvas=Json.M.readTree("""
          {"size":"A4","margins":{"leftMm":15,"rightMm":15}}
        """);
        assertTrue(new SourceLayoutValidator().inspect(tree).isEmpty());
        assertTrue(new LayoutValidator().validate(tree,canvas).isEmpty());
    }
    @Test void impossibleLastColumnIsRejected() throws Exception {
        var tree=(com.fasterxml.jackson.databind.node.ObjectNode)Json.M.readTree(CONTENT);
        var fmt=(com.fasterxml.jackson.databind.node.ObjectNode)tree.path("children").get(0).path("format");
        fmt.put("fillStrategy","last");
        var canvas=Json.M.readTree("""
          {"size":"A4","margins":{"leftMm":85,"rightMm":85}}
        """);
        assertTrue(new LayoutValidator().validate(tree,canvas).stream().anyMatch(i->i.code().equals("TABLE_LAST_COLUMN_OVERFLOW")));
    }
}
