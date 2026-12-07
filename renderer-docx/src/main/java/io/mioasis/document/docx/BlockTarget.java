package io.mioasis.document.docx;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;

/**
 * Destination of rendered blocks: the document body or a table cell.
 * Strategies never talk to POI containers directly, so the same block strategy
 * can be reused in both places.
 */
public interface BlockTarget {
    XWPFParagraph addParagraph();

    XWPFTable addTable(int rows, int columns);
}
