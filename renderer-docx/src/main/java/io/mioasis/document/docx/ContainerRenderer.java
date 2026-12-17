package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.TableColumnSizing;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import java.math.BigInteger;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

/** Existing container supports vertical (default) and horizontal direction. */
final class ContainerRenderer implements BlockRenderer {
    @Override public Set<String> types() { return Set.of("container", "section"); }

    @Override public void render(BlockContext context, JsonNode block) {
        JsonNode children = block.path("children");
        double explicitWidth=block.path("format").path("widthMm").asDouble(0);
        if(explicitWidth>0)context=context.withAvailableWidth(Math.min(explicitWidth,context.availableWidthMm()));
        String direction = block.path("format").path("direction").asText("vertical");
        if (direction.equals("vertical")) {
            var scope = context.container();
            for (JsonNode child : children) scope.render(child);
            if (!children.isEmpty()) context.adoptFlow(scope);
            return;
        }
        if (!direction.equals("horizontal")) throw new IllegalArgumentException("CONTAINER_DIRECTION_INVALID: " + direction);
        if (!children.isArray() || children.isEmpty()) return;
        double gap = block.path("format").path("gapMm").asDouble(0);
        if (!Double.isFinite(gap) || gap < 0) throw new IllegalArgumentException("CONTAINER_GAP_INVALID");
        // Word/LibreOffice do not reliably lay out two nested full-width tables
        // side by side. For homogeneous table children, create one *rendering grid*
        // while retaining the independent table units in the Document Model.
        // This is a DOCX serialization strategy, not a change to DM semantics.
        if (allSimpleTables(children)) {
            renderParallelTables(context, children, gap);
            return;
        }
        // Alternating content and spacer columns avoids applying gaps as cell padding.
        int columns = children.size() + (gap > 0 ? children.size() - 1 : 0);
        XWPFTable outer = context.addTable(1, columns);
        outer.setWidth(DocxUnits.twips(context.availableWidthMm()));
        CTTblPr outerPr = outer.getCTTbl().getTblPr();
        CTTblLayoutType fixed = outerPr.isSetTblLayout() ? outerPr.getTblLayout() : outerPr.addNewTblLayout();
        fixed.setType(STTblLayoutType.FIXED);
        CTTblGrid grid = outer.getCTTbl().getTblGrid() != null ? outer.getCTTbl().getTblGrid() : outer.getCTTbl().addNewTblGrid();
        double availableWidth = context.availableWidthMm();
        if ((children.size() - 1) * gap >= availableWidth) throw new IllegalArgumentException("CONTAINER_GAP_EXCEEDS_WIDTH");
        for (int col = 0; col < columns; col++) {
            CTTblGridCol gc = col < grid.sizeOfGridColArray() ? grid.getGridColArray(col) : grid.addNewGridCol();
            gc.setW(BigInteger.valueOf(gap > 0 && col % 2 == 1 ? DocxUnits.twips(gap) : DocxUnits.twips((availableWidth - (children.size() - 1) * gap) / children.size())));
        }
        // Layout-only table: no visible borders or outer padding.
        CTTblPr pr = outer.getCTTbl().getTblPr();
        CTTblBorders borders = pr.isSetTblBorders() ? pr.getTblBorders() : pr.addNewTblBorders();
        for (CTBorder edge : new CTBorder[]{borders.addNewTop(), borders.addNewBottom(), borders.addNewLeft(), borders.addNewRight(), borders.addNewInsideH(), borders.addNewInsideV()}) {
            edge.setVal(STBorder.NONE);
        }
        for (int i = 0; i < children.size(); i++) {
            XWPFTableCell cell = outer.getRow(0).getCell(gap > 0 ? 2 * i : i);
            CTTcPr cp = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
            CTTcMar margins = cp.isSetTcMar() ? cp.getTcMar() : cp.addNewTcMar();
            for (CTTblWidth side : new CTTblWidth[]{margins.addNewTop(), margins.addNewBottom(), margins.addNewRight(), margins.addNewLeft()}) {
                side.setType(STTblWidth.DXA); side.setW(BigInteger.ZERO);
            }
            
            double childWidth = (availableWidth - (children.size() - 1) * gap) / children.size();
            CTTblWidth tcWidth = cp.isSetTcW() ? cp.getTcW() : cp.addNewTcW();
            tcWidth.setType(STTblWidth.DXA);
            tcWidth.setW(BigInteger.valueOf(DocxUnits.twips(childWidth)));
            context.into(new CellTarget(cell), childWidth).render(children.get(i));
        }
    }
    /** Flatten only tables with rectangular, unmerged cells. Mixed unit containers
     * continue through the generic nested-block dispatcher below. */
    private static boolean allSimpleTables(JsonNode children) {
        for (JsonNode child : children) {
            if (!"table".equals(child.path("type").asText())) return false;
            TablePlan plan = TableGridPlanner.plan(child);
            if (plan.isEmpty()) return false;
            for (CellPlacement p : plan.placements())
                if (p.columnSpan() != 1 || p.rowSpan() != 1) return false;
        }
        return true;
    }

