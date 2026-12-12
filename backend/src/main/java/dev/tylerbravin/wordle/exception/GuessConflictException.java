package dev.tylerbravin.wordle.exception;

/** The game changed since the client last saw it, e.g. a guess made in another tab. */
public class GuessConflictException extends RuntimeException {
    public GuessConflictException() {
        super("This game has moved on - refresh the page to catch up");
    }
}
