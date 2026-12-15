package dimblend.experience.compat.tacz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import dimblend.experience.compat.tacz.client.TaczGunshotVolume;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link TaczGunshotVolume} 纯逻辑单测：滑条插入位置、上下文嵌套/异常安全、
 * 实例标记、声音名判定、引擎回调登记与有效音量数学。
 */
public class TaczGunshotVolumeTest {

    @AfterEach
    void resetState() {
        TaczGunshotVolume.resetForTests();
    }

    // ------------------------------------------------------------------
    // insertAfterPlayers
    // ------------------------------------------------------------------

    @Test
    void insertAfterPlayersPlacesGunshotImmediatelyAfterPlayers() {
        OptionInstance<?>[] vanilla = vanillaOptions();
        OptionInstance<?> players = vanilla[6]; // 除 MASTER 后 PLAYERS 在第 6 位
        OptionInstance<?> gunshot = dummyOption();

        OptionInstance<?>[] result = TaczGunshotVolume.insertAfterPlayers(vanilla, players, gunshot);

        assertEquals(vanilla.length + 1, result.length);
        assertSame(players, result[6]);
        assertSame(gunshot, result[7]);
        assertSame(vanilla[7], result[8]);
        assertSame(vanilla[8], result[9]);
        for (int i = 0; i < 6; i++) {
            assertSame(vanilla[i], result[i]);
        }
        // 原数组保持不变
        assertEquals(9, vanilla.length);
        assertNotSame(gunshot, vanilla[7]);
    }

    @Test
    void insertAfterPlayersFallsBackToAppendWhenPlayersMissing() {
        OptionInstance<?>[] vanilla = vanillaOptions();
        OptionInstance<?> notPlayers = dummyOption();
        OptionInstance<?> gunshot = dummyOption();

        OptionInstance<?>[] result = TaczGunshotVolume.insertAfterPlayers(vanilla, notPlayers, gunshot);

        assertEquals(vanilla.length + 1, result.length);
        assertSame(gunshot, result[result.length - 1]);
        for (int i = 0; i < vanilla.length; i++) {
            assertSame(vanilla[i], result[i]);
        }
    }

    @Test
    void insertAfterPlayersDoesNotDuplicateExistingGunshot() {
        OptionInstance<?>[] vanilla = vanillaOptions();
        OptionInstance<?> players = vanilla[6];
        OptionInstance<?> gunshot = dummyOption();
        OptionInstance<?>[] once = TaczGunshotVolume.insertAfterPlayers(vanilla, players, gunshot);

        OptionInstance<?>[] twice = TaczGunshotVolume.insertAfterPlayers(once, players, gunshot);

        assertEquals(once.length, twice.length);
        assertSame(gunshot, twice[7]);
        assertNotSame(once, twice);
        int count = 0;
        for (OptionInstance<?> option : twice) {
            if (option == gunshot) {
                count++;
            }
        }
        assertEquals(1, count);
    }

    @Test
    void insertAfterPlayersHandlesNullPlayersFallbackSafely() {
        // 故意留 null 槽位：playersOption == null 时不能把数组里的 null 槽位误认成 PLAYERS
        OptionInstance<?>[] vanillaWithNulls = new OptionInstance<?>[9];
        OptionInstance<?> gunshot = dummyOption();

        OptionInstance<?>[] result = TaczGunshotVolume.insertAfterPlayers(vanillaWithNulls, null, gunshot);

        assertEquals(vanillaWithNulls.length + 1, result.length);
        assertSame(gunshot, result[result.length - 1]);
    }

    // ------------------------------------------------------------------
    // 上下文与标记
    // ------------------------------------------------------------------

