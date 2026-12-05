package com.jnapanam.sportszone.security;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * ClamAV clamd INSTREAM scanner for user-supplied image bytes.
 * Production uploads fail closed when scanning is not enabled or the scanner is unavailable.
 */
@Component
public class ClamAvUploadScanner {
    private static final int CHUNK_BYTES = 64 * 1024;
    private static final int MAX_RESPONSE_BYTES = 1024;

    private final boolean enabled;
    private final String host;
    private final int port;
    private final int timeoutMillis;
    private final boolean production;

    public ClamAvUploadScanner(
            @Value("${app.security.upload-malware-scan-enabled:false}") boolean enabled,
            @Value("${CLAMAV_HOST:}") String host,
            @Value("${CLAMAV_PORT:3310}") int port,
            @Value("${app.security.upload-scan-timeout-ms:5000}") int timeoutMillis,
            Environment environment) {
        this.enabled = enabled;
        this.host = host == null ? "" : host.trim();
        this.port = port;
        this.timeoutMillis = Math.max(500, Math.min(timeoutMillis, 15000));
        String appEnv = environment.getProperty("APP_ENV", "");
        this.production = "prod".equalsIgnoreCase(appEnv) || "production".equalsIgnoreCase(appEnv)
                || environment.acceptsProfiles(Profiles.of("prod", "production"));
    }

    public void scan(byte[] bytes) {
        if (!enabled) {
            if (production) {
                throw unavailable("Upload malware scanning is not enabled");
            }
            return;
        }
        if (host.isBlank() || port < 1 || port > 65535) {
            throw unavailable("Upload malware scanner is not configured");
        }
        if (bytes == null || bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty upload");
        }

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMillis);
            socket.setSoTimeout(timeoutMillis);
            try (DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
                output.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
                int offset = 0;
                while (offset < bytes.length) {
                    int length = Math.min(CHUNK_BYTES, bytes.length - offset);
                    output.writeInt(length);
                    output.write(bytes, offset, length);
                    offset += length;
                }
                output.writeInt(0);
                output.flush();
            }
            String response = readResponse(socket.getInputStream());
            if (response.endsWith(" OK")) return;
            if (response.contains(" FOUND")) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Uploaded file was rejected by malware scanning");
            }
            throw unavailable("Upload malware scanner returned an invalid response");
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw unavailable("Upload malware scanner is unavailable");
        }
    }

    private static String readResponse(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (bytes.size() < MAX_RESPONSE_BYTES) {
            int value = input.read();
            if (value < 0 || value == 0 || value == '\n') break;
            bytes.write(value);
        }
        if (bytes.size() == 0 || bytes.size() >= MAX_RESPONSE_BYTES) {
            throw new IOException("Invalid ClamAV response");
        }
        return bytes.toString(StandardCharsets.US_ASCII).trim();
    }

    private static ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}
