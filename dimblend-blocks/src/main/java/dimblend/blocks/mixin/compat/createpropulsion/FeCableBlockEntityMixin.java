package dimblend.blocks.mixin.compat.createpropulsion;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dimblend.blocks.compat.createpropulsion.CableBracketBehaviour;

/**
 * 给 cable 方块实体挂 {@link CableBracketBehaviour}。
 *
 * <p><b>为什么注入 {@code addBehaviours} 而不是监听
 * {@code BlockEntityBehaviourEvent}</b>（加压管道的做法）：那个事件只在
 * {@code SmartBlockEntity} <b>第一次</b>读 NBT 时派发；服务端可保证先读档，
 * 客户端在"方块实体首次同步前就被支架同步包打中"的竞态下会漏挂行为，
 * 表现是偶尔看不到支架。{@code addBehaviours} 在构造期必跑，早于任何
 * {@code read}/{@code readClient}，两端都稳。</p>
 *
 * <p>注入点在 {@code TAIL}：Create 自己的 {@code SyncedBlockEntity}/{@code SmartBlockEntity}
 * 构造器随后会把 {@code behaviours} 列表按 {@code getType()} 塞进 map，所以在 TAIL 追加即可，
 * 不需要提前碰 map；handler 只传 {@code this}（此时 {@code level}/{@code blockState} 尚未赋值，
 * 行为构造器也不能读缓存）。</p>
 *
 * <p>目标类不在编译类路径语义里（Create Propulsion 是 {@code compileOnly} + {@code @Pseudo}），
 * 由 {@code DimBlendBlocksMixinPlugin} 按 {@code create && createpropulsion} + 目标
 * {@code .class} 资源门控；缺一侧时本 mixin 不应用，辅助类不会被加载。</p>
 */
@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.content.cable.fe.FeCableBlockEntity", remap = false)
public class FeCableBlockEntityMixin {

    @Inject(method = "addBehaviours(Ljava/util/List;)V", at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$addBracketBehaviour(List<BlockEntityBehaviour> behaviours, CallbackInfo ci) {
        behaviours.add(new CableBracketBehaviour((SmartBlockEntity) (Object) this));
    }
}
