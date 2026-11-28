package dev.capsulearena.battle;

import java.util.*;

/** Current server 48C140 insertion order and 48C6AD rank consumer.
 * Sort comparisons are UNSIGNED; the later rank comparisons are SIGNED.
 * Preserve that distinction and stable occupied-seat ties, not a generic sort. */
public final class SourcePersonalRankRuntime {
    public record Score(int starsRaw, int killsRaw, int deathsRaw) {
        public Score credited(int stars) { return new Score(starsRaw + stars, killsRaw + 1, deathsRaw); }
        public Score died() { return new Score(starsRaw, killsRaw, deathsRaw + 1); }
    }
    public record Entry(UUID pilot, Score score) {}
    public record Placement(UUID pilot, Score score, int rank) {}
    public static List<Placement> rank(List<Entry> occupiedSeats) {
        if (occupiedSeats.size() > 12 || occupiedSeats.stream().anyMatch(e -> e == null || e.pilot == null || e.score == null)
                || occupiedSeats.stream().map(Entry::pilot).distinct().count() != occupiedSeats.size())
            throw new IllegalArgumentException("native occupied personal seats");
        var ordered = new ArrayList<Entry>();
        for (var candidate : occupiedSeats) {
            int index = ordered.size();
            while (index > 0 && before(candidate.score, ordered.get(index - 1).score)) index--;
            ordered.add(index, candidate);
        }
        var result = new ArrayList<Placement>(); int rank = 1;
        for (int i = 0; i < ordered.size(); i++) {
            var e = ordered.get(i);
            if (i > 0) {
                var previous = ordered.get(i - 1).score; var current = e.score;
                // Literal fall-through tests, not a rewritten unsigned/lexical comparator.
                if (previous.starsRaw > current.starsRaw || previous.killsRaw > current.killsRaw
                        || previous.deathsRaw < current.deathsRaw) rank++;
            }
            result.add(new Placement(e.pilot, e.score, rank));
        }
        return List.copyOf(result);
    }
    private static boolean before(Score candidate, Score previous) {
        int stars = Integer.compareUnsigned(candidate.starsRaw, previous.starsRaw);
        if (stars != 0) return stars > 0;
        int kills = Integer.compareUnsigned(candidate.killsRaw, previous.killsRaw);
        if (kills != 0) return kills > 0;
        return Integer.compareUnsigned(candidate.deathsRaw, previous.deathsRaw) < 0;
    }
    private SourcePersonalRankRuntime() {}
}
