package com.invoicemate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches live & historical foreign-exchange rates to INR from the Frankfurter (ECB) REST API.
 * Caches responses with a 30-minute TTL to keep invoice creation responsive without hammering ECB.
 */
@Service
public class ForexService {

    public record ForexQuote(
            String currency,
            String targetCurrency,
            double rate,
            LocalDate date,
            String source,
            boolean live
    ) {}

    private record CachedQuote(ForexQuote quote, long expiresAtMs) {}

    private static final long CACHE_TTL_MS = 30 * 60_000L;
    private static final int MAX_CACHE_ENTRIES = 500;

    @Value("${forex.api.base-url:https://api.frankfurter.app}")
    private String apiBaseUrl = "https://api.frankfurter.app";

    @Value("${forex.api.fallback-url:https://api.frankfurter.dev/v1}")
    private String fallbackBaseUrl = "https://api.frankfurter.dev/v1";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, CachedQuote> cache = new ConcurrentHashMap<>();

    public ForexQuote fetchRateToInr(String rawCurrency, LocalDate asOfDate) {
        String code = CurrencyUtil.normalizeCurrency(rawCurrency);
        LocalDate effectiveDate = (asOfDate != null && !asOfDate.isAfter(LocalDate.now())) ? asOfDate : LocalDate.now();
        if ("INR".equals(code)) {
            return new ForexQuote("INR", "INR", 1.0, effectiveDate, "Base Currency (INR)", true);
        }

        String dateSegment = (asOfDate != null && asOfDate.isBefore(LocalDate.now())) ? asOfDate.toString() : "latest";
        String cacheKey = code + ":" + dateSegment;
        long now = System.currentTimeMillis();

        CachedQuote cached = cache.get(cacheKey);
        if (cached != null && cached.expiresAtMs() > now) {
            return cached.quote();
        }

        ForexQuote liveQuote = tryFetchFromFrankfurter(apiBaseUrl, code, dateSegment, true);
        if (liveQuote == null && fallbackBaseUrl != null && !fallbackBaseUrl.isBlank()) {
            liveQuote = tryFetchFromFrankfurter(fallbackBaseUrl, code, dateSegment, false);
        }

        if (liveQuote == null) {
            throw new BadRequestException("Unable to fetch live ECB rate for " + code + ". Please enter a custom exchange rate manually.");
        }

        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= now);
        }
        cache.put(cacheKey, new CachedQuote(liveQuote, now + CACHE_TTL_MS));
        return liveQuote;
    }

    private ForexQuote tryFetchFromFrankfurter(String baseUrl, String currencyCode, String dateSegment, boolean legacyQueryParams) {
        if (baseUrl == null || baseUrl.isBlank()) return null;
        try {
            String trimmed = baseUrl.replaceAll("/+$", "");
            String query = legacyQueryParams
                    ? ("from=" + currencyCode + "&to=INR")
                    : ("base=" + currencyCode + "&symbols=INR");
            URI uri = URI.create(trimmed + "/" + dateSegment + "?" + query);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
                return null;
            }

            JsonNode root = objectMapper.readTree(resp.body());
            JsonNode rateNode = root.path("rates").path("INR");
            if (!rateNode.isNumber()) {
                return null;
            }
            double rate = CurrencyUtil.roundRate(rateNode.asDouble());
            if (rate <= 0 || Double.isNaN(rate) || Double.isInfinite(rate)) {
                return null;
            }

            LocalDate rateDate = LocalDate.now();
            String dateStr = root.path("date").asText("");
            if (!dateStr.isBlank()) {
                try {
                    rateDate = LocalDate.parse(dateStr);
                } catch (Exception ignored) {}
            }

            return new ForexQuote(currencyCode, "INR", rate, rateDate, "Frankfurter (ECB)", true);
        } catch (Exception ignored) {
            return null;
        }
    }
}
