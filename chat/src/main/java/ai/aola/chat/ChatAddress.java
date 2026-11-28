package ai.aola.chat;

import java.util.Locale;
import java.util.regex.Pattern;

/** Builds the address of a chat page. Pure Java so the JVM tests can run it. */
final class ChatAddress {
    static final String HOST = "chat.aola.ai";
    static final String DEFAULT_REF = "android";

    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{1,38}[a-z0-9]");
    private static final Pattern REF = Pattern.compile("[a-z0-9_-]{1,40}");
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2}");

    private ChatAddress() {}

    /**
     * Returns {@code https://chat.aola.ai/c/<slug>?app=1&ref=<ref>[&lang=<xx>]}, or null when the
     * slug is not valid. An invalid ref falls back to {@link #DEFAULT_REF}; an invalid language is
     * left out. The old codes that {@code Locale.getLanguage()} still returns for Hebrew,
     * Indonesian and Yiddish ({@code iw}, {@code in}, {@code ji}) are sent as {@code he}, {@code id}
     * and {@code yi}, as the iOS library sends them.
     */
    static String build(String slug, String ref, String language) {
        if (slug == null || !SLUG.matcher(slug).matches()) {
            return null;
        }
        String safeRef = (ref != null && REF.matcher(ref).matches()) ? ref : DEFAULT_REF;
        StringBuilder address = new StringBuilder("https://")
                .append(HOST)
                .append("/c/")
                .append(slug)
                .append("?app=1&ref=")
                .append(safeRef);
        if (language != null) {
            String lang = currentCode(language.toLowerCase(Locale.ROOT));
            if (LANGUAGE.matcher(lang).matches()) {
                address.append("&lang=").append(lang);
            }
        }
        return address.toString();
    }

    private static String currentCode(String language) {
        switch (language) {
            case "iw":
                return "he";
            case "in":
                return "id";
            case "ji":
                return "yi";
            default:
                return language;
        }
    }
}
