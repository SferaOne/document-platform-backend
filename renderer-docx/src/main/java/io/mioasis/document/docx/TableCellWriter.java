package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import java.math.BigInteger;

/** Cell geometry and border formatting, independent of block composition. */
final class TableCellWriter {
    private TableCellWriter() { }
    static void write(XWPFTableCell cell, JsonNode cellNode, JsonNode tableFormat, BlockContext context) {
        format(cell, cellNode.path("format"), tableFormat);
        for (JsonNode child : cellNode.path("children")) context.render(child);
    }

    static void format(XWPFTableCell cell, JsonNode format, JsonNode tableFormat) {
        String bg = format.path("backgroundColor").asText(tableFormat.path("backgroundColor").asText(""));
        if (!bg.isBlank()) properties(cell).addNewShd().setFill(bg.replace("#", ""));
        double padding = format.path("paddingMm").asDouble(tableFormat.path("paddingMm").asDouble(1.5));
        CTTcMar margins = properties(cell).isSetTcMar() ? properties(cell).getTcMar() : properties(cell).addNewTcMar();
        int twips = DocxUnits.twips(padding);
        for (CTTblWidth side : new CTTblWidth[]{margins.addNewTop(), margins.addNewBottom(), margins.addNewLeft(), margins.addNewRight()}) {
            side.setW(BigInteger.valueOf(twips)); side.setType(STTblWidth.DXA);
        }
        double width = format.path("borderWidthPt").asDouble(tableFormat.path("borderWidthPt").asDouble(0.5));
        if (width > 0) {
            String color = format.path("borderColor").asText(tableFormat.path("borderColor").asText("#444444")).replace("#", "");
            CTTcBorders borders = properties(cell).isSetTcBorders() ? properties(cell).getTcBorders() : properties(cell).addNewTcBorders();
            for (CTBorder edge : new CTBorder[]{borders.addNewTop(), borders.addNewBottom(), borders.addNewLeft(), borders.addNewRight()}) {
                edge.setVal(STBorder.SINGLE); edge.setColor(color); edge.setSz(BigInteger.valueOf(Math.max(2, Math.round(width * 8))));
            }
        }
        String vertical = format.path("verticalAlign").asText("");
        if (!vertical.isBlank()) {
            CTVerticalJc v = properties(cell).isSetVAlign() ? properties(cell).getVAlign() : properties(cell).addNewVAlign();
            v.setVal(vertical.equals("middle") || vertical.equals("center") ? STVerticalJc.CENTER : vertical.equals("bottom") ? STVerticalJc.BOTTOM : STVerticalJc.TOP);
        }
    }
    static CTTcPr properties(XWPFTableCell cell) {
        return cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
    }
}
