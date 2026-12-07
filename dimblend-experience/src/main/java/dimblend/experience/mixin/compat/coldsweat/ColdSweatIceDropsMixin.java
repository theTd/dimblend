package dimblend.experience.mixin.compat.coldsweat;

import com.momosoftworks.coldsweat.common.event.IceBreakingEvents;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 关闭 Cold Sweat 2.4.2 的「Custom Ice Drops」对三种原版冰的接管
 * （不改 {@code coldsweat/world.toml}，纯代码层）。
 *
 * <p>2.4.2 的 {@code IceBreakingEvents} 会：
 * <ul>
 * <li>{@code isModifiableIceBlock} 认 ICE/PACKED_ICE/BLUE_ICE，配合 {@code MixinIce$AddDrops}
 * 把 {@code BlockBehaviour#getDrops} 整表替换成 {@code cold_sweat:blocks/special/*}；</li>
 * <li>{@code onIceBreak} 在破坏前先给自然冰放水；</li>
 * <li>{@code onIceMining} 把浮冰挖速无条件 /2.2；</li>
 * <li>{@code iceHarvestCheck} 把三种冰的 "可收获" 改成必须用镐 + 正确工具。</li>
 * </ul>
 * 本批次口径是：自然冰空表 + 永远放水（由 {@code NaturalIceBreakMixin} 独立做）；
 * 浮冰/蓝冰 100% 原版（精准采集掉自身、否则无掉落、正常镐速/可收获）。因此这里
 * 让 {@code isModifiableIceBlock} 对三种原版冰恒 false，并取消另外三个事件处理。
 * 脆冰是 {@code IceBlock} 子类但不在 {@code isModifiableIceBlock} 名单里，仍然显式
 * 判 false/取消，防止未来 Cold Sweat 扩名单时误伤。</p>
 */
@Mixin(IceBreakingEvents.class)
public abstract class ColdSweatIceDropsMixin {

    private static final ResourceLocation FRAGILE_ICE_ID = ResourceLocation.parse("dimblend_blocks:fragile_ice");

    private static boolean dimblend$isVanillaOrFragileIce(BlockState state) {
        return state.is(Blocks.ICE)
                || state.is(Blocks.PACKED_ICE)
                || state.is(Blocks.BLUE_ICE)
                || BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(FRAGILE_ICE_ID);
    }

    @Inject(method = "isModifiableIceBlock", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$notModifiableIce(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (dimblend$isVanillaOrFragileIce(state)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "onIceBreak", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$skipPreBreakWater(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event,
            CallbackInfo ci) {
        if (dimblend$isVanillaOrFragileIce(event.getState())) {
            ci.cancel();
        }
    }

    @Inject(method = "onIceMining", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$skipIceMiningSpeed(PlayerEvent.BreakSpeed event, CallbackInfo ci) {
        if (dimblend$isVanillaOrFragileIce(event.getState())) {
            ci.cancel();
        }
    }

    @Inject(method = "iceHarvestCheck", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$skipIceHarvestCheck(PlayerEvent.HarvestCheck event, CallbackInfo ci) {
        if (dimblend$isVanillaOrFragileIce(event.getTargetBlock())) {
            ci.cancel();
        }
    }
}
