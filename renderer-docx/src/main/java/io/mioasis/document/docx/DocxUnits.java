package io.mioasis.document.docx;

/** Conversions between the DM metric units and the OOXML units used by Apache POI. */
public final class DocxUnits {
    private static final double TWIPS_PER_MM = 56.6929;

    private DocxUnits() {
    }

    /** Millimetres to twentieths of a point (twips), the unit of OOXML spacing and widths. */
    public static int twips(double millimetres) {
        return (int) Math.round(millimetres * TWIPS_PER_MM);
    }
}
