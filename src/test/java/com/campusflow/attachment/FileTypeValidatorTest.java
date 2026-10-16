package com.campusflow.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.shared.ApiException;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class FileTypeValidatorTest {

    private final FileTypeValidator validator = new FileTypeValidator();

    @Test
    void acceptsCompactCatalogPdfDetectedFromItsBytes() throws IOException {
        byte[] bytes;
        try (InputStream input = FileTypeValidatorTest.class.getResourceAsStream("/com/campusflow/attachment/valid-compact-catalog.pdf")) {
            assertThat(input).isNotNull();
            bytes = input.readAllBytes();
        }

        assertThat(validator.validate("report.pdf", "application/pdf", bytes)).isEqualTo("application/pdf");
    }

    @Test
    void rejectsPdfWhenDeclaredMediaTypeDoesNotMatchItsExtension() throws IOException {
        byte[] bytes = compactCatalogPdf();

        assertThatThrownBy(() -> validator.validate("report.pdf", "image/png", bytes)).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsGarbageEvenWhenExtensionAndDeclaredMediaTypeSayPdf() {
        byte[] bytes = "not a PDF document".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> validator.validate("report.pdf", "application/pdf", bytes)).isInstanceOf(ApiException.class);
    }

    private static byte[] compactCatalogPdf() throws IOException {
        try (InputStream input = FileTypeValidatorTest.class.getResourceAsStream("/com/campusflow/attachment/valid-compact-catalog.pdf")) {
            assertThat(input).isNotNull();
            return input.readAllBytes();
        }
    }
}
