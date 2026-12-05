package dev.tylerbravin.wordle.ratelimit;

/**
 * Groups of endpoints that share a rate limit. Each bucket is counted
 * separately, so e.g. creating Custom puzzles can be throttled much harder
 * than ordinary gameplay without a busy game eating into that allowance.
 */
public enum RateLimitBucket {

    /** {@code POST /api/custom} - validates the word against an external API and stores a puzzle. */
    CREATE_CUSTOM("create-custom"),

    /** {@code GET /api/dictionary/**} - proxies to external dictionary APIs. */
    DICTIONARY("dictionary"),

    /** Everything else under {@code /api/**}: starting games, guessing, fetching state. */
    GAME("game");

    private final String key;

    RateLimitBucket(String key) {
        this.key = key;
    }

    /** The name used for this bucket in {@code application.yml} and in Redis keys. */
    public String key() {
        return key;
    }

    /**
     * Works out which bucket a request belongs to.
     *
     * @param method HTTP method, e.g. {@code POST}
     * @param path   request path relative to the context root, e.g. {@code /api/custom}
     */
    public static RateLimitBucket forRequest(String method, String path) {
        if ("POST".equalsIgnoreCase(method) && ("/api/custom".equals(path) || "/api/custom/".equals(path))) {
            return CREATE_CUSTOM;
        }
        if (path.startsWith("/api/dictionary/")) {
            return DICTIONARY;
        }
        return GAME;
    }
}
