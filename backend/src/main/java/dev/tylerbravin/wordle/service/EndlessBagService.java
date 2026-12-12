package dev.tylerbravin.wordle.service;

import dev.tylerbravin.wordle.exception.PlayerNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Backs Endless mode with a classic "shuffle bag": each player gets their own
 * random order of every answer word. Words are dealt out one at a time
 * via {@link #nextWord(UUID)} and never repeat until the bag empties, at which
 * point it is reshuffled and refilled from the full pool - so across a long
 * Endless session a player sees every word before any word repeats, but the
 * order itself is unpredictable.
 * <p>
 * Only a random seed and a count of words dealt are persisted, via
 * {@link EndlessBagStore}; the order is rebuilt from them each time. (So changing
 * the answer list reorders everyone's current cycle.) They're keyed by a per-player
 * {@code playerId} the client persists (e.g. in localStorage) so the bag survives
 * across individual Endless rounds and backend restarts.
 */
@Service
public class EndlessBagService {

    /** Snapshot returned after dealing a word: the word itself plus bag progress. */
    public record DealtWord(String word, int position, int totalWords) {
    }

    private final List<String> answerPool;
    private final EndlessBagStore bagStore;

    public EndlessBagService(WordService wordService, EndlessBagStore bagStore) {
        this.answerPool = wordService.answerPool();
        this.bagStore = bagStore;
    }

    /**
     * Creates a brand new shuffle bag for a new Endless player.
     *
     * @return the freshly generated playerId the client should hold onto to resume this bag
     */
    public UUID createPlayer() {
        UUID playerId = UUID.randomUUID();
        bagStore.create(playerId, ThreadLocalRandom.current().nextLong());
        return playerId;
    }

    /**
     * @param playerId candidate id from the client
     * @return true if a bag exists for this id (i.e. it's safe to deal from)
     */
    public boolean hasPlayer(UUID playerId) {
        return bagStore.find(playerId).isPresent();
    }

    /**
     * Deals the next word from a player's bag, transparently reshuffling a fresh
     * bag if the current one has been fully dealt.
     *
     * @param playerId id of an existing bag, from {@link #createPlayer()}
     * @return the dealt word plus how far through the current cycle this player is
     * @throws PlayerNotFoundException if no bag exists for this id
     */
    public DealtWord nextWord(UUID playerId) {
        long seed = bagStore.find(playerId).orElseThrow(() -> new PlayerNotFoundException(playerId)).seed();
        long index = bagStore.incrementDealt(playerId) - 1;

        int totalWords = answerPool.size();
        int indexInCycle = (int) (index % totalWords);
        String word = shuffled(seed + index / totalWords).get(indexInCycle);
        return new DealtWord(word, indexInCycle + 1, totalWords);
    }

    /**
     * @param playerId id of an existing bag
     * @return how many words remain undealt in the current cycle, or the full pool
     *         size if the bag doesn't exist yet
     */
    public int wordsRemaining(UUID playerId) {
        int totalWords = answerPool.size();
        long dealt = bagStore.find(playerId).map(EndlessBagStore.Bag::dealt).orElse(0L);
        return dealt == 0 ? totalWords : totalWords - 1 - (int) ((dealt - 1) % totalWords);
    }

    public int totalWords() {
        return answerPool.size();
    }

    private List<String> shuffled(long seed) {
        List<String> words = new ArrayList<>(answerPool);
        // Not java.util.Random: its sequences are too alike for neighbouring seeds,
        // which is what consecutive cycles use.
        Collections.shuffle(words, new SplittableRandom(seed));
        return words;
    }
}
