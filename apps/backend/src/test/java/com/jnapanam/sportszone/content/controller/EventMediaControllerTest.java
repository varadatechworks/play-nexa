package com.jnapanam.sportszone.content.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.security.ClamAvUploadScanner;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class EventMediaControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ClamAvUploadScanner scanner = mock(ClamAvUploadScanner.class);
    private final EventMediaController controller = new EventMediaController(jdbc, scanner);

    private static byte[] png() {
        return new byte[]{(byte)137,80,78,71,13,10,26,10,0,0,0,0,73,72,68,82};
    }

    @Test
    void validEventImageIsScannedBeforeDatabasePersistence() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/admin/content/media/images");
        request.setServerName("api.example.test");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            MockMultipartFile file = new MockMultipartFile("file", "event.png", "image/png", png());
            var result = controller.upload(file);
            verify(scanner).scan(org.mockito.AdditionalMatchers.aryEq(png()));
            verify(jdbc).update(contains("insert into event_media_images"), any(UUID.class),
                    org.mockito.AdditionalMatchers.aryEq(png()), eq("image/png"), eq(png().length));
            assertNotNull(result.get("id"));
            assertTrue(result.get("url").contains("/api/v1/public/content/media/images/"));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void rejectsInvalidImageSignatureBeforeScanningOrPersistence() {
        MockMultipartFile file = new MockMultipartFile("file", "event.png", "image/png", "not an image".getBytes());
        assertThrows(BadRequestException.class, () -> controller.upload(file));
        verifyNoInteractions(scanner, jdbc);
    }

    @Test
    void infectedEventImageIsNotPersisted() {
        doThrow(new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "infected"))
                .when(scanner).scan(org.mockito.AdditionalMatchers.aryEq(png()));
        MockMultipartFile file = new MockMultipartFile("file", "event.png", "image/png", png());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.upload(file));
        verify(scanner).scan(org.mockito.AdditionalMatchers.aryEq(png()));
        verifyNoInteractions(jdbc);
    }

    @Test
    void oversizedEventImageIsRejectedBeforeReadingOrScanning() {
        byte[] oversized = new byte[2 * 1024 * 1024 + 1];
        MockMultipartFile file = new MockMultipartFile("file", "event.png", "image/png", oversized);
        assertThrows(BadRequestException.class, () -> controller.upload(file));
        verifyNoInteractions(scanner, jdbc);
    }
}
