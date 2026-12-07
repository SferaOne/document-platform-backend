package io.mioasis.document.docx;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;

/** Body-level target: blocks are appended to the document flow. */
final class BodyTarget implements BlockTarget {
    private final XWPFDocument document;
    private boolean lastWasTable;

    BodyTarget(XWPFDocument document) {
        this.document = document;
    }

    @Override
    public XWPFParagraph addParagraph() {
        lastWasTable = false;
        return document.createParagraph();
    }

    @Override
    public XWPFTable addTable(int rows, int columns) {
        // Adjacent Word tables can be coalesced by readers, mixing independent
        // grids and even the last column's formatting. Keep unit boundaries.
        if (lastWasTable) {
            var separator = document.createParagraph();
            separator.setSpacingBefore(0);
            separator.setSpacingAfter(0);
            separator.setSpacingBetween(1, org.apache.poi.xwpf.usermodel.LineSpacingRule.EXACT);
        }
        lastWasTable = true;
        return document.createTable(rows, columns);
    }
}