    @Test
    void gunshotContextNestingAndExceptionalExit() {
        assertFalse(TaczGunshotVolume.isInGunshotContext());
        TaczGunshotVolume.enterGunshotContext();
        assertTrue(TaczGunshotVolume.isInGunshotContext());
        TaczGunshotVolume.enterGunshotContext();
        assertTrue(TaczGunshotVolume.isInGunshotContext());
        TaczGunshotVolume.exitGunshotContext();
        assertTrue(TaczGunshotVolume.isInGunshotContext());
        TaczGunshotVolume.exitGunshotContext();
        assertFalse(TaczGunshotVolume.isInGunshotContext());

        // 模拟 mixin 的 try/finally：内部抛异常，退出仍执行
        IllegalStateException thrown = null;
        TaczGunshotVolume.enterGunshotContext();
        try {
            throw new IllegalStateException("boom");
        } catch (IllegalStateException expected) {
            thrown = expected;
        } finally {
            TaczGunshotVolume.exitGunshotContext();
        }
        assertNotNull(thrown);
        assertFalse(TaczGunshotVolume.isInGunshotContext());

        // 多退一次不变成负数 / 不残留上下文
        TaczGunshotVolume.exitGunshotContext();
        assertFalse(TaczGunshotVolume.isInGunshotContext());
    }

    @Test
    void markGunshotIsIdentityScoped() {
        DummySound first = new DummySound();
        DummySound second = new DummySound();
        assertFalse(TaczGunshotVolume.isGunshot(first));
        assertFalse(TaczGunshotVolume.isGunshot(second));
        assertFalse(TaczGunshotVolume.isGunshot(null));

        TaczGunshotVolume.markGunshot(first);
        TaczGunshotVolume.markGunshot(null);

        assertTrue(TaczGunshotVolume.isGunshot(first));
        assertFalse(TaczGunshotVolume.isGunshot(second));
        assertFalse(TaczGunshotVolume.isGunshot(null));
    }

    @Test
    void isGunshotUnwrapsDelegateWrappers() {
        DummySound marked = new DummySound();
        DummySound unmarked = new DummySound();
        TaczGunshotVolume.markGunshot(marked);

        assertTrue(TaczGunshotVolume.isGunshot(marked));
        assertTrue(TaczGunshotVolume.isGunshot(new WrapperSound(marked)));
        assertTrue(TaczGunshotVolume.isGunshot(new WrapperSound(new WrapperSound(marked))));
        assertFalse(TaczGunshotVolume.isGunshot(unmarked));
        assertFalse(TaczGunshotVolume.isGunshot(new WrapperSound(unmarked)));
        assertFalse(TaczGunshotVolume.isGunshot(new WrapperSound(null)));
    }

    @Test
    void isGunshotHandlesDelegateCyclesAndDepthBound() {
        DummySound marked = new DummySound();
        TaczGunshotVolume.markGunshot(marked);

        WrapperSound selfCycle = new WrapperSound(null);
        selfCycle.instance = selfCycle;
        assertFalse(TaczGunshotVolume.isGunshot(selfCycle));

        WrapperSound first = new WrapperSound(null);
        WrapperSound second = new WrapperSound(first);
        first.instance = second;
        assertFalse(TaczGunshotVolume.isGunshot(first));

        // 4 跳内可解包到标记实例；超过上限安全停止（返回 false）
        SoundInstance withinBound = marked;
        for (int i = 0; i < 4; i++) {
            withinBound = new WrapperSound(withinBound);
        }
        assertTrue(TaczGunshotVolume.isGunshot(withinBound));

        SoundInstance beyondBound = withinBound;
        beyondBound = new WrapperSound(beyondBound);
        assertFalse(TaczGunshotVolume.isGunshot(beyondBound));

        // 第 4 跳只检查当前实例的标记，不再读取第 5 层包装的 instance 字段：
        // 4 层包装内的实例本身是包装器（其委托才是已标记实例），也必须在第 4 跳停住返回 false。
        WrapperSound fifthHopDelegate = new WrapperSound(marked);
        SoundInstance fourHopsBeforeDelegate = fifthHopDelegate;
        for (int i = 0; i < 4; i++) {
            fourHopsBeforeDelegate = new WrapperSound(fourHopsBeforeDelegate);
        }
        assertFalse(TaczGunshotVolume.isGunshot(fourHopsBeforeDelegate));
    }

