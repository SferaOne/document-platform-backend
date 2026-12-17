package io.mioasis.document.api.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PmdOverlayLayersTest {
    @Test
    void paintsBehindTextAndSortsForegroundImagesOnTheirAnchorPage() {
        var projected = PmdOverlayLayers.project("""
            %PMD-0.1
            %PMD:body
            :dp-overlay{asset=red spec="page,front,left,top,10,20,20,15,3"}
            :dp-overlay{asset=blue spec="page,front,left,top,10,20,20,15,1"}
            :dp-overlay{asset=yellow spec="page,behind,left,top,10,20,20,15,8"}
            %PMD:end
            """);
        String recorded = projected.recorded("""
            version 1
            page 595276 841890 1
            text 75000 42520 First
            page 595276 841890 2
            anchor 42520 62520 dp-paint-0
            anchor 42520 62520 dp-paint-1
            anchor 42520 62520 dp-paint-2
            text 75000 42520 Second
            """);
        assertTrue(recorded.contains("""
            page 595276 841890 2
            image 28346 56693 56693 42520 yellow
            text 75000 42520 Second
            image 28346 56693 56693 42520 blue
            image 28346 56693 56693 42520 red
            """), recorded);
    }
}
