package dev.tylerbravin.wordle.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Plain in-memory {@link EndlessBagStore} test double - no real Redis needed for unit tests. */
class InMemoryEndlessBagStore implements EndlessBagStore {

    private final Map<UUID, Bag> bags = new ConcurrentHashMap<>();

    @Override
    public void create(UUID playerId, long seed) {
        bags.put(playerId, new Bag(seed, 0));
    }

    @Override
    public Optional<Bag> find(UUID playerId) {
        return Optional.ofNullable(bags.get(playerId));
    }

    @Override
    public long incrementDealt(UUID playerId) {
        return bags.computeIfPresent(playerId, (id, bag) -> new Bag(bag.seed(), bag.dealt() + 1)).dealt();
    }
}
