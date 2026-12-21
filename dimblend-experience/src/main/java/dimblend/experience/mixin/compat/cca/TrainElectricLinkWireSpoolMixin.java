package dimblend.experience.mixin.compat.cca;

import com.llamalad7.mixinextras.sugar.Local;
import com.mrh0.createaddition.energy.WireConnectResult;
import com.mrh0.createaddition.item.WireSpool;
import dimblend.experience.compat.cca.TrainElectricLinkRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 列车「列车电力跨接」：在两个不同 Sable 载具子层级的大型接线器之间成功连线后授予。
 *
 * <p>字节码基线（运行 jar createaddition-1.5.10，javap 核实）：{@code WireSpool.useOn(UseOnContext)}
 * 在 offset 159 调 {@code IWireNode.connect(...)}，offset 162 {@code astore 8} 存返回值，
 * offset 164 读回局部变量 {@code result}（LVT slot 8，范围 [164, 546)），offset 166 调
 * {@code WireConnectResult.isLinked()Z} 判成败；拆线分支（offset 116 {@code disconnect}，结果
 * REMOVED）也跳到 164 共用这次 isLinked 判断。</p>
 *
 * <p>注入点取 offset 166 的 {@code isLinked()} 调用（{@code ordinal = 0}，方法里仅 166 / 440 两处）
 * 之前：此时节点已写入连接（或拆线）、线轴 NBT 里的首端点 {@code from} 尚未清空，用 MixinExtras
 * {@code @Local(index = 8)} 直接拿到本次点击真实的 {@code WireConnectResult}。只认
 * {@code result.isLinked()}（LINKED / LINKED_IN / LINKED_OUT）：EXISTS（残留单向连接）、LONG（超距）、
 * REMOVED（拆线）等都不算——不再用 {@code getTypeOfConnection(...) != null} 从世界状态
 * 反推，那条路会把残留单向连接误判成成功连线。</p>
 *
 * <p>与 sable_createaddition_compat 的共存：它对 offset 159 的 {@code IWireNode.connect} 做了
 * {@code @Redirect}，只替换该调用本身、不动后面的 {@code astore 8} / {@code isLinked()} 序列；
 * 我们不在 159 上做任何注入（不抢 {@code @Redirect}），所以两者各自命中、互不冲突。</p>
 *
 * <p>客户端预测调用（{@code MultiPlayerGameMode#performUseItemOn} 也会跑 {@code useOn}）
 * 由 {@code ServerLevel}/{@code ServerPlayer} 类型守卫排除；世界侧授予只由服务端线程做。</p>
 */
@Mixin(WireSpool.class)
public abstract class TrainElectricLinkWireSpoolMixin {

    @Inject(
            method = "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At(value = "INVOKE",
                    target = "Lcom/mrh0/createaddition/energy/WireConnectResult;isLinked()Z",
                    ordinal = 0),
            require = 1,
            allow = 1
    )
    private void dimblend$onWireSpoolConnectResult(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir,
                                                   @Local(index = 8) WireConnectResult result) {
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        if (result == null || !result.isLinked()) {
            // EXISTS（残留单向连接）/ REMOVED（拆线）/ LONG（超距）/ REQUIRES_HIGH_CURRENT 等都不是新建连接
            return;
        }
        CompoundTag tag = context.getItemInHand()
                .getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag();
        if (!WireSpool.hasPos(tag)) {
            return;
        }
        BlockPos firstPos = WireSpool.getPos(tag);
        if (firstPos != null) {
            TrainElectricLinkRules.onWireSpoolUsed(player, level, firstPos, context.getClickedPos(), result.name());
        }
    }
}