package dev.tylerbravin.wordle.service;

import dev.tylerbravin.wordle.config.GameProperties;
import dev.tylerbravin.wordle.dto.EndlessSessionResponse;
import dev.tylerbravin.wordle.dto.GameMode;
import dev.tylerbravin.wordle.dto.GameStateResponse;
import dev.tylerbravin.wordle.exception.CustomPuzzleNotFoundException;
import dev.tylerbravin.wordle.exception.GameNotFoundException;
import dev.tylerbravin.wordle.exception.GuessConflictException;
import dev.tylerbravin.wordle.exception.HardModeChangeNotAllowedException;
import dev.tylerbravin.wordle.exception.HardModeViolationException;
import dev.tylerbravin.wordle.exception.WordNotInDictionaryException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GameServiceTest {

    private final GameProperties properties = new GameProperties(
            6, 5, LocalDate.of(2024, 1, 1), 20240101L, "https://example.invalid", "https://fallback.invalid",
            Duration.ofDays(2), Duration.ofDays(30));
    private final WordService wordService = new WordService(properties);
    private final EndlessBagService endlessBagService = new EndlessBagService(wordService, new InMemoryEndlessBagStore());
    private final InMemoryCustomPuzzleStore customPuzzleStore = new InMemoryCustomPuzzleStore();

    // Anchored to a fixed instant rather than the real system clock, so these
    // tests are reproducible regardless of when they actually run - and, for
    // the day-boundary test below, so "a day passing" can be simulated by
    // just advancing this clock instead of needing to wait for real time to pass.
    private final MutableClock clock = new MutableClock(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC);
    private final GameService gameService = new GameService(
            wordService, endlessBagService, new GuessEvaluator(), properties, clock,
            new InMemoryGameSessionStore(), customPuzzleStore, new HardModeValidator());

    @Test
    void dailyGameReportsAFutureUtcMidnightAsTheNextReset() {
        GameStateResponse response = gameService.startDailyGame(false);

        assertThat(response.mode()).isEqualTo(GameMode.DAILY);
        assertThat(response.nextDailyResetAt()).isNotNull();
        assertThat(response.nextDailyResetAt()).isAfter(clock.instant());
        // Should never be more than 24h out, since it's always "the next" midnight.
        assertThat(Duration.between(clock.instant(), response.nextDailyResetAt()))
                .isLessThanOrEqualTo(Duration.ofHours(24));
    }

    @Test
    void dailyResetTimestampIsExactlyAUtcMidnight() {
        GameStateResponse response = gameService.startDailyGame(false);

        var utcDateTime = response.nextDailyResetAt().atZone(ZoneOffset.UTC);
        assertThat(utcDateTime.getHour()).isZero();
        assertThat(utcDateTime.getMinute()).isZero();
        assertThat(utcDateTime.getSecond()).isZero();
    }

    @Test
    void resendingARecordedGuessDoesNotCostAnotherTurn() {
        UUID gameId = gameService.startEndlessGame(null, false).game().gameId();

        gameService.submitGuess(gameId, "fuzzy", 1);
        GameStateResponse resent = gameService.submitGuess(gameId, "fuzzy", 1);
        assertThat(resent.guesses()).hasSize(1);

        // Deliberately repeating a word is still a real guess, as in the original game.
        assertThat(gameService.submitGuess(gameId, "fuzzy", 2).guesses()).hasSize(2);
    }

    @Test
    void aDifferentGuessForATurnAlreadyTakenIsRejected() {
        UUID gameId = gameService.startEndlessGame(null, false).game().gameId();
        gameService.submitGuess(gameId, "fuzzy", 1);

        assertThatThrownBy(() -> gameService.submitGuess(gameId, "jazzy", 1))
                .isInstanceOf(GuessConflictException.class);
        assertThat(gameService.getGame(gameId).guesses()).hasSize(1);
    }

    @Test
    void aGuessScoredAgainstAnOutdatedSessionIsRejected() {
        GameSession session = GameSession.start(UUID.randomUUID(), GameMode.ENDLESS, 1, "crane", 6, false);
        GameSessionStore store = new InMemoryGameSessionStore() {
            @Override
            public Optional<GameSession> find(UUID gameId) {
                return Optional.of(session); // every request reads the session before any guess is saved
            }
        };
        store.save(session);
        GameService racing = new GameService(wordService, endlessBagService, new GuessEvaluator(), properties, clock,
                store, customPuzzleStore, new HardModeValidator());

        racing.submitGuess(session.id(), "fuzzy", null);
        assertThatThrownBy(() -> racing.submitGuess(session.id(), "jazzy", null))
                .isInstanceOf(GuessConflictException.class);
    }

    @Test
    void endlessGameHasNoNextDailyReset() {
        EndlessSessionResponse response = gameService.startEndlessGame(null, false);

        assertThat(response.game().mode()).isEqualTo(GameMode.ENDLESS);
        assertThat(response.game().nextDailyResetAt()).isNull();
    }

    @Test
    void getGameRecomputesTheResetTimestampRatherThanFreezingItAtCreation() {
        GameStateResponse started = gameService.startDailyGame(false);
        GameStateResponse fetched = gameService.getGame(started.gameId());

        // Not asserting exact equality of the instant (both calls happen close
        // together in a fast test), just that it's still a sane future UTC midnight -
        // the point is toResponse() computes this fresh every call, not once at
        // session creation, so it stays accurate no matter when you check.
        assertThat(fetched.nextDailyResetAt()).isNotNull();
        assertThat(fetched.nextDailyResetAt()).isAfter(clock.instant());
    }

    @Test
    void resumingADailyGameOnTheSameDayReturnsItNormally() {
        GameStateResponse started = gameService.startDailyGame(false);

        GameStateResponse resumed = gameService.getGame(started.gameId());

        assertThat(resumed.gameId()).isEqualTo(started.gameId());
        assertThat(resumed.roundNumber()).isEqualTo(started.roundNumber());
    }

    @Test
    void resumingADailyGameAfterMidnightIsTreatedAsNotFound() {
        // This is the actual bug report this test exists to catch: a browser
        // that still has yesterday's gameId cached should NOT keep resuming
        // yesterday's word forever just because nothing else prompted a fresh
        // session - see GameService.getGame's Javadoc for the reasoning.
        GameStateResponse startedYesterday = gameService.startDailyGame(false);

        clock.advanceTo(clock.instant().plus(Duration.ofDays(1)));

        assertThatThrownBy(() -> gameService.getGame(startedYesterday.gameId()))
                .isInstanceOf(GameNotFoundException.class);
    }

    @Test
    void resumingAnEndlessGameAcrossMidnightStillWorks() {
        // Endless has no "belongs to a specific day" concept, unlike Daily -
        // an in-progress round should survive a day boundary just fine.
        EndlessSessionResponse started = gameService.startEndlessGame(null, false);

        clock.advanceTo(clock.instant().plus(Duration.ofDays(1)));

        GameStateResponse resumed = gameService.getGame(started.game().gameId());
        assertThat(resumed.gameId()).isEqualTo(started.game().gameId());
    }

    @Test
    void startCustomGameUsesThePuzzlesWordAndMaxGuesses() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(puzzleId, "quartz", 4, clock.instant(), clock.instant().plus(Duration.ofHours(24)), false));

        GameStateResponse response = gameService.startCustomGame(puzzleId);

        assertThat(response.mode()).isEqualTo(GameMode.CUSTOM);
        assertThat(response.wordLength()).isEqualTo("quartz".length());
        assertThat(response.maxGuesses()).isEqualTo(4);
    }

    @Test
    void startingACustomGameForAnUnknownPuzzleThrows() {
        assertThatThrownBy(() -> gameService.startCustomGame(UUID.randomUUID()))
                .isInstanceOf(CustomPuzzleNotFoundException.class);
    }

    @Test
    void submitGuessAcceptsWordsFromTheBroaderCustomDictionaryEvenIfNotInTheCuratedList() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(puzzleId, "quartz", 6, clock.instant(), clock.instant().plus(Duration.ofHours(24)), false));
        GameStateResponse started = gameService.startCustomGame(puzzleId);

        // "batter" is a real word but not 5 letters, so it isn't in the curated
        // Daily/Endless dictionary - Custom mode checks a much broader list instead.
        GameStateResponse response = gameService.submitGuess(started.gameId(), "batter", null);

        assertThat(response.guesses()).hasSize(1);
    }

    @Test
    void submitGuessRejectsGibberishForCustomGames() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(puzzleId, "quartz", 6, clock.instant(), clock.instant().plus(Duration.ofHours(24)), false));
        GameStateResponse started = gameService.startCustomGame(puzzleId);

        assertThatThrownBy(() -> gameService.submitGuess(started.gameId(), "zzqxxz", null))
                .isInstanceOf(WordNotInDictionaryException.class);
    }

    @Test
    void submitGuessAlwaysAcceptsTheCustomPuzzlesOwnAnswerEvenIfSomehowNotInTheBundledDictionary() {
        UUID puzzleId = UUID.randomUUID();
        // A word the dictionary API (used at creation time) might recognize but
        // the bundled static list doesn't - simulated here since we can't force
        // that mismatch through a real word. The guarantee under test is that the
        // exact-answer bypass in submitGuess doesn't depend on dictionary membership.
        customPuzzleStore.save(new CustomPuzzle(puzzleId, "zzqxxz", 6, clock.instant(), clock.instant().plus(Duration.ofHours(24)), false));
        GameStateResponse started = gameService.startCustomGame(puzzleId);

        GameStateResponse response = gameService.submitGuess(started.gameId(), "zzqxxz", null);

        assertThat(response.status().name()).isEqualTo("WON");
    }

    @Test
    void submittingTheCorrectGuessWinsACustomGameOfAnyLength() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(puzzleId, "sky", 3, clock.instant(), clock.instant().plus(Duration.ofHours(24)), false));
        GameStateResponse started = gameService.startCustomGame(puzzleId);

        GameStateResponse response = gameService.submitGuess(started.gameId(), "sky", null);

        assertThat(response.status().name()).isEqualTo("WON");
        assertThat(response.answer()).isEqualTo("sky");
    }

    @Test
    void submitGuessStillRejectsNonDictionaryWordsForDailyGames() {
        GameStateResponse started = gameService.startDailyGame(false);

        assertThatThrownBy(() -> gameService.submitGuess(started.gameId(), "zzzzz", null))
                .isInstanceOf(WordNotInDictionaryException.class);
    }

    @Test
    void submitGuessRejectsAHardModeViolationAndDoesNotRecordIt() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(
                puzzleId, "crane", 6, clock.instant(), clock.instant().plus(Duration.ofHours(24)), true));
        GameStateResponse started = gameService.startCustomGame(puzzleId);
        assertThat(started.hardMode()).isTrue();

        // "board" vs "crane" reveals position 3 ('a', 1-indexed) CORRECT and 'r' PRESENT
        // (crane has an r, just not at board's position).
        gameService.submitGuess(started.gameId(), "board", null);

        // "moist" keeps neither constraint - no 'a' in position 3, no 'r' at all.
        assertThatThrownBy(() -> gameService.submitGuess(started.gameId(), "moist", null))
                .isInstanceOf(HardModeViolationException.class);

        // The rejected guess must not have been recorded or counted against maxGuesses.
        GameStateResponse afterViolation = gameService.getGame(started.gameId());
        assertThat(afterViolation.guesses()).hasSize(1);
    }

    @Test
    void submitGuessAcceptsACompliantGuessInHardMode() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(
                puzzleId, "crane", 6, clock.instant(), clock.instant().plus(Duration.ofHours(24)), true));
        GameStateResponse started = gameService.startCustomGame(puzzleId);

        gameService.submitGuess(started.gameId(), "board", null); // locks position 3 = 'a', requires an 'r'

        // "crane" keeps 'a' in position 3 and contains 'r' - fully compliant, and also the answer.
        GameStateResponse response = gameService.submitGuess(started.gameId(), "crane", null);

        assertThat(response.guesses()).hasSize(2);
        assertThat(response.status().name()).isEqualTo("WON");
    }

    @Test
    void setHardModeAppliesLiveToASessionWithNoGuessesYet() {
        GameStateResponse started = gameService.startDailyGame(false);
        assertThat(started.hardMode()).isFalse();

        GameStateResponse updated = gameService.setHardMode(started.gameId(), true);

        assertThat(updated.hardMode()).isTrue();
        assertThat(gameService.getGame(started.gameId()).hardMode()).isTrue();
    }

    @Test
    void setHardModeThrowsOnceAGuessHasBeenMade() {
        GameStateResponse started = gameService.startEndlessGame(null, false).game();
        gameService.submitGuess(started.gameId(), "crane", null);

        assertThatThrownBy(() -> gameService.setHardMode(started.gameId(), true))
                .isInstanceOf(HardModeChangeNotAllowedException.class);

        // The attempted change must not have taken effect.
        assertThat(gameService.getGame(started.gameId()).hardMode()).isFalse();
    }

    @Test
    void setHardModeThrowsForCustomSessionsSinceTheCreatorAlreadyChoseIt() {
        UUID puzzleId = UUID.randomUUID();
        customPuzzleStore.save(new CustomPuzzle(puzzleId, "quartz", 6, clock.instant(), clock.instant().plus(Duration.ofHours(24)), false));
        GameStateResponse started = gameService.startCustomGame(puzzleId);

        assertThatThrownBy(() -> gameService.setHardMode(started.gameId(), true))
                .isInstanceOf(HardModeChangeNotAllowedException.class);
    }

    /** A Clock whose current instant can be advanced mid-test, to simulate day boundaries passing. */
    private static final class MutableClock extends Clock {
        private Instant now;
        private final ZoneId zone;

        MutableClock(Instant now, ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        void advanceTo(Instant next) {
            this.now = next;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
