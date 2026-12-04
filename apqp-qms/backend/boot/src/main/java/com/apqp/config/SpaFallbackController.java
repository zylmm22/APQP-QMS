package com.apqp.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class SpaFallbackController {

    @GetMapping({"/", "/{*path}"})
    public Object forward(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (isReservedPath(path)) {
            return ResponseEntity.notFound().build();
        }
        if (path.contains(".")) {
            return staticResource(path);
        }
        return new ModelAndView("forward:/index.html");
    }

    private Object staticResource(String path) {
        if (path.contains("..") || path.contains("\\")) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = new ClassPathResource("static" + path);
        if (!resource.exists() || !resource.isReadable()) {
            return ResponseEntity.notFound().build();
        }
        MediaType mediaType = MediaTypeFactory.getMediaType(resource)
                .orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok().contentType(mediaType).body(resource);
    }

    private boolean isReservedPath(String path) {
        return path.equals("/api") || path.startsWith("/api/")
                || path.equals("/actuator") || path.startsWith("/actuator/")
                || path.equals("/h2-console") || path.startsWith("/h2-console/");
    }
}
