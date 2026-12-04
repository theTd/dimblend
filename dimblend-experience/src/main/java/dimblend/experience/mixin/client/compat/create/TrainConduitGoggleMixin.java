package dimblend.experience.mixin.client.compat.create;

import java.util.List;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;

import dimblend.experience.compat.create.conduit.TrainConduitAccess;
import dimblend.experience.compat.create.conduit.TrainConduitStatus;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 车载潮涌核心的 Create 护目镜信息（client 桶）。
 *
 * <p>原版 {@code ConduitBlockEntity} 不实现 {@link IHaveGoggleInformation}；本 mixin
 * 给它补上接口与一个极薄的实现——只有「已同步到车载状态」的核心才出行，地面核心
 * 返回 false 走原样（等于没装护目镜信息）。文案全部来自 {@link TrainConduitStatus}
 * 的 {@code hud.dimblend_experience.conduit.*} 键，与同一状态机的颜色一致。</p>
 *
 * <p>注入方式采用接口注入而不是 {@code @Inject} 到别人的方法：目标类原本没有这个方法，
 * 只能新增。实现体是 public（接口方法在 Java 里不能更窄），不违反「注入 handler 必须
 * private」——那条规则约束的是 {@code @Inject}/{@code @WrapOperation} 一类注解方法。</p>
 */
@Mixin(value = ConduitBlockEntity.class, remap = false)
public abstract class TrainConduitGoggleMixin implements IHaveGoggleInformation {

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (!(((Object) this) instanceof TrainConduitAccess access)) {
            return false;
        }
        TrainConduitStatus status = access.dimblend$trainStatus();
        if (status == null) {
            return false;
        }
        tooltip.addAll(status.goggleLines(access.dimblend$trainActive()));
        return true;
    }
}
