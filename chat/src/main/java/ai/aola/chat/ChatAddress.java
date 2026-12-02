package ai.aola.chat;

import java.util.Locale;
import java.util.regex.Pattern;

/** Builds the address of a chat page. Pure Java so the JVM tests can run it. */
final class ChatAddress {
    static final String HOST = "chat.aola.ai";
    static final String DEFAULT_REF = "android";
    /** The longest accepted userToken, in characters (the token is ASCII, so also in bytes). */
    static final int MAX_TOKEN_LENGTH = 4096;

    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{1,38}[a-z0-9]");
    private static final Pattern REF = Pattern.compile("[a-z0-9_-]{1,40}");
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2}");

    private static final Pattern TOKEN =
            Pattern.compile("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");

    private ChatAddress() {}

    /**
     * Returns {@code https://chat.aola.ai/c/<slug>?app=1&ref=<ref>[&lang=<xx>]}, or null when the
     * slug is not valid. An invalid ref falls back to {@link #DEFAULT_REF}; an invalid language is
     * left out. The old codes that {@code Locale.getLanguage()} still returns for Hebrew,
     * Indonesian and Yiddish ({@code iw}, {@code in}, {@code ji}) are sent as {@code he}, {@code id}
     * and {@code yi}, as the iOS library sends them.
     */
    static String build(String slug, String ref, String language) {
        return build(slug, ref, language, null);
    }

    /**
     * Like {@link #build(String, String, String)}, and appends {@code #id=<userToken>} when {@link
     * #isUserToken} accepts the token. Any other token, and null or empty, leaves the address
     * without a fragment: no one is signed in, and the page shows the chat it stored on the device
     * (a guest chat if none is stored).
     */
    static String build(String slug, String ref, String language, String userToken) {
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
        if (isUserToken(userToken)) {
            address.append("#id=").append(userToken);
        }
        return address.toString();
    }

    /**
     * The one rule for a userToken (C1): JWT-shaped (three dot-separated parts of {@code A-Z a-z
     * 0-9 _ -}) and at most {@link #MAX_TOKEN_LENGTH} characters. False for null and empty.
     */
    static boolean isUserToken(String userToken) {
        return userToken != null
                && userToken.length() <= MAX_TOKEN_LENGTH
                && TOKEN.matcher(userToken).matches();
    }

    /** The address cut at the first {@code #}, so without the token; null for null. */
    static String withoutUserToken(String address) {
        if (address == null) {
            return null;
        }
        int hash = address.indexOf('#');
        return hash < 0 ? address : address.substring(0, hash);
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
