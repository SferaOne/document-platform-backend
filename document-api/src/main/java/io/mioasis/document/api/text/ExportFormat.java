package io.mioasis.document.api.text;

import org.springframework.http.MediaType;

public enum ExportFormat {
    PDF("pdf", "application/pdf"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    HTML("html", "text/html;charset=UTF-8"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final String extension;
    private final MediaType mediaType;

    ExportFormat(String extension, String mediaType) {
        this.extension = extension;
        this.mediaType = MediaType.parseMediaType(mediaType);
    }

    public String extension() { return extension; }

    public MediaType mediaType() { return mediaType; }

    public static ExportFormat parse(String value) {
        return switch (value) {
            case "pdf" -> PDF;
            case "docx" -> DOCX;
            case "html" -> HTML;
            case "xlsx" -> XLSX;
            default -> throw unsupported(value);
        };
    }

    public void requireJsonSupport() {
        if (this != PDF && this != DOCX) throw unsupported(extension);
    }

    private static IllegalArgumentException unsupported(String value) {
        return new IllegalArgumentException("RENDER_FORMAT_UNSUPPORTED: " + value);
    }
}
