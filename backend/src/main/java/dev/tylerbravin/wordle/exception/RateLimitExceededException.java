package dev.tylerbravin.wordle.exception;

public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super("Too many requests - try again in " + humanize(retryAfterSeconds) + ".");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** The frontend shows {@code message} as-is, so "50 minutes" rather than "2958s". */
    static String humanize(long seconds) {
        if (seconds < 90) {
            return seconds + (seconds == 1 ? " second" : " seconds");
        }
        long minutes = (seconds + 59) / 60;
        return minutes + " minutes";
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
