package io.mioasis.document.composition;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TableGridTest {
 @Test void validSpans()throws Exception{
  var table=Json.M.readTree("""
  {"rows":[{"cells":[{"colSpan":3}]},{"cells":[{"rowSpan":2},{},{}]},{"cells":[{},{}]}]}
  """);assertEquals(3,TableGrid.validate(table));
 }
 @Test void invalidOverlap()throws Exception{
  var table=Json.M.readTree("""
  {"columnWidthsMm":[20,20],"rows":[{"cells":[{"rowSpan":2},{}]},{"cells":[{"colSpan":2}]}]}
  """);assertThrows(IllegalArgumentException.class,()->TableGrid.validate(table));
 }
}
