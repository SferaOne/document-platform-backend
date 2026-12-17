package io.mioasis.document.docx;

import io.mioasis.document.model.DocumentModel;
import io.mioasis.document.model.CanvasGeometry;
import io.mioasis.document.model.DocumentFonts;
import org.apache.xmlbeans.XmlException;
import org.openxmlformats.schemas.drawingml.x2006.main.ThemeDocument;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import java.math.BigInteger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * DOCX renderer facade: DM in, DOCX bytes out.
 * Rendering itself is a pipeline of {@link BlockRenderer} strategies selected by block type.
 */
public final class DocxRenderer {
    private final BlockDispatcher dispatcher;

    public DocxRenderer() {
        this(BlockDispatcher.defaults());
    }

    /** Allows a caller (or a test) to extend the pipeline with custom block strategies. */
    public DocxRenderer(BlockDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    // Word cells must end with a paragraph even when their last block is a
    // nested table. Otherwise readers may repair/flatten the surrounding grid.
    private static void finishCells(org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl[] tables) {
        for (var table : tables) for (var row : table.getTrArray()) for (var cell : row.getTcArray()) {
            finishCells(cell.getTblArray());
            var last = cell.getDomNode().getLastChild();
            if (last == null || !"p".equals(last.getLocalName())) {
                var p = cell.addNewP();
                var spacing = p.addNewPPr().addNewSpacing();
                spacing.setBefore(BigInteger.ZERO);
                spacing.setAfter(BigInteger.ZERO);
                spacing.setLine(BigInteger.valueOf(20));
                spacing.setLineRule(org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule.EXACT);
            }
        }
    }

    public static void applyDefaultFont(XWPFDocument document) throws IOException {
        String family = DocumentFonts.defaultFamily().name();
        var fonts = CTFonts.Factory.newInstance();
        fonts.setAscii(family);
        fonts.setHAnsi(family);
        fonts.setEastAsia(family);
        fonts.setCs(family);
        var styles = document.getStyles();
        (styles == null ? document.createStyles() : styles).setDefaultFonts(fonts);

        var theme = document.getTheme();
        if (theme != null) {
            try (var input = theme.getPackagePart().getInputStream()) {
                var definition = ThemeDocument.Factory.parse(input).getTheme();
                var scheme = definition.getThemeElements().getFontScheme();
                scheme.getMajorFont().getLatin().setTypeface(family);
                scheme.getMinorFont().getLatin().setTypeface(family);
                theme.setTheme(definition);
            } catch (XmlException error) {
                throw new IOException("DOCX_FONT_THEME_INVALID", error);
            }
        }
    }

    public static void configurePage(XWPFDocument document, CanvasGeometry page) {
        double width = page.pageWidthMm();
        double height = page.pageHeightMm();
        CTSectPr section = document.getDocument().getBody().isSetSectPr()
                ? document.getDocument().getBody().getSectPr()
                : document.getDocument().getBody().addNewSectPr();
        CTPageSz pageSize = section.isSetPgSz() ? section.getPgSz() : section.addNewPgSz();
        pageSize.setW(BigInteger.valueOf(DocxUnits.twips(width)));
        pageSize.setH(BigInteger.valueOf(DocxUnits.twips(height)));
        pageSize.setOrient(width > height ? STPageOrientation.LANDSCAPE : STPageOrientation.PORTRAIT);
        CTPageMar pageMargins = section.isSetPgMar() ? section.getPgMar() : section.addNewPgMar();
        pageMargins.setLeft(BigInteger.valueOf(DocxUnits.twips(page.leftMm())));
        pageMargins.setRight(BigInteger.valueOf(DocxUnits.twips(page.rightMm())));
        pageMargins.setTop(BigInteger.valueOf(DocxUnits.twips(page.topMm())));
        pageMargins.setBottom(BigInteger.valueOf(DocxUnits.twips(page.bottomMm())));
    }

    public byte[] render(DocumentModel documentModel) {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            applyDefaultFont(document);
            CanvasGeometry page = CanvasGeometry.from(documentModel.canvas());
            configurePage(document, page);
            new BlockContext(dispatcher, new BodyTarget(document), page).render(documentModel.root());
            finishCells(document.getDocument().getBody().getTblArray());
            DocxOverlays.normalizeOrder(document);
            document.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
