package dimblend.experience.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 访问 {@link LivingEntity#jumping}（protected 字段），供非持枪趴下状态机与 TaCZ 原生跳跃起身判据保持一致。
 */
@Mixin(LivingEntity.class)
public interface LivingEntityJumpingAccessor {

    @Accessor("jumping")
    boolean dimblend$isJumping();
}
