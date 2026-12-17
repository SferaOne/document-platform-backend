package io.mioasis.document.api.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextWordGeometryTest {
    @Test
    void typstProjectionKeepsMergedCellGeometryAndLeavesReadableTextForPandoc() {
        String source = """
            #table(columns: (64.88mm, 26.14mm,), inset: 0.3mm, stroke: 0.45pt + rgb("#333333"),
            table.cell(colspan: 2, fill: rgb("#c0c0c0"))[
            #dp-row-min(26.494mm)[
            #set align(center)
            #par(first-line-indent: (amount: 0mm, all: true), justify: false)[#text(size: 14pt, weight: "bold")[#text("Акт")]]
            ]
            ],
            )
            ]
            ]
            #metadata((name: "Таблица 1", rows: (
            ("Акт", ),
            ))) <xlsx>
            """;
        var table = TextWordGeometry.typst(source).getFirst();
        assertEquals(2, table.widths().size());
        var row = table.rows().getFirst();
        assertEquals(26.335, row.height(), 0.001);
        assertEquals(2, row.cells().getFirst().span());
        assertEquals("c0c0c0", row.cells().getFirst().fill());
        assertEquals("center", row.cells().getFirst().align());
        assertEquals(14.0, row.cells().getFirst().fontSize());
        assertTrue(row.cells().getFirst().bold());
        String flow = TextDocumentTools.typstFlowForPandoc(source);
        assertFalse(flow.contains("#par("));
        assertFalse(flow.contains("<xlsx>"));
        assertTrue(flow.contains("#text(\"Акт\")"));
    }
}
