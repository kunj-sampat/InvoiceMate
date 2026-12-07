package com.invoicemate.config;

import com.invoicemate.exception.BadRequestException;

import java.text.NumberFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Central ISO-4217 currency registry, validation, and locale-aware formatting helpers.
 * Default base ledger currency is INR; export currencies are synced against ECB/Frankfurter.
 */
public final class CurrencyUtil {

    public record CurrencyMeta(String code, String symbol, String asciiPrefix, String name, Locale numberLocale) {}

    private static final Map<String, CurrencyMeta> SUPPORTED = new LinkedHashMap<>();

    static {
        register("INR", "\u20B9", "Rs. ", "Indian Rupee", Locale.forLanguageTag("en-IN"));
        register("USD", "$", "$", "US Dollar", Locale.US);
        register("EUR", "\u20AC", "EUR ", "Euro", Locale.US);
        register("GBP", "\u00A3", "GBP ", "British Pound", Locale.UK);
        register("SGD", "S$", "S$", "Singapore Dollar", Locale.US);
        register("AUD", "A$", "A$", "Australian Dollar", Locale.US);
        register("CAD", "C$", "C$", "Canadian Dollar", Locale.US);
        register("JPY", "\u00A5", "JPY ", "Japanese Yen", Locale.US);
        register("CHF", "CHF ", "CHF ", "Swiss Franc", Locale.US);
    }

    private static void register(String code, String symbol, String asciiPrefix, String name, Locale locale) {
        SUPPORTED.put(code, new CurrencyMeta(code, symbol, asciiPrefix, name, locale));
    }

    private CurrencyUtil() {}

    public static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return "INR";
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED.containsKey(norm)) {
            throw new BadRequestException("Unsupported currency code: " + norm);
        }
        return norm;
    }

    public static String normalizeOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return "INR";
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        return SUPPORTED.containsKey(norm) ? norm : "INR";
    }

    public static CurrencyMeta meta(String currency) {
        return SUPPORTED.getOrDefault(normalizeOrDefault(currency), SUPPORTED.get("INR"));
    }

    public static String symbolFor(String currency) {
        return meta(currency).symbol();
    }

    public static String prefixFor(String currency, boolean supportsUnicodeSymbol) {
        CurrencyMeta m = meta(currency);
        return supportsUnicodeSymbol ? m.symbol() : m.asciiPrefix();
    }

    public static List<Map<String, String>> listSupportedCurrencies() {
        return SUPPORTED.values().stream()
                .map(m -> Map.of(
                        "code", m.code(),
                        "symbol", m.symbol(),
                        "name", m.name()
                ))
                .toList();
    }

    public static String formatAmount(double amount, String currency, boolean unicodeSupported) {
        CurrencyMeta m = meta(currency);
        NumberFormat nf = NumberFormat.getNumberInstance(m.numberLocale());
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return prefixFor(m.code(), unicodeSupported) + nf.format(Math.max(0.0, amount));
    }

    public static String formatInr(double amount, boolean unicodeSupported) {
        return formatAmount(amount, "INR", unicodeSupported);
    }

    public static double round2(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 0.0;
        return Math.round(value * 100.0) / 100.0;
    }

    public static double roundRate(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 1.0;
        return Math.round(value * 10000.0) / 10000.0;
    }
}
