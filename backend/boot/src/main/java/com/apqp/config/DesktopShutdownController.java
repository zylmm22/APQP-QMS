package com.apqp.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@Profile("desktop")
public class DesktopShutdownController {

    private final ConfigurableApplicationContext applicationContext;

    @Value("${apqp.local.shutdown-token:}")
    private String shutdownToken;

    public DesktopShutdownController(ConfigurableApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @PostMapping("/internal/desktop/shutdown")
    public ResponseEntity<Void> shutdown(
            @RequestHeader(value = "X-APQP-Shutdown-Token", required = false) String token) {
        if (shutdownToken.isBlank() || token == null || !MessageDigest.isEqual(
                shutdownToken.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        Thread.startVirtualThread(() -> {
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            applicationContext.close();
        });
        return ResponseEntity.accepted().build();
    }
}
