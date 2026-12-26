package com.uobkh.workflowplatform.common.api;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfiguration implements WebMvcConfigurer {

    private static final String INVALID_ORIGIN = "CORS_ORIGIN entries must use http://host[:port] or https://host[:port]"
            + " without wildcards, user info, paths, queries, or fragments";

    private final String[] allowedOrigins;

    public WebConfiguration(@Value("${workflow.cors.allowed-origins}") String origins) {
        this.allowedOrigins = Arrays.stream(origins.split(","))
                .map(String::strip)
                .filter(origin -> !origin.isEmpty())
                .map(WebConfiguration::validateOrigin)
                .toArray(String[]::new);
    }

    private static String validateOrigin(String origin) {
        URI uri;
        try {
            uri = new URI(origin);
        } catch (URISyntaxException invalidOrigin) {
            throw new IllegalArgumentException(INVALID_ORIGIN);
        }

        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getHost().contains("%")
                || uri.getPort() > 65535 || uri.getRawAuthority().endsWith(":")
                || uri.getRawUserInfo() != null || !uri.getRawPath().isEmpty()
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(INVALID_ORIGIN);
        }
        return origin;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*");
    }
}

