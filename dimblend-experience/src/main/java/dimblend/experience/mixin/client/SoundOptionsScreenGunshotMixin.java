package dimblend.experience.mixin.client;

import dimblend.experience.compat.tacz.client.TaczGunshotVolume;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 在 {@code Options -> Sounds} 中把枪声独立音量滑条插到 Players 滑条正后方。
 *
 * <p>vanilla {@link SoundOptionsScreen#getAllSoundOptionsExceptMaster()} 按
 * {@code SoundSource.values()} 生成除 MASTER 外的 9 个滑条，按 2 列布局
 * （{@code OptionsList#addSmall}）两两成对。把枪声滑条插在 {@code SoundSource.PLAYERS}
 * 之后，配对变成 {@code (PLAYERS, GUNSHOT)}、{@code (AMBIENT, VOICE)}，其余配对不变。</p>
 *
 * <p>本 mixin 仅在 TaCZ 在场时由 {@code DimBlendMixinPlugin} 放行（{@code isLoaded("tacz")}）。</p>
 */
@Mixin(SoundOptionsScreen.class)
public abstract class SoundOptionsScreenGunshotMixin extends OptionsSubScreen {

    /** 仅满足编译对 {@link OptionsSubScreen} 父类构造的调用；Mixin 不会把构造器 merge 进目标。 */
    protected SoundOptionsScreenGunshotMixin(Screen lastScreen, Options options, Component title) {
        super(lastScreen, options, title);
    }

    @Inject(
            method = "getAllSoundOptionsExceptMaster",
            at = @At("RETURN"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$insertGunshotOption(CallbackInfoReturnable<OptionInstance<?>[]> cir) {
        Options options = Minecraft.getInstance().options;
        OptionInstance<?> playersOption = options.getSoundSourceOptionInstance(SoundSource.PLAYERS);
        OptionInstance<?> gunshotOption = TaczGunshotVolume.createOption();
        cir.setReturnValue(TaczGunshotVolume.insertAfterPlayers(cir.getReturnValue(), playersOption, gunshotOption));
    }

    /**
     * 合并进 {@link SoundOptionsScreen} 的 {@code removed()} 覆写（目标类自身未声明，
     * 由 Mixin 作为新方法并入后覆盖父类 {@code OptionsSubScreen#removed()}）。
     *
     * <p>vanilla 的 {@code OptionsSubScreen#removed()} 只调用 {@code minecraft.options.save()}。
     * 这里先把枪声滑条拖动期间只写进内存的值落盘到 {@code dimblend_experience-client.toml}，
     * 再通过 {@code super.removed()} 照原样保存 {@code options.txt}。Mixin 类直接继承
     * {@link OptionsSubScreen}（与目标 {@link SoundOptionsScreen} 同一父类），因此
     * {@code super.removed()} 解析到 {@code OptionsSubScreen#removed()}。</p>
     */
    @Override
    public void removed() {
        try {
            TaczGunshotVolume.flushPendingSave();
        } finally {
            super.removed();
        }
    }
}