    private static void renderParallelTables(BlockContext context, JsonNode children, double gapMm) {
        int count = children.size();
        double available = context.availableWidthMm();
        double usable = available - (count - 1) * gapMm;
        if (usable <= 0) throw new IllegalArgumentException("CONTAINER_GAP_EXCEEDS_WIDTH");
        List<TablePlan> plans = new ArrayList<>();
        List<Double> widths = new ArrayList<>();
        List<ArrayNode> resolvedWidths = new ArrayList<>();
        double explicitTotal = 0;
        int maxRows = 0;
        int totalCols = 0;
        for (JsonNode child : children) {
            TablePlan plan = TableGridPlanner.plan(child);
            plans.add(plan);
            maxRows = Math.max(maxRows, plan.rows());
            totalCols += plan.columns();
            ArrayNode resolved=TableColumnSizing.resolve(child,usable/count,plan.columns());
            resolvedWidths.add(resolved);
            double w = 0;
            for (JsonNode x : resolved) w += x.asDouble();
            widths.add(w);
            explicitTotal += w;
        }
        // Explicit widths are relative to the available area. If they fit,
        // preserve them; otherwise scale proportionally, never overflow the page.
        double scale = explicitTotal > usable + 0.01 ? usable / explicitTotal : 1.0;
        int spacerCols = gapMm > 0 ? count - 1 : 0;
        XWPFTable output = context.addTable(maxRows, totalCols + spacerCols);
        CTTblPr pr = output.getCTTbl().getTblPr();
        CTTblLayoutType layout = pr.isSetTblLayout() ? pr.getTblLayout() : pr.addNewTblLayout();
        layout.setType(STTblLayoutType.FIXED);
        CTTblGrid grid = output.getCTTbl().getTblGrid();
        if (grid == null) grid = output.getCTTbl().addNewTblGrid();
        while (grid.sizeOfGridColArray() > 0) grid.removeGridCol(0);
        List<Long> colTwips = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            JsonNode child = children.get(i);
            JsonNode specified = resolvedWidths.get(i);
            int cols = plans.get(i).columns();
            double w = widths.get(i) * scale;
            for (int c = 0; c < cols; c++) {
                double part = specified.isArray() && specified.size() == cols
                    ? specified.get(c).asDouble() / widths.get(i) : 1.0 / cols;
                colTwips.add((long) DocxUnits.twips(w * part));
            }
            if (gapMm > 0 && i < count - 1) colTwips.add((long) DocxUnits.twips(gapMm));
        }
        long sum = 0;
        for (long w : colTwips) { grid.addNewGridCol().setW(BigInteger.valueOf(w)); sum += w; }
        CTTblWidth tw = pr.isSetTblW() ? pr.getTblW() : pr.addNewTblW();
        tw.setType(STTblWidth.DXA); tw.setW(BigInteger.valueOf(sum));
        // Set every physical cell width. In particular, this prevents Word from
        // resizing the grid based on the longest header text.
        for (int r = 0; r < maxRows; r++) for (int c = 0; c < colTwips.size(); c++) {
            XWPFTableCell cell = output.getRow(r).getCell(c);
            CTTcPr cp = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
            CTTblWidth cw = cp.isSetTcW() ? cp.getTcW() : cp.addNewTcW();
            cw.setType(STTblWidth.DXA); cw.setW(BigInteger.valueOf(colTwips.get(c)));
            // Empty spacer and padding cells must not show borders.
            CTTcBorders bs = cp.isSetTcBorders() ? cp.getTcBorders() : cp.addNewTcBorders();
            for (CTBorder edge : new CTBorder[]{bs.addNewTop(),bs.addNewBottom(),bs.addNewLeft(),bs.addNewRight()})
                edge.setVal(STBorder.NONE);
        }
        int offset = 0;
        for (int i = 0; i < count; i++) {
            JsonNode source = children.get(i);
            TablePlan plan = plans.get(i);
            for (CellPlacement placement : plan.placements()) {
                XWPFTableCell cell = output.getRow(placement.row()).getCell(offset + placement.column());
                TableCellWriter.write(cell, placement.node(), source.path("format"),
                    context.into(new CellTarget(cell), colTwips.get(offset + placement.column()) / 56.6929133858));
            }
            // A short independent table must not acquire visible trailing rows.
            // Hide the borders and contents of the extra cells; row heights are
            // governed by the tallest table in the parallel group.
            offset += plan.columns() + (gapMm > 0 && i < count - 1 ? 1 : 0);
        }
        // Remove POI's default outer borders; only the source cells have borders.
        CTTblBorders borders = pr.isSetTblBorders() ? pr.getTblBorders() : pr.addNewTblBorders();
        for (CTBorder edge : new CTBorder[]{borders.addNewTop(),borders.addNewBottom(),borders.addNewLeft(),borders.addNewRight(),borders.addNewInsideH(),borders.addNewInsideV()})
            edge.setVal(STBorder.NONE);
    }

}
