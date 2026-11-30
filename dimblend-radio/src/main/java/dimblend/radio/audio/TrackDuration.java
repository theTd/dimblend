package dimblend.radio.audio;

import dimblend.radio.DimBlendRadio;
import java.nio.file.Path;
import java.util.Locale;

/** Shared server and client duration probes for the radio's supported audio formats. */
public final class TrackDuration {
    public static final double MAX_SECONDS = 86_400.0;
    private static final double FALLBACK_SECONDS = 180.0;

    public static double seconds(Path file, byte[] bytes) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        try {
            double seconds;
            if (name.endsWith(".mp3")) {
                seconds = Mp3Util.durationSeconds(bytes);
            } else if (name.endsWith(".flac")) {
                seconds = FlacHeader.durationSeconds(file);
            } else if (name.endsWith(".wav")) {
                seconds = WavHeader.durationSeconds(file);
            } else {
                seconds = OggHeader.durationSeconds(bytes);
            }
            return seconds >= 0 && seconds <= MAX_SECONDS ? seconds : FALLBACK_SECONDS;
        } catch (Exception e) {
            DimBlendRadio.LOGGER.warn("[radio] probe duration failed for {}", file, e);
            return FALLBACK_SECONDS;
        }
    }

    private TrackDuration() {
    }
}
