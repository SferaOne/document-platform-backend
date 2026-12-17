package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.InlineImage;
import io.mioasis.document.model.ImagePlacement;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.util.Units;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.CTAnchor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDrawing;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.STRelFromH;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.STRelFromV;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.STWrapText;
import org.apache.xmlbeans.XmlCursor;
import javax.xml.namespace.QName;
import java.io.ByteArrayInputStream;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Inline, floating and overlay images using OOXML DrawingML. */
final class ImageRenderer implements BlockRenderer {
    private static final Logger log = LoggerFactory.getLogger(ImageRenderer.class);
    private static final String WP_NS = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
    @Override public Set<String> types() { return Set.of("image"); }
    @Override public void render(BlockContext context, JsonNode block) {
        var image = InlineImage.read(block);
        var place = ImagePlacement.read(block);
        int type = image.mime().equals("image/png") ? Document.PICTURE_TYPE_PNG : Document.PICTURE_TYPE_JPEG;
        String stage = "create-paragraph";
        log.debug("DOCX image start mode={} anchor={} layer={} wrap={} rotationDeg={} widthMm={} heightMm={} mime={} bytes={} xOffsetMm={} yOffsetMm={}",
                place.mode(), place.anchor(), place.layer(), place.wrap(), place.rotationDeg(), image.widthMm(), image.heightMm(),
                image.mime(), image.bytes().length, place.xOffsetMm(), place.yOffsetMm());
        try {
            var paragraph = context.imageParagraph(place);
            stage = "add-picture";
            var picture = paragraph.createRun().addPicture(new ByteArrayInputStream(image.bytes()), type, "image",
                    Units.toEMU(image.widthMm() / 25.4 * 72), Units.toEMU(image.heightMm() / 25.4 * 72));
            stage = "apply-rotation";
            if (place.rotationDeg() != 0) {
                long rot = Math.round(place.rotationDeg() * 60000);
                picture.getCTPicture().getSpPr().getXfrm().setRot((int)rot);
            }
            if (!place.mode().equals("inline")) {
                stage = "create-anchor";
                var drawing = paragraph.getRuns().getLast().getCTR().getDrawingArray(0);
                boolean page = place.anchor().equals("page");
                double width = page ? context.page().pageWidthMm() : context.availableWidthMm();
                double height = page ? context.page().pageHeightMm() : 0;
                position(drawing, place, ImagePlacement.zIndex(block), width, height);
            }
            log.debug("DOCX image completed mode={} stage={}", place.mode(), stage);
        } catch (Exception e) {
            // Keep the original cause for the API exception handler and the full server stack trace.
            log.error("DOCX_IMAGE_RENDER_FAILED stage={} mode={} anchor={} layer={} wrap={} rotationDeg={} widthMm={} heightMm={} mime={} bytes={} cause={}: {}",
                    stage, place.mode(), place.anchor(), place.layer(), place.wrap(), place.rotationDeg(),
                    image.widthMm(), image.heightMm(), image.mime(), image.bytes().length,
                    e.getClass().getName(), e.getMessage(), e);
            throw new IllegalArgumentException("DOCX_IMAGE_RENDER_FAILED: stage=" + stage
                    + "; cause=" + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()), e);
        }
    }

    static void position(CTDrawing drawing, ImagePlacement place, long order, double areaWidth, double areaHeight) {
        var inline = drawing.getInlineArray(0);
        // Build the anchor with XMLBeans typed setters: the XMLBeans DOM
        // implementation is read-only for DOM Level 3 operations.
        // OOXML CTAnchor sequence: simplePos, positionH, positionV, extent,
        // effectExtent?, wrap, docPr, cNvGraphicFramePr?, graphic.
        CTAnchor anchor = drawing.addNewAnchor();
        anchor.setDistT(0);
        anchor.setDistB(0);
        anchor.setDistL(0);
        anchor.setDistR(0);
        anchor.setSimplePos2(false);
        anchor.setRelativeHeight(order);
        anchor.setBehindDoc(place.layer().equals("behind"));
        anchor.setLocked(false);
        boolean pageAnchor = place.anchor().equals("page");
        anchor.setLayoutInCell(!pageAnchor);
        anchor.setAllowOverlap(true);
        var simple = anchor.addNewSimplePos();
        simple.setX(0L);
        simple.setY(0L);
        var posH = anchor.addNewPositionH();
        posH.setRelativeFrom(STRelFromH.Enum.forInt(place.anchor().equals("page") ? STRelFromH.INT_PAGE : STRelFromH.INT_COLUMN));
        double left = place.mode().equals("overlay") ? place.leftMm(areaWidth, inline.getExtent().getCx() / 36000.0) : place.xOffsetMm();
        posH.setPosOffset((int) Math.round(left * 36000));
        var posV = anchor.addNewPositionV();
        posV.setRelativeFrom(STRelFromV.Enum.forInt(place.anchor().equals("page") ? STRelFromV.INT_PAGE : STRelFromV.INT_PARAGRAPH));
        double top = place.mode().equals("overlay") ? place.topMm(areaHeight, inline.getExtent().getCy() / 36000.0) : place.yOffsetMm();
        posV.setPosOffset((int) Math.round(top * 36000));
        anchor.addNewExtent().set(inline.getExtent());
        if (inline.isSetEffectExtent()) anchor.addNewEffectExtent().set(inline.getEffectExtent());
        if (place.mode().equals("overlay") || place.wrap().equals("none")) {
            anchor.addNewWrapNone();
        } else if (place.wrap().equals("topBottom")) {
            // CTWrapTopBottom is absent from poi-ooxml-lite, so the element
            // is inserted as an untyped node instead of a typed setter.
            try (XmlCursor cursor = anchor.newCursor()) {
                cursor.toEndToken();
                cursor.insertElement(new QName(WP_NS, "wrapTopAndBottom", "wp"));
            }
        } else {
            var wrap = anchor.addNewWrapSquare();
            if (place.mode().equals("floating")) wrap.setWrapText(STWrapText.Enum.forInt(STWrapText.INT_BOTH_SIDES));
        }
        anchor.addNewDocPr().set(inline.getDocPr());
        if (inline.isSetCNvGraphicFramePr()) anchor.addNewCNvGraphicFramePr().set(inline.getCNvGraphicFramePr());
        anchor.addNewGraphic().set(inline.getGraphic());
        drawing.removeInline(0);
    }
}
