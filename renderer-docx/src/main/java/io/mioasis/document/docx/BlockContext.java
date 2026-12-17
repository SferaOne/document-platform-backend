package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.CanvasGeometry;
import io.mioasis.document.model.ImagePlacement;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;

/**
 * Everything a block strategy needs: the current output target and a way to
 * render nested blocks through the same pipeline.
 */
public final class BlockContext {
    private final BlockDispatcher dispatcher;
    private final BlockTarget target;
    private final double availableWidthMm;
    private final CanvasGeometry page;
    private final Paragraphs paragraphs;

    private static final class Paragraphs {
        XWPFParagraph first;
        XWPFParagraph last;
    }

    BlockContext(BlockDispatcher dispatcher, BlockTarget target, CanvasGeometry page) {
        this(dispatcher, target, page.contentWidthMm(), page, new Paragraphs());
    }

    private BlockContext(BlockDispatcher dispatcher, BlockTarget target, double availableWidthMm, CanvasGeometry page,
                         Paragraphs paragraphs) {
        this.dispatcher = dispatcher;
        this.target = target;
        this.availableWidthMm = availableWidthMm;
        this.page = page;
        this.paragraphs = paragraphs;
    }

    public double availableWidthMm() { return availableWidthMm; }
    CanvasGeometry page() { return page; }

    public BlockContext withAvailableWidth(double widthMm) {
        return new BlockContext(dispatcher, target, widthMm, page, paragraphs);
    }

    BlockContext container() {
        return new BlockContext(dispatcher, target, availableWidthMm, page, new Paragraphs());
    }

    void adoptFlow(BlockContext child) {
        if (paragraphs.first == null) paragraphs.first = child.paragraphs.first;
        paragraphs.last = child.paragraphs.last;
    }

    public BlockContext into(BlockTarget nested, double widthMm) {
        return new BlockContext(dispatcher, nested, widthMm, page, new Paragraphs());
    }

    public void render(JsonNode block) {
        dispatcher.render(this, block);
    }

    public XWPFParagraph addParagraph() {
        var paragraph = target.addParagraph();
        if (paragraphs.first == null) paragraphs.first = paragraph;
        paragraphs.last = paragraph;
        return paragraph;
    }

    XWPFParagraph imageParagraph(ImagePlacement placement) {
        if (!placement.mode().equals("overlay")) {
            var paragraph = addParagraph();
            paragraph.setSpacingAfter(0);
            paragraph.setSpacingBefore(0);
            return paragraph;
        }
        var anchor = switch (placement.anchor()) {
            case "container", "cell" -> paragraphs.first;
            default -> paragraphs.last;
        };
        if (anchor != null) return anchor;
        var marker = addParagraph();
        marker.setSpacingAfter(0);
        marker.setSpacingBefore(0);
        marker.setSpacingBetween(1, LineSpacingRule.EXACT);
        return marker;
    }

    public XWPFTable addTable(int rows, int columns) {
        paragraphs.last = null;
        return target.addTable(rows, columns);
    }

    /** Same pipeline, different destination — used for table cell contents. */
    public BlockContext into(BlockTarget nested) {
        return into(nested, availableWidthMm);
    }
}
