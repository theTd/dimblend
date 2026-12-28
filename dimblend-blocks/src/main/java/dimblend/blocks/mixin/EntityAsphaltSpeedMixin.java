package dimblend.blocks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.blocks.asphalt.AsphaltSpeedRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 沥青只在脚踩时加速，规则见 {@link AsphaltSpeedRules}。
 *
 * <p>双端都要应用：玩家的移动由客户端计算。{@code LivingEntity}/{@code Player} 的覆写都会调到这里，
 * 所以灵魂疾行类属性、飞行等上层规则照常叠加；暮色森林对同一方法有 ASM 改写，因此只改返回值、不覆写。</p>
 */
@Mixin(Entity.class)
public abstract class EntityAsphaltSpeedMixin {

    @Shadow
    public abstract BlockPos getBlockPosBelowThatAffectsMyMovement();

    // NeoForge 21.1.249 的字节码里有两处 freturn（水/气泡柱分支与普通分支各一处），两处都要包。
    @ModifyReturnValue(method = "getBlockSpeedFactor()F", at = @At("RETURN"), require = 2, allow = 2)
    private float dimblend$asphaltOnlyOnGround(float original) {
        return AsphaltSpeedRules.adjust((Entity) (Object) this, this::getBlockPosBelowThatAffectsMyMovement, original);
    }
}
