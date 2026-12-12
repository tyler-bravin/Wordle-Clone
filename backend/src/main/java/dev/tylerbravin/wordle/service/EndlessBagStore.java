package dev.tylerbravin.wordle.service;

import java.util.Optional;
import java.util.UUID;

/** Persists a player's Endless shuffle bag, keyed by {@code playerId}. */
interface EndlessBagStore {

    /**
     * @param seed  decides the word order, so the order itself needn't be stored
     * @param dealt how many words this player has been dealt, across all cycles
     */
    record Bag(long seed, long dealt) {
    }

    void create(UUID playerId, long seed);

    Optional<Bag> find(UUID playerId);

    /** Atomically counts one more dealt word and returns the new total. */
    long incrementDealt(UUID playerId);
}
