package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.InlineImage;
import io.mioasis.document.model.ImagePlacement;
import java.util.Set;
import java.util.Base64;

/** Embedded images; overlay uses FOP absolute block-container positioning. */
final class FoImageRenderer implements FoBlockRenderer {
    @Override public Set<String> types() { return Set.of("image"); }
    @Override public void render(FoContext context, JsonNode block) {
        var image = InlineImage.read(block);
        var placement = ImagePlacement.read(block);
        if (!placement.mode().equals("inline") && block.path("format").path("placement").has("zIndex"))
            throw new IllegalArgumentException("PDF_IMAGE_Z_INDEX_UNSUPPORTED");
        if (placement.mode().equals("floating"))
            throw new IllegalArgumentException("PDF_IMAGE_FLOATING_UNSUPPORTED");
        if (placement.opacity() != 1)
            throw new IllegalArgumentException("PDF_IMAGE_OPACITY_UNSUPPORTED");
        if (placement.rotationDeg() != 0)
            throw new IllegalArgumentException("PDF_IMAGE_ROTATION_UNSUPPORTED: FOP cannot guarantee portable image rotation");
        if (placement.mode().equals("overlay")) {
            if (!placement.anchor().equals("cell") && !placement.anchor().equals("paragraph"))
                throw new IllegalArgumentException("PDF_IMAGE_ANCHOR_UNSUPPORTED");
            context.append("<fo:block-container absolute-position=\"absolute\" left=\"")
                .append(placement.xOffsetMm()).append("mm\" top=\"")
                .append(placement.yOffsetMm()).append("mm\" width=\"")
                .append(image.widthMm()).append("mm\" height=\"")
                .append(image.heightMm()).append("mm\">");
        }
        String encoded = Base64.getEncoder().encodeToString(image.bytes());
        context.append("<fo:block><fo:external-graphic src=\"url('data:")
            .append(image.mime()).append(";base64,").append(encoded)
            .append("')\" content-width=\"").append(image.widthMm())
            .append("mm\" content-height=\"").append(image.heightMm())
            .append("mm\" scaling=\"uniform\"/></fo:block>");
        if (placement.mode().equals("overlay")) context.append("</fo:block-container>");
    }
}
