package dimblend.mixin.voidscape;

import dimblend.compat.VoidscapeTankRules;
import dimblend.compat.voidscape.VoidscapeGlobalDefuser;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Defuser: keep the 32-block mob scan, add every online player on the server.
 *
 * <p>The single {@code Level#getEntities(null, new AABB(pos).inflate(32.0))} call inside
 * {@code DefuserBlockEntity#tick} is the mod's whole defuse pass — it is the only place where
 * {@code Insanity#decrementInfusion}, the {@code DEFUSER_TRIGGER} advancement and the particle queue
 * run. Redirecting that one call instead of re-implementing the loop keeps the mod's per-tick
 * decrement rate, advancement and particle byte-for-byte, and it keeps {@code processTick} /
 * fluid drain working because the mod's own {@code AtomicBoolean} still sees a hit when a remote
 * player was defused. Non-player entities are exactly the mod's 32-block list.
 */
@Mixin(targets = "tamaized.voidscape.block.entity.DefuserBlockEntity", remap = false)
public abstract class DefuserBlockEntityMixin {

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
            require = 1,
            allow = 1)
    private static List<Entity> dimblend$defuseAllOnlinePlayers(Level level, Entity except, AABB area) {
        return VoidscapeGlobalDefuser.withAllOnlinePlayers(level, level.getEntities(except, area));
    }

    /** 构造器里 {@code new FluidTank(10000, ...)} 的容量实参（offset 25，全类唯一一处 10000）：10000 → 1000。 */
    @ModifyConstant(
            method = "<init>(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            constant = @Constant(intValue = 10000),
            remap = false,
            require = 1,
            allow = 1)
    private int dimblend$shrinkFluidTankCapacity(int original) {
        return VoidscapeTankRules.SHRUNK_CAPACITY_MB;
    }

    /** 旧存档里超过 1000 mB 的存量在 {@code readFromNBT} 之后抽掉，避免超容 {@code fill} 返回负数。 */
    @Inject(
            method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"),
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$clampLoadedFluid(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        VoidscapeTankRules.clampLoadedFluid(this);
    }
}
