package dimblend.experience.compat.simurail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Static contract for batch 1207 item 16 (ender brake: unattended-latch trigger + true global
 * non-attenuated playback + mono asset).
 *
 * <p>Why a source contract instead of an integration test: the pieces involved cannot be
 * exercised head-lessly — {@code brakeSoundGroups} needs a live Sable/Aeronautics world, the
 * client instance needs {@code Minecraft.getInstance()}, and the volume mixin only applies inside
 * a running client. Every assertion here is a fact that has bitten us or that the fix would
 * silently regress (a duplicated 2.60 constant, a classloading reference back into
 * {@code dimblend.api}, a {@code LINEAR} instance, a stereo asset).</p>
 */
class GlobalTrainSoundContractTest {

    @Test
    void enderVolumeHasASingleSourceOfTruth() throws IOException {
        assertEquals(2.60F, GlobalTrainSoundSender.ENDER_VOLUME,
                "the ender brake announcement volume is a fixed, documented constant");

        String sender = read("src/main/java/dimblend/experience/compat/simurail/GlobalTrainSoundSender.java");
        assertTrue(sender.contains("public static final float ENDER_VOLUME = 2.60F"),
                "GlobalTrainSoundSender owns the literal; nothing else may re-declare 2.60");

        String service = read("src/main/java/dimblend/experience/compat/simurail/TrainBrakeServiceImpl.java");
        assertTrue(service.contains("public static final float ENDER_VOLUME = GlobalTrainSoundSender.ENDER_VOLUME"),
                "the service constant (which the client volume mixin inlines) must alias the api-free sender "
                        + "constant, never duplicate the literal");
        assertTrue(service.contains("+12.04 dB"),
                "the 4× ratio over the old 0.65 is +12.04 dB; the javadoc must state both numbers with "
                        + "their own reference instead of conflating them");
        assertTrue(service.contains("+8.30 dB"),
                "the gain over 1.0 is +8.30 dB");
    }

    @Test
    void bothLatchPathsFireTheAnnouncementWithoutTouchingTheDimblendApiService() throws IOException {
        String deadman = read("src/main/java/dimblend/experience/compat/simurail/TrainDeadmanBrake.java");
        assertFalse(deadman.contains("TrainBrakeServiceImpl."),
                "TrainDeadmanBrake also loads when the core dimblend mod is absent; a direct reference "
                        + "to the dimblend.api-implementing service would be a NoClassDefFoundError");
        assertEquals(2, countOccurrences(deadman, "GlobalTrainSoundSender.playEnderBrake(level)"),
                "exactly two rising edges may announce: the Dragon Chase latchConsist and the "
                        + "unattended 8 s deadman latch in onLevelTick");

        String sender = read("src/main/java/dimblend/experience/compat/simurail/GlobalTrainSoundSender.java");
        assertFalse(sender.contains("import dimblend.api."),
                "the sender must stay loadable without the core mod");
        assertFalse(sender.contains("import net.minecraft.client."),
                "dedicated servers must be able to class-load the sender");
        assertTrue(sender.contains("GlobalTrainSoundPayload"),
                "the announcement travels through the non-attenuated payload, not ClientboundSoundPacket");
    }

    @Test
    void localBrakeSoundSuppressionUsesTheUnionLatchTable() throws IOException {
        String deadman = read("src/main/java/dimblend/experience/compat/simurail/TrainDeadmanBrake.java");
        assertTrue(deadman.contains("Set<UUID> latchedHere = latchedCarriages(dim);"),
                "one snapshot of the shared LATCHED table per level tick");
        assertTrue(deadman.contains("TrainDeadmanMath.consistLatched(latchedHere, consist.carriageIds())"),
                "a consist is suppressed when any carriage is latched — the shared table unions the "
                        + "unattended and ender causes, so both are covered");

        String state = read("src/main/java/dimblend/experience/compat/simurail/TrainBrakeSoundState.java");
        assertFalse(state.contains("enderLatched"),
                "the flag is 'latched' now that the unattended latch suppresses the local sound too");
        assertTrue(state.contains("!group.latched()"), "a latched consist never starts the local hiss");
        assertTrue(state.contains("group.latched() || speed < STOP_SPEED"),
                "and a running local hiss is stopped when the latch arrives");
    }

    @Test
    void theGlobalClientInstanceIsNonAttenuatedAndListenerRelative() throws IOException {
        String client = read("src/main/java/dimblend/experience/client/TrainBrakeSoundClient.java");
        assertTrue(client.contains("public static void playGlobal(GlobalTrainSoundPayload payload)"),
                "DimBlendClient installs TrainDeadmanNetwork.GLOBAL_SOUND_RECEIVER with this method reference");
        assertTrue(client.contains("SoundInstance.Attenuation.NONE"),
                "Attenuation.NONE makes vanilla SoundEngine call Channel#disableAttenuation()");
        assertTrue(client.contains("0.0D, 0.0D, 0.0D, true"),
                "relative = true at the origin pins the source to the listener's ear: no distance, no panning");
        assertTrue(client.contains("SoundSource.BLOCKS"),
                "same category the sounds.json entry declares, so the blocks slider still applies");
        assertTrue(client.contains("payload.volume()"),
                "the server's 2.60 must reach the instance unchanged");
    }

