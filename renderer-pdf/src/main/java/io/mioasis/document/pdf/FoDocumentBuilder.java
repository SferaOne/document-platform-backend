package io.mioasis.document.pdf;

import java.util.List;
import io.mioasis.document.model.DocumentModel;
import io.mioasis.document.model.CanvasGeometry;

/**
 * Builds the XSL-FO document: page setup from the DM canvas, then the body
 * rendered by the {@link FoBlockRenderer} pipeline.
 */
public final class FoDocumentBuilder {
    private final FoDispatcher dispatcher;

    public FoDocumentBuilder(FoDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    record Layout(String fo, List<FoContext.Overlay> overlays) {}

    public String build(DocumentModel documentModel) {
        return layout(documentModel).fo();
    }

    Layout layout(DocumentModel documentModel) {
        CanvasGeometry page = CanvasGeometry.from(documentModel.canvas());
        double width = page.pageWidthMm();
        double height = page.pageHeightMm();

        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        out.append("<fo:root xmlns:fo=\"http://www.w3.org/1999/XSL/Format\"><fo:layout-master-set>");
        out.append("<fo:simple-page-master master-name=\"page\" page-width=\"").append(width)
                .append("mm\" page-height=\"").append(height)
                .append("mm\" margin-top=\"").append(page.topMm())
                .append("mm\" margin-bottom=\"").append(page.bottomMm())
                .append("mm\" margin-left=\"").append(page.leftMm())
                .append("mm\" margin-right=\"").append(page.rightMm())
                .append("mm\"><fo:region-body/></fo:simple-page-master>");
        out.append("</fo:layout-master-set><fo:page-sequence master-reference=\"page\"><fo:flow flow-name=\"xsl-region-body\" font-family=\"")
                .append(FoEscape.escape(PdfFonts.defaultFamily()))
                .append("\" font-size=\"11pt\">");

        var context = new FoContext(out, dispatcher, page.contentWidthMm());
        context.render(documentModel.root());

        out.append("</fo:flow></fo:page-sequence></fo:root>");
        return new Layout(out.toString(), context.overlays());
    }
}
