package io.mioasis.document.pdf;

import io.mioasis.document.model.DocumentModel;
import org.apache.fop.apps.Fop;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.MimeConstants;

import org.xml.sax.InputSource;

import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;

/**
 * PDF renderer facade: DM in, PDF bytes out.
 * The XSL-FO document itself is built by a pipeline of {@link FoBlockRenderer} strategies.
 */
public final class PdfRenderer {
    private final FoDocumentBuilder documentBuilder;

    public PdfRenderer() {
        this(new FoDocumentBuilder(FoDispatcher.defaults()));
    }

    /** Allows a caller (or a test) to extend the pipeline with custom block strategies. */
    public PdfRenderer(FoDocumentBuilder documentBuilder) {
        this.documentBuilder = documentBuilder;
    }

    public byte[] render(DocumentModel documentModel) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            FopFactory factory = PdfFonts.factory();
            var layout = documentBuilder.layout(documentModel);
            if (layout.overlays().isEmpty()) {
                Fop fop = factory.newFop(MimeConstants.MIME_PDF, out);
                parseFo(layout.fo(), fop.getDefaultHandler());
            } else {
                PdfOverlayLayers.render(factory, layout, out);
            }
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("PDF_RENDER_ERROR: " + e.getMessage(), e);
        }
    }

    static void parseFo(String source, org.xml.sax.ContentHandler handler) throws Exception {
        // FOP's nested font/event parses must remain independent of the FO parser.
        SAXParserFactory parsers = SAXParserFactory.newInstance();
        parsers.setNamespaceAware(true);
        var reader = parsers.newSAXParser().getXMLReader();
        reader.setContentHandler(handler);
        reader.parse(new InputSource(new StringReader(source)));
    }

    /** Intermediate XSL-FO, also useful for debugging a layout problem without a PDF viewer. */
    public String toFo(DocumentModel documentModel) {
        return documentBuilder.build(documentModel);
    }
}
