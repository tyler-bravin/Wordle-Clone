package dev.tylerbravin.wordle.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Plain in-memory {@link GameSessionStore} test double - no real Redis needed for unit tests. */
class InMemoryGameSessionStore implements GameSessionStore {

    private final Map<UUID, GameSession> sessions = new ConcurrentHashMap<>();

    @Override
    public void save(GameSession session) {
        sessions.put(session.id(), session);
    }

    @Override
    public synchronized boolean replace(GameSession updated, int expectedGuesses) {
        GameSession current = sessions.get(updated.id());
        if (current == null || current.guesses().size() != expectedGuesses) {
            return false;
        }
        sessions.put(updated.id(), updated);
        return true;
    }

    @Override
    public Optional<GameSession> find(UUID gameId) {
        return Optional.ofNullable(sessions.get(gameId));
    }
}
