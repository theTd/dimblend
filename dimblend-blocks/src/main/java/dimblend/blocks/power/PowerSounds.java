package dimblend.blocks.power;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 发电板块的自定义音效事件。{@code SoundEvent} 本身对缺失模组无副作用，常驻注册。
 */
public final class PowerSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, DimBlendBlocks.MODID);

    /** 同位素发电机嗡鸣（复用光剑常亮嗡鸣的 4 秒无缝循环素材，客户端按距离滞回开关）。 */
    public static final String ISOTOPE_HUM_ID = "isotope_hum";

    public static final DeferredHolder<SoundEvent, SoundEvent> ISOTOPE_HUM = SOUNDS.register(ISOTOPE_HUM_ID,
            () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, ISOTOPE_HUM_ID)));

    private PowerSounds() {
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}