    @Test
    void theVolumeAndChannelMixinsStillMatchTheGlobalInstance() throws IOException {
        String volumeMixin = read(
                "src/main/java/dimblend/experience/mixin/client/TrainBrakeSoundEngineVolumeMixin.java");
        assertTrue(volumeMixin.contains("ModSounds.ENDER_BRAKE"),
                "the bypass keys on the registered ender_brake event");
        assertTrue(volumeMixin.contains("sound.getLocation()"),
                "the predicate compares SoundInstance#getLocation(); a plain SimpleSoundInstance "
                        + "carrying that id therefore matches, no dedicated instance class needed");
        assertFalse(volumeMixin.contains("instanceof"),
                "an instanceof gate would silently skip the global SimpleSoundInstance and clamp 2.60 to 1.0");

        String channelGainMixin = read("src/main/java/dimblend/experience/mixin/client/TrainHornChannelGainMixin.java");
        assertTrue(channelGainMixin.contains("AL_MAX_GAIN"),
                "OpenAL's own gain cap has to be raised or 2.60 is truncated at the channel level");
        assertTrue(channelGainMixin.contains("volume > 1.0F"),
                "the raise is volume-driven, so it also covers the ender brake's 2.60");
    }

    @Test
    void trainBreakEnderAssetIsMonoAndStillFiveSeconds() throws IOException {
        String resource = "src/main/resources/assets/dimblend_experience/sounds/train_break_ender.ogg";
        Path ogg = moduleRoot().resolve(resource);
        assertTrue(Files.exists(ogg), "missing sound asset: " + ogg);
        assertTrue(Files.size(ogg) > 8L * 1024L, "a five-second Vorbis file is far bigger than this: " + Files.size(ogg));

        byte[] data = Files.readAllBytes(ogg);
        int id = indexOf(data, new byte[] {0x01, 'v', 'o', 'r', 'b', 'i', 's'});
        assertTrue(id >= 0, "no Vorbis identification header found in " + resource);

        // Identification packet: 0x01 "vorbis" | version(4) | channels(1) | sampleRate(4, LE) | ...
        int channels = data[id + 11] & 0xFF;
        int sampleRate = littleEndianInt(data, id + 12);
        assertEquals(1, channels,
                "batch 1207 downmixed this to mono: OpenAL spatialises a stereo source differently on "
                        + "the positional path and it masked the loudness/attenuation fixes");
        assertEquals(44100, sampleRate, "keep the delivered 44.1 kHz rate");

        double durationSeconds = lastGranule(data) / (double) sampleRate;
        assertTrue(durationSeconds > 4.9D && durationSeconds < 5.12D,
                "the one-shot must still be the delivered 5.011 s take, was " + durationSeconds);
    }

    @Test
    void thePayloadTypeIsNamespacedUnderTheMod() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "global_train_sound"),
                GlobalTrainSoundPayload.TYPE.id());
        assertTrue(GlobalTrainSoundPayload.MAX_VOLUME >= GlobalTrainSoundSender.ENDER_VOLUME,
                "2.60 must fit inside the payload's own bound");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static int littleEndianInt(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    /**
     * The last non-negative granule position of the stream, i.e. the decoded sample count.
     * Ogg page header: "OggS" | version(1) | headerType(1) | granule(8 LE) | serial(4) | seq(4) | crc(4) |
     * pageSegments(1) | segment table(pageSegments).
     */
    private static long lastGranule(byte[] data) {
        long last = -1L;
        int i = 0;
        while (i + 27 <= data.length) {
            if (data[i] != 'O' || data[i + 1] != 'g' || data[i + 2] != 'g' || data[i + 3] != 'S') {
                i++;
                continue;
            }
            long granule = 0L;
            for (int b = 0; b < 8; b++) {
                granule |= ((long) (data[i + 6 + b] & 0xFF)) << (8 * b);
            }
            if (granule >= 0L) {
                last = granule;
            }
            int pageSegments = data[i + 26] & 0xFF;
            int bodyLength = 0;
            for (int s = 0; s < pageSegments; s++) {
                bodyLength += data[i + 27 + s] & 0xFF;
            }
            i += 27 + pageSegments + bodyLength;
        }
        return Math.max(last, 0L);
    }

    private static String read(String moduleRelativePath) throws IOException {
        Path path = moduleRoot().resolve(moduleRelativePath);
        assertTrue(Files.exists(path), "missing source: " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.isDirectory(cwd.resolve("src/main/java/dimblend/experience"))) {
            return cwd;
        }
        Path nested = cwd.resolve("dimblend-experience");
        assertTrue(Files.isDirectory(nested.resolve("src/main/java/dimblend/experience")),
                "could not locate the dimblend-experience module from " + cwd);
        return nested;
    }
}
