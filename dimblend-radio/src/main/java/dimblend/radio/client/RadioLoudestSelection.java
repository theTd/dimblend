package dimblend.radio.client;

import java.util.Collection;
import java.util.Objects;

/** Selects one received signal, with a small margin before displacing the current station. */
final class RadioLoudestSelection {
    private static final double HYSTERESIS_RATIO = 0.05;
    private static final double HYSTERESIS_ABS = 0.01;

    record Candidate<K>(K key, double receivedVolume, double distance, long posLong) {
    }

    static double receivedVolume(int volumePercent, double distance, double range) {
        if (volumePercent <= 0 || !Double.isFinite(distance) || !Double.isFinite(range)
                || range <= 0.0 || distance >= range) {
            return 0.0;
        }
        return (volumePercent / 100.0) * (1.0 - Math.max(0.0, distance) / range);
    }

    static <K> K select(Collection<Candidate<K>> candidates, K previousWinner) {
        Candidate<K> loudest = null;
        Candidate<K> previous = null;
        for (Candidate<K> candidate : candidates) {
            double volume = candidate.receivedVolume();
            if (!Double.isFinite(volume) || volume <= 0.0) {
                continue;
            }
            if (loudest == null || ranksAhead(candidate, loudest)) {
                loudest = candidate;
            }
            if (previousWinner != null && Objects.equals(candidate.key(), previousWinner)) {
                previous = candidate;
            }
        }
        if (loudest == null) {
            return null;
        }
        if (previous != null
                && loudest.receivedVolume() <= previous.receivedVolume() * (1.0 + HYSTERESIS_RATIO) + HYSTERESIS_ABS) {
            return previous.key();
        }
        return loudest.key();
    }

    private static boolean ranksAhead(Candidate<?> candidate, Candidate<?> other) {
        int volume = Double.compare(candidate.receivedVolume(), other.receivedVolume());
        if (volume != 0) {
            return volume > 0;
        }
        int distance = Double.compare(candidate.distance(), other.distance());
        return distance < 0 || (distance == 0 && candidate.posLong() < other.posLong());
    }

    private RadioLoudestSelection() {
    }
}
