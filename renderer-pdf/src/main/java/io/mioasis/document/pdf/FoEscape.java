package io.mioasis.document.pdf;

/** XML escaping for XSL-FO output. */
final class FoEscape {
    private FoEscape() {
    }

    static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
