package io.mioasis.document.pdf;

import io.mioasis.document.model.DocumentModel;
import org.apache.fop.apps.Fop;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.MimeConstants;

import javax.xml.transform.TransformerFactory;
import javax.xml.transform.sax.SAXResult;
import javax.xml.transform.stream.StreamSource;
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
            Fop fop = factory.newFop(MimeConstants.MIME_PDF, out);
            TransformerFactory.newInstance().newTransformer()
                    .transform(new StreamSource(new StringReader(toFo(documentModel))), new SAXResult(fop.getDefaultHandler()));
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("PDF_RENDER_ERROR: " + e.getMessage(), e);
        }
    }

    /** Intermediate XSL-FO, also useful for debugging a layout problem without a PDF viewer. */
    public String toFo(DocumentModel documentModel) {
        return documentBuilder.build(documentModel);
    }
}
