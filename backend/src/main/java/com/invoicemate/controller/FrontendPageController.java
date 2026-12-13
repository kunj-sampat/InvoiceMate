package com.invoicemate.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Serves public HTML entry pages with OpenGraph meta URLs dynamically resolved
 * to absolute HTTPS URLs so LinkedIn, WhatsApp, and social link crawlers
 * render rich preview cards reliably across local, Render, and custom domains.
 */
@Controller
public class FrontendPageController {

    private static final Pattern SAFE_HOST_PATTERN = Pattern.compile("^[a-zA-Z0-9.-]+(:\\d{1,5})?$");

    @Value("${app.base-url:http://localhost:8080}")
    private String appBaseUrl;

    @GetMapping(value = {"/", "/index.html"}, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> indexPage(HttpServletRequest request) {
        return serveHtmlWithOpenGraph("index.html", "/", request);
    }

    @GetMapping(value = "/pay.html", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> payPage(HttpServletRequest request) {
        return serveHtmlWithOpenGraph("pay.html", "/pay.html", request);
    }

    private ResponseEntity<String> serveHtmlWithOpenGraph(String filename, String pagePath, HttpServletRequest request) {
        String html = readFrontendHtml(filename);
        if (html == null) {
            return ResponseEntity.notFound().build();
        }
        String baseUrl = resolvePublicBaseUrl(request);
        String rendered = rewriteOpenGraphUrls(html, baseUrl, pagePath);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noCache())
                .body(rendered);
    }

    String resolvePublicBaseUrl(HttpServletRequest request) {
        String configured = normalizeConfiguredBaseUrl(appBaseUrl);
        if (configured != null && !isLocalHostUrl(configured)) {
            return configured;
        }
        if (request != null) {
            String fwdProto = firstHeaderToken(request.getHeader("X-Forwarded-Proto"));
            String fwdHost = firstHeaderToken(request.getHeader("X-Forwarded-Host"));

            String rawHost = (fwdHost != null && !fwdHost.isBlank()) ? fwdHost : request.getHeader("Host");
            if (rawHost != null) {
                rawHost = rawHost.trim();
                if (SAFE_HOST_PATTERN.matcher(rawHost).matches()) {
                    String scheme = "http";
                    if ("https".equalsIgnoreCase(fwdProto)
                            || "https".equalsIgnoreCase(request.getScheme())
                            || rawHost.toLowerCase(Locale.ROOT).endsWith(".onrender.com")) {
                        scheme = "https";
                    }
                    return scheme + "://" + rawHost;
                }
            }

            String serverName = request.getServerName();
            if (serverName != null && SAFE_HOST_PATTERN.matcher(serverName).matches()) {
                String scheme = "https".equalsIgnoreCase(request.getScheme()) ? "https" : "http";
                int port = request.getServerPort();
                boolean standardPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443) || port <= 0;
                return standardPort ? (scheme + "://" + serverName) : (scheme + "://" + serverName + ":" + port);
            }
        }
        return configured != null ? configured : "http://localhost:8080";
    }

    static String rewriteOpenGraphUrls(String html, String baseUrl, String pagePath) {
        if (html == null || baseUrl == null || baseUrl.isBlank()) {
            return html;
        }
        String cleanBase = baseUrl.replaceAll("/+$", "");
        String safePagePath = (pagePath != null && !pagePath.isBlank()) ? pagePath : "/";
        String absoluteImage = escapeAttr(cleanBase + "/assets/og-preview.png");
        String absolutePageUrl = escapeAttr(cleanBase + safePagePath);

        return html
                .replace("property=\"og:image\" content=\"assets/og-preview.png\"",
                        "property=\"og:image\" content=\"" + absoluteImage + "\"")
                .replace("name=\"twitter:image\" content=\"assets/og-preview.png\"",
                        "name=\"twitter:image\" content=\"" + absoluteImage + "\"")
                .replace("property=\"og:url\" content=\"" + safePagePath + "\"",
                        "property=\"og:url\" content=\"" + absolutePageUrl + "\"");
    }

    private String normalizeConfiguredBaseUrl(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim().replaceAll("/+$", "");
        if (trimmed.isEmpty()) return null;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return null;
        }
        return trimmed;
    }

    private boolean isLocalHostUrl(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://localhost")
                || lower.startsWith("https://localhost")
                || lower.startsWith("http://127.0.0.1")
                || lower.startsWith("https://127.0.0.1");
    }

    private String firstHeaderToken(String header) {
        if (header == null || header.isBlank()) return null;
        int comma = header.indexOf(',');
        return (comma >= 0 ? header.substring(0, comma) : header).trim();
    }

    private static String escapeAttr(String s) {
        return s.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private String readFrontendHtml(String filename) {
        Path[] candidates = {
                Paths.get("../frontend", filename),
                Paths.get("frontend", filename)
        };
        for (Path p : candidates) {
            if (Files.isRegularFile(p)) {
                try {
                    return Files.readString(p, StandardCharsets.UTF_8);
                } catch (IOException ignored) {}
            }
        }
        ClassPathResource res = new ClassPathResource("static/" + filename);
        if (res.exists()) {
            try (InputStream in = res.getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ignored) {}
        }
        return null;
    }
}
