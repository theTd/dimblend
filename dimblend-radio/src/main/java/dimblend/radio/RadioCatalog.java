package dimblend.radio;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dimblend.radio.audio.TrackDuration;
import net.minecraft.Util;
import net.minecraft.util.RandomSource;
import net.neoforged.fml.loading.FMLPaths;

/**
 * 服务端曲库：站台 →（hash → 时长秒）。只记元数据，不存音频。
 *
 * <p>服务端扫描音频文件并确定时长。集成服主机或无本地音频的服务器管理员可以补充曲库。</p>
 */
public final class RadioCatalog {
    private static final String EMPTY_TRACK = "empty";
    private static final Map<Integer, Map<String, Double>> LENGTHS = new HashMap<>();
    private static final Map<Integer, Map<String, Double>> LOCAL_LENGTHS = new HashMap<>();
    private static Map<Integer, Map<String, Double>> helloLengths = Map.of();
    /** 已记过 180s 兜底日志的 station:hash（只记一次，防轮询刷屏）。 */
    private static final java.util.Set<String> FALLBACK_LOGGED = new HashSet<>();
    private static boolean serverScanned;
    private static boolean hasLocalAudio;
    private static long scanGeneration;

    public synchronized static long lengthTicks(int station, String hash) {
        Double seconds = null;
        Map<String, Double> stationMap = LENGTHS.get(station);
        if (stationMap != null) {
            seconds = stationMap.get(hash);
        }
        if (seconds == null || seconds <= 0) {
            // 兜底 180s 是“曲终后很久不切歌”的头号嫌疑：每个 station:hash 记一次
            if (FALLBACK_LOGGED.add(station + ":" + hash)) {
                DimBlendRadio.LOGGER.warn(
                        "[radio] track length unknown, fallback 180s: station={} hash={} scanned={}",
                        station, shortHash(hash), seconds != null);
            }
            seconds = 180.0;
        }
        return (long) Math.ceil(seconds * 20.0);
    }

    public synchronized static boolean isKnown(int station, String hash) {
        if (hash == null || hash.isEmpty()) {
            return false;
        }
        Map<String, Double> stationMap = LENGTHS.get(station);
        return stationMap != null && stationMap.containsKey(hash);
    }

    public synchronized static boolean hasTracks(int station) {
        Map<String, Double> stationMap = LENGTHS.get(station);
        return stationMap != null && !stationMap.isEmpty();
    }

    /** Refreshes placeholder or removed tracks after an authorized catalog change. */
    public synchronized static boolean needsTrackRefresh(int station, String hash) {
        return hasTracks(station) ? !isKnown(station, hash) : !EMPTY_TRACK.equals(hash);
    }

    public synchronized static void acceptHello(Map<Integer, Map<String, Double>> stations,
            boolean dedicated, boolean owner, boolean operator) {
        boolean integratedHost = !dedicated && owner;
        if (!integratedHost && (!operator || !serverScanned || hasLocalAudio)) {
            return;
        }
        Map<Integer, Map<String, Double>> copy = new HashMap<>();
        stations.forEach((station, tracks) -> copy.put(station, Map.copyOf(tracks)));
        helloLengths = copy;
        rebuild();
    }

    private static void rebuild() {
        LENGTHS.clear();
        helloLengths.forEach((station, tracks) -> LENGTHS.put(station, new HashMap<>(tracks)));
        for (var entry : LOCAL_LENGTHS.entrySet()) {
            LENGTHS.computeIfAbsent(entry.getKey(), key -> new HashMap<>()).putAll(entry.getValue());
        }
    }

    /** 专用服启动扫描，集成服首次信号触发时也可同步兜底。 */
    public synchronized static void ensureServerScannedSync() {
        if (!serverScanned) {
            scanServerNow();
        }
    }

    public synchronized static void scanServerAsync() {
        long generation = scanGeneration;
        Util.ioPool().execute(() -> {
            synchronized (RadioCatalog.class) {
                if (generation == scanGeneration) {
                    ensureServerScannedSync();
                }
            }
        });
    }

    public synchronized static void reset() {
        scanGeneration++; // Invalidate scans queued before this shutdown.
        serverScanned = false;
        hasLocalAudio = false;
        LENGTHS.clear();
        LOCAL_LENGTHS.clear();
        helloLengths = Map.of();
        FALLBACK_LOGGED.clear();
    }

    private static void scanServerNow() {
        scanServerNow(FMLPaths.GAMEDIR.get().resolve("dimblend_radio"));
    }

    static synchronized void scanServerNow(Path root) {
        try {
            Files.createDirectories(root);
            Map<Integer, Map<String, Double>> scanned = new HashMap<>();
            boolean foundAudio = false;
            for (int station = 1; station <= 14; station++) {
                Path dir = root.resolve(String.valueOf(station));
                Files.createDirectories(dir);
                Map<String, Double> map = new HashMap<>();
                try (var stream = Files.list(dir)) {
                    for (Path file : stream.filter(Files::isRegularFile).sorted().toList()) {
                        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (!(name.endsWith(".ogg") || name.endsWith(".mp3")
                                || name.endsWith(".flac") || name.endsWith(".wav"))) {
                            continue;
                        }
                        foundAudio = true;
                        try {
                            byte[] bytes = Files.readAllBytes(file);
                            map.put(sha256(bytes), TrackDuration.seconds(file, bytes));
                        } catch (Exception e) {
                            DimBlendRadio.LOGGER.warn("[radio] server skip unreadable file {}", file, e);
                        }
                    }
                }
                scanned.put(station, map);
            }
            LOCAL_LENGTHS.clear();
            LOCAL_LENGTHS.putAll(scanned);
            hasLocalAudio = foundAudio;
            serverScanned = true;
            rebuild();
            int known = LENGTHS.values().stream().mapToInt(Map::size).sum();
            DimBlendRadio.LOGGER.info("[radio] server catalog: 14 stations, {} tracks", known);
        } catch (Exception e) {
            DimBlendRadio.LOGGER.warn("[radio] server scan failed", e);
        }
    }

    public synchronized static String pickNext(int station, String avoidHash, RandomSource random) {
        Map<String, Double> stationMap = LENGTHS.get(station);
        if (stationMap == null || stationMap.isEmpty()) {
            return EMPTY_TRACK;
        }
        List<String> hashes = new ArrayList<>(stationMap.keySet());
        Collections.sort(hashes);
        if (hashes.size() == 1) {
            return hashes.get(0);
        }
        String pick = hashes.get(random.nextInt(hashes.size()));
        if (pick.equals(avoidHash)) {
            pick = hashes.get((hashes.indexOf(pick) + 1) % hashes.size());
        }
        return pick;
    }

    /** 包可见：RadioState.logSchedule 复用，跨端日志统一 8 位前缀。 */
    static String shortHash(String hash) {
        if (hash == null) {
            return "null";
        }
        return hash.substring(0, Math.min(8, hash.length()));
    }

    private static String sha256(byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(bytes));
    }

    private RadioCatalog() {
    }
}
