package dimblend.experience.mixin;

import javax.annotation.Nullable;

import dimblend.experience.water.SurvivalWaterlogRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 生存 / 冒险模式下手持水桶不许制造含水方块：两个入口都拦，且都只拦「水真的会变成含水方块」那一格。
 *
 * <ul>
 *   <li>{@code use} HEAD：按原版口径先算落水格
 *       {@code canBlockContainFluid(blockpos) ? blockpos : blockpos1}，再判该格会不会含水。
 *       命中就 {@code pass}（这一手直接不算数：桶不动、不扣水、不摆臂、不发 {@code PLACED_BLOCK}），
 *       并给真实玩家发一次 hotbar 提示。</li>
 *   <li>{@code emptyContents}（NeoForge 5 参重载，4 参 {@code @Deprecated} 只是转调它）HEAD：
 *       覆盖发射器（{@code player == null}）、Create 机械手（{@code FakePlayer} 走 {@code Item#use}，
 *       其实已经先被 {@code use} 拦下）、以及任何直接调 4/5 参 {@code emptyContents} 的第三方模组；
 *       原版内部对相邻格的那次递归（{@code result.getBlockPos().relative(result.getDirection())}）
 *       也会再次落到这里，用真正的落水格重判一次。</li>
 * </ul>
 *
 * <p>两处判定共用 {@link SurvivalWaterlogRules#shouldBlockAt}，落水格算法完全一致，所以同一次右键
 * 只会在 {@code use} 或 {@code emptyContents} 其中一处命中——提示不会发两次。</p>
 *
 * <p>不碰岩浆：纯岩浆格既不是 {@code WATERLOGGED} 也不是 {@code LiquidBlockContainer}，
 * {@code dimblend-blocks} 的 {@code BucketItemLavaQuenchMixin} 照旧生效。</p>
 */
@Mixin(BucketItem.class)
public abstract class SurvivalWaterlogBlockMixin extends Item {

    private SurvivalWaterlogBlockMixin(Properties properties) {
        super(properties);
    }

    @Inject(
            method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$blockSurvivalWaterlog(
            Level level,
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir
    ) {
        BucketItem self = (BucketItem) (Object) this;
        if (!SurvivalWaterlogRules.placesWater(self)) {
            return;
        }
        // 与下方 emptyContents 注入同一口径：命中的方块自己装不下液体时，真正的落水格是相邻那一格。
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos clicked = hit.getBlockPos();
        BlockPos adjacent = clicked.relative(hit.getDirection());
        // 原版在算落水格之前还有一道 mayInteract / mayUseItemAt：那一手本来就 fail（比如出生点保护），
        // 别抢它的结果，也别在那种地方发提示。
        if (!level.mayInteract(player, clicked)
                || !player.mayUseItemAt(adjacent, hit.getDirection(), player.getItemInHand(hand))) {
            return;
        }
        BlockState clickedState = level.getBlockState(clicked);
        BlockPos landing = SurvivalWaterlogRules.landingPos(
                SurvivalWaterlogRules.canBlockContainFluid(player, level, clicked, clickedState, self.content),
                clicked,
                adjacent);
        if (SurvivalWaterlogRules.shouldBlockAt(self, player, level, landing)) {
            SurvivalWaterlogRules.notifyBlocked(player, level);
            // pass 而不是 fail：不摆臂、不消耗、不换桶，整次右键当作「没点这一手」。
            cir.setReturnValue(InteractionResultHolder.pass(player.getItemInHand(hand)));
        }
    }

    @Inject(
            method = "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;"
                    + "Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$blockWaterlogOnEmptyContents(
            @Nullable Player player,
            Level level,
            BlockPos pos,
            @Nullable BlockHitResult hitResult,
            @Nullable ItemStack container,
            CallbackInfoReturnable<Boolean> cir
    ) {
        BucketItem self = (BucketItem) (Object) this;
        if (SurvivalWaterlogRules.shouldBlockAt(self, player, level, pos)) {
            SurvivalWaterlogRules.notifyBlocked(player, level);
            cir.setReturnValue(false);
        }
    }
}