    @Test
    void tickGateCategoryVolumeKeepsGunshotsOutOfZeroVolumeBranch() {
        assertEquals(1.0F, TaczGunshotVolume.tickGateCategoryVolume(true, 0.0F), 0.0F);
        assertEquals(1.0F, TaczGunshotVolume.tickGateCategoryVolume(true, 0.37F), 0.0F);
        assertEquals(1.0F, TaczGunshotVolume.tickGateCategoryVolume(true, Float.NaN), 0.0F);
        assertEquals(0.0F, TaczGunshotVolume.tickGateCategoryVolume(false, 0.0F), 0.0F);
        assertEquals(0.37F, TaczGunshotVolume.tickGateCategoryVolume(false, 0.37F), 0.0F);
    }

    @Test
    void activeSoundContextPushesAndRestores() {
        DummySound gunshot = new DummySound();
        DummySound other = new DummySound();
        TaczGunshotVolume.markGunshot(gunshot);

        assertFalse(TaczGunshotVolume.isActiveSoundGunshot());
        SoundInstance previous = TaczGunshotVolume.pushActiveSound(gunshot);
        assertNull(previous);
        assertTrue(TaczGunshotVolume.isActiveSoundGunshot());

        SoundInstance nestedPrevious = TaczGunshotVolume.pushActiveSound(other);
        assertSame(gunshot, nestedPrevious);
        assertFalse(TaczGunshotVolume.isActiveSoundGunshot());

        TaczGunshotVolume.restoreActiveSound(nestedPrevious);
        assertTrue(TaczGunshotVolume.isActiveSoundGunshot());

        TaczGunshotVolume.restoreActiveSound(null);
        assertFalse(TaczGunshotVolume.isActiveSoundGunshot());
    }

    @Test
    void gunshotSoundNameMatrix() {
        assertTrue(TaczGunshotVolume.isGunshotSoundName("shoot"));
        assertTrue(TaczGunshotVolume.isGunshotSoundName("shoot_3p"));
        assertTrue(TaczGunshotVolume.isGunshotSoundName("silence"));
        assertTrue(TaczGunshotVolume.isGunshotSoundName("silence_3p"));
        assertFalse(TaczGunshotVolume.isGunshotSoundName("reload_empty"));
        assertFalse(TaczGunshotVolume.isGunshotSoundName("dry_fire"));
        assertFalse(TaczGunshotVolume.isGunshotSoundName(null));
    }

    @Test
    void messageSoundNameReflectsTaCZGetter() {
        assertEquals("shoot_3p", TaczGunshotVolume.messageSoundName(new FakeShootMessage()));
        assertEquals("silence_3p", TaczGunshotVolume.messageSoundName(new FakeSilenceMessage()));
        assertEquals("reload_empty", TaczGunshotVolume.messageSoundName(new FakeReloadMessage()));
        assertNull(TaczGunshotVolume.messageSoundName(new Object()));
        assertNull(TaczGunshotVolume.messageSoundName(null));
    }

    @Test
    void refreshActiveGunshotChannelsDelegatesToRegisteredEngineAndHandlesAbsence() {
        AtomicInteger calls = new AtomicInteger();
        TaczGunshotVolume.ActiveChannels channels = calls::incrementAndGet;
        TaczGunshotVolume.setActiveChannels(channels);

        TaczGunshotVolume.refreshActiveGunshotChannels();
        TaczGunshotVolume.refreshActiveGunshotChannels();
        assertEquals(2, calls.get());

        TaczGunshotVolume.setActiveChannels(null);
        TaczGunshotVolume.refreshActiveGunshotChannels();
        assertEquals(2, calls.get());
    }

    @Test
    void gunshotVolumeReloadListenerFiresOnChangeAndDoesNotLeakAcrossResetForTests() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        LinkedTransmitterDebugSettings.setGunshotVolumeReloadListener(calls::incrementAndGet);

