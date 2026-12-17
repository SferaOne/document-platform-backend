package io.mioasis.document.docx;

import io.mioasis.document.model.ImagePlacement;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDrawing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.CTAnchor;
import javax.xml.namespace.QName;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/** Restores anchored images in a DOCX produced by a text-format writer. */
public final class DocxOverlays {
    public static final String PAGE_BREAK_MARKER = "DP-PROJECTED-PAGE-BREAK";
    private static final long FIRST_RELATIVE_HEIGHT = 251658240;
    private static final String PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final String DRAWING = "http://schemas.openxmlformats.org/drawingml/2006/main";

    public record Spec(ImagePlacement placement, long order, double widthMm, double heightMm) {}

    private record Pending(XWPFParagraph origin, CTDrawing drawing, Spec spec) {}

    private DocxOverlays() {}

    public static void apply(XWPFDocument document, Function<String, Spec> descriptor) {
        var section = document.getDocument().getBody().getSectPr();
        var size = section == null ? null : section.getPgSz();
        var margin = section == null ? null : section.getPgMar();
        double width = mm(size == null ? null : size.getW(), 210);
        double height = mm(size == null ? null : size.getH(), 297);
        double localWidth = width - mm(margin == null ? null : margin.getLeft(), 15)
            - mm(margin == null ? null : margin.getRight(), 15);
        apply(document, descriptor, width, height, localWidth);
        normalizeOrder(document);
    }

    static void normalizeOrder(IBody body) {
        var anchors = new ArrayList<CTAnchor>();
        collectAnchors(body, anchors);
        anchors.sort(Comparator.comparingLong(CTAnchor::getRelativeHeight));
        // Some Word-compatible readers treat small relativeHeight values as legacy order.
        for (int i = 0; i < anchors.size(); i++) anchors.get(i).setRelativeHeight(FIRST_RELATIVE_HEIGHT + i);
    }

    private static void collectAnchors(IBody body, List<CTAnchor> anchors) {
        for (var element : body.getBodyElements()) {
            if (element instanceof XWPFParagraph paragraph) {
                for (var run : paragraph.getRuns()) {
                    for (var drawing : run.getCTR().getDrawingList()) {
                        for (var anchor : drawing.getAnchorList()) if (anchor.isSetWrapNone()) anchors.add(anchor);
                    }
                }
            } else if (element instanceof XWPFTable table) {
                for (var row : table.getRows()) {
                    for (var cell : row.getTableCells()) collectAnchors(cell, anchors);
                }
            }
        }
    }

    private static void apply(IBody body, Function<String, Spec> descriptor, double width, double height, double localWidth) {
        var pending = new ArrayList<Pending>();
        for (var element : body.getBodyElements()) {
            if (element instanceof XWPFParagraph paragraph) {
                if (PAGE_BREAK_MARKER.equals(paragraph.getText())) {
                    if (!pending.isEmpty()) attach(pending, pending.getFirst().origin(), width, height, localWidth);
                    paragraph.setPageBreak(true);
                    while (!paragraph.getRuns().isEmpty()) paragraph.removeRun(0);
                    makeMarker(paragraph);
                    continue;
                }
                boolean flow = !paragraph.getText().isBlank();
                var current = new ArrayList<Pending>();
                for (var run : paragraph.getRuns()) {
                    for (var drawing : run.getCTR().getDrawingList()) {
                        if (drawing.sizeOfInlineArray() != 1) continue;
                        var properties = drawing.getInlineArray(0).getDocPr();
                        var spec = descriptor.apply(properties.getDescr());
                        if (spec == null) {
                            flow = true;
                        } else {
                            properties.setDescr("Изображение");
                            current.add(new Pending(paragraph, drawing, spec));
                        }
                    }
                }
                if (!flow && !current.isEmpty()) {
                    pending.addAll(current);
                    continue;
                }
                pending.addAll(current);
                attach(pending, paragraph, width, height, localWidth);
            } else if (element instanceof XWPFTable table) {
                if (!pending.isEmpty()) attach(pending, pending.getFirst().origin(), width, height, localWidth);
                for (var row : table.getRows()) {
                    for (var cell : row.getTableCells()) {
                        var properties = cell.getCTTc().getTcPr();
                        var preferred = properties == null ? null : properties.getTcW();
                        double cellWidth = preferred != null && STTblWidth.DXA.equals(preferred.getType())
                            ? mm(preferred.getW(), localWidth) : localWidth;
                        if (cellWidth <= 0) cellWidth = localWidth;
                        apply(cell, descriptor, width, height, cellWidth);
                    }
                }
            }
        }
        if (!pending.isEmpty()) attach(pending, pending.getFirst().origin(), width, height, localWidth);
    }

    private static void attach(List<Pending> pending, XWPFParagraph target, double width, double height, double localWidth) {
        for (var item : pending) {
            var drawing = item.drawing();
            if (item.origin() != target) {
                var old = drawing;
                drawing = target.createRun().getCTR().addNewDrawing();
                drawing.set(old);
                old.removeInline(0);
                removeEmptyDrawings(item.origin());
                makeMarker(item.origin());
            }
            size(drawing, item.spec());
            boolean page = item.spec().placement().anchor().equals("page");
            ImageRenderer.position(drawing, item.spec().placement(), item.spec().order(), page ? width : localWidth,
                page ? height : 0);
        }
        pending.clear();
    }

    private static void makeMarker(XWPFParagraph paragraph) {
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(1, LineSpacingRule.EXACT);
    }

    private static void size(CTDrawing drawing, Spec spec) {
        long width = Math.round(spec.widthMm() * 36000);
        long height = Math.round(spec.heightMm() * 36000);
        var inline = drawing.getInlineArray(0);
        inline.getExtent().setCx(width);
        inline.getExtent().setCy(height);
        try (var cursor = inline.getGraphic().getGraphicData().newCursor()) {
            if (cursor.toChild(PIC, "pic") && cursor.toChild(PIC, "spPr")
                && cursor.toChild(DRAWING, "xfrm") && cursor.toChild(DRAWING, "ext")) {
                cursor.setAttributeText(new QName("cx"), Long.toString(width));
                cursor.setAttributeText(new QName("cy"), Long.toString(height));
            }
        }
    }

    private static void removeEmptyDrawings(XWPFParagraph paragraph) {
        for (var run : paragraph.getRuns()) {
            var xml = run.getCTR();
            for (int i = xml.sizeOfDrawingArray() - 1; i >= 0; i--) {
                var drawing = xml.getDrawingArray(i);
                if (drawing.sizeOfInlineArray() == 0 && drawing.sizeOfAnchorArray() == 0) xml.removeDrawing(i);
            }
        }
    }

    private static double mm(Object twips, double fallback) {
        return twips instanceof BigInteger value ? value.doubleValue() * 25.4 / 1440 : fallback;
    }
}
