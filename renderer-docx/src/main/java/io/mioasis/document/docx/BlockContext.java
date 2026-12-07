package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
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

    BlockContext(BlockDispatcher dispatcher, BlockTarget target) {
        this.dispatcher = dispatcher;
        this.target = target;
        this.availableWidthMm = 190.0;
    }

    BlockContext(BlockDispatcher dispatcher, BlockTarget target, double availableWidthMm) {
        this.dispatcher = dispatcher;
        this.target = target;
        this.availableWidthMm = availableWidthMm;
    }

    public double availableWidthMm() { return availableWidthMm; }
    public BlockContext withAvailableWidth(double widthMm) {
        return new BlockContext(dispatcher, target, widthMm);
    }

    public BlockContext into(BlockTarget nested, double widthMm) {
        return new BlockContext(dispatcher, nested, widthMm);
    }

    public void render(JsonNode block) {
        dispatcher.render(this, block);
    }

    public XWPFParagraph addParagraph() {
        return target.addParagraph();
    }

    public XWPFTable addTable(int rows, int columns) {
        return target.addTable(rows, columns);
    }

    /** Same pipeline, different destination — used for table cell contents. */
    public BlockContext into(BlockTarget nested) {
        return new BlockContext(dispatcher, nested, availableWidthMm);
    }
}
