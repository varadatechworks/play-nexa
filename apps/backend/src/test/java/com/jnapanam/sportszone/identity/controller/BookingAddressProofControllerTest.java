package com.jnapanam.sportszone.identity.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.security.ClamAvUploadScanner;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

class BookingAddressProofControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ClamAvUploadScanner scanner = mock(ClamAvUploadScanner.class);
    private final BookingAddressProofController controller = new BookingAddressProofController(jdbc, scanner);

    private static Jwt jwt(UUID userId) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(userId.toString()).issuedAt(now).expiresAt(now.plusSeconds(60)).build();
    }

    private static byte[] pdf() {
        return "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    @Test
    void validAddressProofIsScannedBeforeAnyDatabaseMutation() throws Exception {
        UUID userId = UUID.randomUUID();
        byte[] bytes = pdf();
        MockMultipartFile file = new MockMultipartFile("file", "passport.pdf", "application/pdf", bytes);

        var result = controller.upload(jwt(userId), "PASSPORT", file);

        assertEquals("PASSPORT", result.documentType());
        assertEquals("PENDING", result.status());
        assertTrue(result.uploaded());
        InOrder order = inOrder(scanner, jdbc);
        order.verify(scanner).scan(org.mockito.AdditionalMatchers.aryEq(bytes));
        order.verify(jdbc).update(contains("update booking_address_proofs"), eq(userId));
        order.verify(jdbc).update(contains("insert into booking_address_proofs"),
                any(UUID.class), eq(userId), eq("PASSPORT"), eq("application/pdf"),
                eq("address-proof"), org.mockito.AdditionalMatchers.aryEq(bytes));
    }

    @Test
    void invalidSignatureIsRejectedBeforeScannerOrDatabase() {
        UUID userId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "passport.pdf",
                "application/pdf", "not a PDF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        assertThrows(BadRequestException.class, () -> controller.upload(jwt(userId), "PASSPORT", file));

        verifyNoInteractions(scanner, jdbc);
    }

    @Test
    void infectedAddressProofIsRejectedAndNeverSupersedesExistingReview() {
        UUID userId = UUID.randomUUID();
        byte[] bytes = pdf();
        MockMultipartFile file = new MockMultipartFile("file", "passport.pdf", "application/pdf", bytes);
        doThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "infected"))
                .when(scanner).scan(org.mockito.AdditionalMatchers.aryEq(bytes));

        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> controller.upload(jwt(userId), "PASSPORT", file));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, failure.getStatusCode());
        verify(scanner).scan(org.mockito.AdditionalMatchers.aryEq(bytes));
        verifyNoInteractions(jdbc);
    }

    @Test
    void invalidDocumentTypeAndOversizedFileAreRejectedBeforeScanning() {
        UUID userId = UUID.randomUUID();
        MockMultipartFile validPdf = new MockMultipartFile("file", "passport.pdf", "application/pdf", pdf());
        assertThrows(BadRequestException.class, () -> controller.upload(jwt(userId), "OTHER", validPdf));

        byte[] oversized = new byte[2 * 1024 * 1024 + 1];
        MockMultipartFile tooLarge = new MockMultipartFile("file", "passport.pdf", "application/pdf", oversized);
        assertThrows(BadRequestException.class, () -> controller.upload(jwt(userId), "PASSPORT", tooLarge));
        verifyNoInteractions(scanner, jdbc);
    }
}
