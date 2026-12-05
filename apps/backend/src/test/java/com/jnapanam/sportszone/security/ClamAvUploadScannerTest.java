package com.jnapanam.sportszone.security;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

class ClamAvUploadScannerTest {
    @Test
    void developmentCanSkipScannerButProductionFailsClosed() {
        assertDoesNotThrow(() -> new ClamAvUploadScanner(false, "", 3310, 1000,
                new MockEnvironment()).scan(new byte[]{1}));
        var production = new MockEnvironment().withProperty("APP_ENV", "production");
        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> new ClamAvUploadScanner(false, "", 3310, 1000, production).scan(new byte[]{1}));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
    }

    @Test
    void sendsBoundedClamAvInstreamChunksAndAcceptsCleanResponse() throws Exception {
        byte[] payload = new byte[100_000];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte)(i % 251);
        try (ServerSocket server = new ServerSocket(0)) {
            FutureTask<ScanRequest> task = new FutureTask<>(() -> receive(server, "stream: OK"));
            Thread thread = new Thread(task, "clamav-test-server");
            thread.setDaemon(true);
            thread.start();

            new ClamAvUploadScanner(true, "127.0.0.1", server.getLocalPort(), 2000,
                    new MockEnvironment()).scan(payload);

            ScanRequest request = task.get();
            assertEquals("zINSTREAM", request.command());
            assertArrayEquals(payload, request.payload());
            assertEquals(Arrays.asList(65536, 34464, 0), request.chunkLengths());
        }
    }

    @Test
    void infectedUploadIsRejectedWithUnprocessableEntity() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            FutureTask<ScanRequest> task = new FutureTask<>(() -> receive(server, "stream: Eicar-Test-Signature FOUND"));
            Thread thread = new Thread(task, "clamav-infected-test-server");
            thread.setDaemon(true);
            thread.start();

            ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                    () -> new ClamAvUploadScanner(true, "127.0.0.1", server.getLocalPort(), 2000,
                            new MockEnvironment()).scan(new byte[]{1,2,3}));
            assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, failure.getStatusCode());
            task.get();
        }
    }

    @Test
    void unavailableScannerFailsClosedWithServiceUnavailable() throws Exception {
        int port;
        try (ServerSocket server = new ServerSocket(0)) {
            port = server.getLocalPort();
        }
        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> new ClamAvUploadScanner(true, "127.0.0.1", port, 500,
                        new MockEnvironment()).scan(new byte[]{1,2,3}));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
    }

    private static ScanRequest receive(ServerSocket server, String response) throws Exception {
        try (Socket socket = server.accept()) {
            InputStream input = socket.getInputStream();
            byte[] commandBytes = input.readNBytes(10);
            if (commandBytes.length != 10 || commandBytes[9] != 0) {
                throw new IOException("Invalid INSTREAM command terminator");
            }
            String command = new String(commandBytes, 0, 9, StandardCharsets.US_ASCII);
            DataInputStream data = new DataInputStream(input);
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            java.util.List<Integer> chunks = new java.util.ArrayList<>();
            int length;
            while ((length = data.readInt()) > 0) {
                chunks.add(length);
                payload.write(data.readNBytes(length));
            }
            chunks.add(0);
            socket.getOutputStream().write((response + "\0").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return new ScanRequest(command, payload.toByteArray(), chunks);
        }
    }

    private record ScanRequest(String command, byte[] payload, java.util.List<Integer> chunkLengths) {}
}
