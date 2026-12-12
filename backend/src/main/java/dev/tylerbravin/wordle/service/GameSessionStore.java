package dev.tylerbravin.wordle.service;

import java.util.Optional;
import java.util.UUID;

/** Persists {@link GameSession} state, keyed by {@code gameId}. */
interface GameSessionStore {

    void save(GameSession session);

    /**
     * Saves {@code updated} only if the stored session still has {@code expectedGuesses}
     * guesses, as one atomic step - so simultaneous requests can't overwrite each other.
     *
     * @return false if the session had changed (or expired) and nothing was saved
     */
    boolean replace(GameSession updated, int expectedGuesses);

    Optional<GameSession> find(UUID gameId);
}
