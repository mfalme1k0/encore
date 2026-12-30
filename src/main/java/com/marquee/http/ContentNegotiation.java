package com.marquee.http;

import com.sun.net.httpserver.HttpExchange;
import java.util.Locale;

/**
 * Negotiates the response format from the {@code Accept} header.
 * <p>
 * Rules:
 * <ul>
 *   <li>Each format takes its q from the most specific matching {@code Accept} range.</li>
 *   <li>q=0 excludes that format.</li>
 *   <li>Highest q wins; on a tie, an exact media type beats a wildcard.</li>
 *   <li>If still tied or no {@code Accept} header, JSON wins.</li>
 *   <li>If nothing matches, return JSON (not 406).</li>
 * </ul>
 */
public final class ContentNegotiation {

    private ContentNegotiation() {}

    /** Supported response formats. */
    public enum Format {
        JSON("application/json"),
        HTML("text/html");

        private final String mediaType;

        Format(String mediaType) {
            this.mediaType = mediaType;
        }

        public String mediaType() {
            return mediaType;
        }
    }

    /**
     * Parses the {@code Accept} header string and returns the best matching format.
     * Package-private for testing.
     * Never returns null: defaults to JSON when no header or no supported match.
     */
    static Format negotiate(String accept) {
        if (accept == null || accept.isBlank()) {
            return Format.JSON;
        }

        // Best quality per format: index 0 = JSON, 1 = HTML.
        double[] bestQ = {0.0, 0.0};
        boolean[] bestExact = {false, false};
        boolean[] excluded = {false, false};

        for (String range : accept.split(",")) {
            String trimmed = range.trim();
            if (trimmed.isEmpty()) {
                continue;
            }

            String[] parts = trimmed.split(";", -1);
            String mediaType = parts[0].trim().toLowerCase(Locale.ROOT);
            double q = 1.0;

            for (int i = 1; i < parts.length; i++) {
                String param = parts[i].trim();
                if (param.regionMatches(true, 0, "q=", 0, 2)) {
                    try {
                        q = Double.parseDouble(param.substring(2).trim());
                    } catch (NumberFormatException ignored) {
                        q = 1.0;
                    }
                }
            }

            // Determine which formats this range matches and with what specificity.
            int formatIdx = matchFormat(mediaType);
            boolean exact = isExact(mediaType);

            if (q <= 0.0) {
                // q=0: explicitly not acceptable. Exclude matched format(s).
                if (formatIdx == 0) excluded[0] = true;
                else if (formatIdx == 1) excluded[1] = true;
                else if ("*/*".equals(mediaType)) {
                    excluded[0] = true;
                    excluded[1] = true;
                }
                continue;
            }

            if (formatIdx >= 0) {
                updateBest(bestQ, bestExact, formatIdx, q, exact);
            } else if ("*/*".equals(mediaType)) {
                // Wildcard matches both formats.
                updateBest(bestQ, bestExact, 0, q, false);
                updateBest(bestQ, bestExact, 1, q, false);
            }
        }

        // Apply q=0 exclusions.
        if (excluded[0]) bestQ[0] = -1.0;
        if (excluded[1]) bestQ[1] = -1.0;

        // Both excluded -> default JSON.
        if (bestQ[0] < 0 && bestQ[1] < 0) {
            return Format.JSON;
        }
        if (bestQ[0] < 0) {
            return Format.HTML;
        }
        if (bestQ[1] < 0) {
            return Format.JSON;
        }

        // Highest q wins.
        if (bestQ[1] > bestQ[0]) {
            return Format.HTML;
        }
        if (bestQ[0] > bestQ[1]) {
            return Format.JSON;
        }

        // Tie on q: exact match beats wildcard.
        if (bestExact[0] && !bestExact[1]) {
            return Format.JSON;
        }
        if (bestExact[1] && !bestExact[0]) {
            return Format.HTML;
        }

        // Still tied (both exact or both wildcard): JSON wins.
        return Format.JSON;
    }

    /**
     * Parses the {@code Accept} header from the exchange and negotiates the format.
     * Never returns null: defaults to JSON when no header or no supported match.
     */
    public static Format negotiate(HttpExchange exchange) {
        return negotiate(exchange.getRequestHeaders().getFirst("Accept"));
    }

    /**
     * Returns the format index (0=JSON, 1=HTML) matched by a media type, or -1
     * if the type matches no specific format (e.g. {@code wildcard Accept}).
     */
    private static int matchFormat(String mediaType) {
        return switch (mediaType) {
            case "application/json" -> 0;
            case "text/html" -> 1;
            case "application/*" -> 0;
            case "text/*" -> 1;
            default -> -1;
        };
    }

    private static boolean isExact(String mediaType) {
        return "application/json".equals(mediaType) || "text/html".equals(mediaType);
    }

    private static void updateBest(double[] bestQ, boolean[] bestExact, int idx,
                                   double q, boolean exact) {
        if (q > bestQ[idx] || (q == bestQ[idx] && exact && !bestExact[idx])) {
            bestQ[idx] = q;
            bestExact[idx] = exact;
        }
    }
}