        // 缓存改成非默认值后触发重载：配置读回默认值 1.0，值变化应通知监听器
        LinkedTransmitterDebugSettings.setGunshotVolume(0.4D, false);
        LinkedTransmitterDebugSettings.reloaded(reloadEvent());
        assertEquals(1, calls.get());
        assertEquals(LinkedTransmitterDebugSettings.DEFAULT_GUNSHOT_VOLUME,
                LinkedTransmitterDebugSettings.gunshotVolume(), 0.0D);

        // 值未变化的重载不重复通知
        LinkedTransmitterDebugSettings.reloaded(reloadEvent());
        assertEquals(1, calls.get());

        // resetForTests 清除监听器，之后变化不再回调
        TaczGunshotVolume.resetForTests();
        LinkedTransmitterDebugSettings.setGunshotVolume(0.4D, false);
        LinkedTransmitterDebugSettings.reloaded(reloadEvent());
        assertEquals(1, calls.get());

        // setActiveChannels(null) 同样清除监听器
        LinkedTransmitterDebugSettings.setGunshotVolumeReloadListener(calls::incrementAndGet);
        TaczGunshotVolume.setActiveChannels(null);
        LinkedTransmitterDebugSettings.setGunshotVolume(0.4D, false);
        LinkedTransmitterDebugSettings.reloaded(reloadEvent());
        assertEquals(1, calls.get());
    }

    @Test
    void setActiveChannelsRegistersReloadListenerAndResetClearsIt() throws Exception {
        TaczGunshotVolume.setActiveChannels(() -> {
        });
        assertNotNull(gunshotVolumeReloadListener());

        TaczGunshotVolume.setActiveChannels(null);
        assertNull(gunshotVolumeReloadListener());

        TaczGunshotVolume.setActiveChannels(() -> {
        });
        assertNotNull(gunshotVolumeReloadListener());
        TaczGunshotVolume.resetForTests();
        assertNull(gunshotVolumeReloadListener());
    }

    private static Runnable gunshotVolumeReloadListener() throws Exception {
        Field field = LinkedTransmitterDebugSettings.class.getDeclaredField("gunshotVolumeReloadListener");
        field.setAccessible(true);
        return (Runnable) field.get(null);
    }

    private static ModConfigEvent.Reloading reloadEvent() throws Exception {
        Constructor<ModConfig> constructor = ModConfig.class.getDeclaredConstructor(
                ModConfig.Type.class, IConfigSpec.class, ModContainer.class, String.class, ReentrantLock.class);
        constructor.setAccessible(true);
        ModConfig config = constructor.newInstance(
                ModConfig.Type.CLIENT,
                LinkedTransmitterDebugSettings.SPEC,
                null,
                "dimblend_experience-client.toml",
                new ReentrantLock());
        return new ModConfigEvent.Reloading(config);
    }

    // ------------------------------------------------------------------
    // 有效音量数学
    // ------------------------------------------------------------------

    @Test
    void effectiveVolumeUsesGunshotSliderIndependentOfPlayers() {
        assertEquals(0.8F, TaczGunshotVolume.effectiveVolume(1.0F, true, 0.0F, 0.8D), 1e-6F);
        assertEquals(0.0F, TaczGunshotVolume.effectiveVolume(1.0F, true, 1.0F, 0.0D), 1e-6F);
        assertEquals(0.5F, TaczGunshotVolume.effectiveVolume(0.5F, true, 0.0F, 1.0D), 1e-6F);
        // 非枪声仍由 PLAYERS 滑条控制
        assertEquals(0.3F, TaczGunshotVolume.effectiveVolume(1.0F, false, 0.3F, 0.8D), 1e-6F);
        assertEquals(0.0F, TaczGunshotVolume.effectiveVolume(1.0F, false, 0.0F, 0.8D), 1e-6F);
    }

    @Test
    void effectiveVolumeClampsToUnitRange() {
        assertEquals(1.0F, TaczGunshotVolume.effectiveVolume(2.0F, true, 0.0F, 1.0D), 1e-6F);
        assertEquals(1.0F, TaczGunshotVolume.effectiveVolume(1.0F, true, 0.0F, 1.5D), 1e-6F);
        assertEquals(0.0F, TaczGunshotVolume.effectiveVolume(1.0F, true, 0.0F, -0.5D), 1e-6F);
        assertEquals(0.0F, TaczGunshotVolume.effectiveVolume(-1.0F, true, 0.0F, 1.0D), 1e-6F);
        assertEquals(1.0F, TaczGunshotVolume.effectiveVolume(1.0F, false, 2.0F, 0.0D), 1e-6F);
    }

    @Test
    void effectiveCategoryVolumeAndClampVolumeAgree() {
        assertEquals(0.8F, TaczGunshotVolume.effectiveCategoryVolume(true, 0.0F, 0.8D), 1e-6F);
        assertEquals(0.0F, TaczGunshotVolume.effectiveCategoryVolume(true, 1.0F, 0.0D), 1e-6F);
        assertEquals(0.6F, TaczGunshotVolume.effectiveCategoryVolume(false, 0.6F, 0.0D), 1e-6F);

        assertEquals(0.0D, TaczGunshotVolume.clampVolume(-1.0D), 0.0D);
        assertEquals(1.0D, TaczGunshotVolume.clampVolume(2.0D), 0.0D);
        assertEquals(0.25D, TaczGunshotVolume.clampVolume(0.25D), 0.0D);
        assertEquals(TaczGunshotVolume.DEFAULT_VOLUME, TaczGunshotVolume.clampVolume(Double.NaN), 0.0D);
        assertEquals(1.0F, TaczGunshotVolume.effectiveCategoryVolume(true, 0.0F, Double.POSITIVE_INFINITY), 1e-6F);
    }

    // ------------------------------------------------------------------
    // 测试夹具
    // ------------------------------------------------------------------

    private static OptionInstance<?>[] vanillaOptions() {
        OptionInstance<?>[] options = new OptionInstance<?>[9];
        for (int i = 0; i < options.length; i++) {
            options[i] = dummyOption();
        }
        return options;
    }

    private static OptionInstance<Double> dummyOption() {
        return new OptionInstance<>(
                "test.dummy",
                OptionInstance.noTooltip(),
                (caption, value) -> caption,
                OptionInstance.UnitDouble.INSTANCE,
                1.0D,
                value -> {
                });
    }

    public static final class FakeShootMessage {
        public String getSoundName() {
            return "shoot_3p";
        }
    }

    public static final class FakeSilenceMessage {
        public String getSoundName() {
            return "silence_3p";
        }
    }

    public static final class FakeReloadMessage {
        public String getSoundName() {
            return "reload_empty";
        }
    }

    /** 模拟 Sable {@code MovingSoundInstanceDelegate} 的 {@code public SoundInstance instance} 包装器。 */
    public static final class WrapperSound extends DummySound {
        public SoundInstance instance;

        WrapperSound(SoundInstance instance) {
            this.instance = instance;
        }
    }

    private static class DummySound implements SoundInstance {
        @Override
        public ResourceLocation getLocation() {
            return null;
        }

        @Override
        public WeighedSoundEvents resolve(SoundManager soundManager) {
            return null;
        }

        @Override
        public Sound getSound() {
            return null;
        }

        @Override
        public SoundSource getSource() {
            return SoundSource.PLAYERS;
        }

        @Override
        public boolean isLooping() {
            return false;
        }

        @Override
        public boolean isRelative() {
            return false;
        }

        @Override
        public int getDelay() {
            return 0;
        }

        @Override
        public float getVolume() {
            return 1.0F;
        }

        @Override
        public float getPitch() {
            return 1.0F;
        }

        @Override
        public double getX() {
            return 0.0D;
        }

        @Override
        public double getY() {
            return 0.0D;
        }

        @Override
        public double getZ() {
            return 0.0D;
        }

        @Override
        public SoundInstance.Attenuation getAttenuation() {
            return SoundInstance.Attenuation.LINEAR;
        }
    }
}
