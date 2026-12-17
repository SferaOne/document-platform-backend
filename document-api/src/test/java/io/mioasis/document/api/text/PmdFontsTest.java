package io.mioasis.document.api.text;

import io.mioasis.document.model.DocumentFonts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PmdFontsTest {
    private static final String PLAIN = "%PMD-0.1\n%PMD:meta\n%PMD:body\nTest\n%PMD:end\n";
    private static final String FALLBACK_ASSET = "%PMD:asset dp-noto-checkbox-symbols font/ttf base64\n";

    @Test
    void embedsFallbackForNewDocumentsWithCheckboxes() {
        String source = PLAIN.replace("Test", "☐ **☑**");
        String resolved = PmdFonts.embedDefaults(source);

        assertTrue(resolved.contains("font-family: \"" + DocumentFonts.defaultFamily().name() + "\", \"Noto Sans Symbols2\""));
        assertTrue(resolved.contains(FALLBACK_ASSET));
        assertTrue(resolved.contains("☐ **☑**"));
    }

    @Test
    void updatesSavedDefaultFontsOnce() {
        String saved = PmdFonts.embedDefaults(PLAIN);
        assertFalse(saved.contains(FALLBACK_ASSET));
        String repaired = PmdFonts.embedDefaults(saved.replace("Test", "☐"));

        assertTrue(repaired.contains(FALLBACK_ASSET));
        assertTrue(repaired.contains("%PMD:asset dp-default-regular"));
        assertEquals(repaired, PmdFonts.embedDefaults(repaired));
    }
    @Test
    void replacesTheLegacyDefaultAndKeepsCheckboxFallback() {
        String legacy = PLAIN.replace("Test\n", "☐\n" + """
            %PMD:style
            body { font-family: "Noto Serif"; }
            @font-face { font-family: "Noto Serif"; src: url(asset:dp-noto-serif-regular); font-weight: 400; font-style: normal; }
            """);
        String resolved = PmdFonts.embedDefaults(legacy);
        assertTrue(resolved.contains("font-family: \"" + DocumentFonts.defaultFamily().name() + "\", \"Noto Sans Symbols2\""));
        assertTrue(resolved.contains(FALLBACK_ASSET));
    }

    @Test
    void countsOnlyThePlatformFontAgainstTheSourceAllowance() {
        String embedded = PmdFonts.embedDefaults(PLAIN);
        int fontLength = PmdFonts.embeddedDefaultLength(embedded);
        assertTrue(fontLength > 0);
        assertEquals(embedded.indexOf("%PMD:end") - embedded.indexOf("%PMD:asset dp-default-regular"), fontLength);
        assertEquals(0, PmdFonts.embeddedDefaultLength(embedded.replace("font/ttf base64", "font/ttf utf8")));
    }

    @Test
    void leavesAnExplicitEmbeddedFamilyAndRecordedLayoutIntact() {
        String authored = PLAIN.replace("Test\n", "Test\n" + """
            %PMD:style
            body { font-family: "Invoice Font"; }
            @font-face { font-family: "Invoice Font"; src: url(asset:invoice-font); font-weight: 400; font-style: normal; }
            """);
        String recorded = PLAIN.replace("%PMD:end", "%PMD:layout\n%PMD:end");
        assertEquals(authored, PmdFonts.embedDefaults(authored));
        assertEquals(recorded, PmdFonts.embedDefaults(recorded));
    }
}
