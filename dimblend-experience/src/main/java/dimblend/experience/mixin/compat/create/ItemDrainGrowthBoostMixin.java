package dimblend.experience.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dimblend.experience.Config;
import dimblend.experience.compat.create.ItemDrainGrowthBoost;
import dimblend.experience.compat.create.ItemDrainNetherEvaporation;
import dimblend.experience.compat.create.ItemDrainOcclusion;
import dimblend.experience.exploration.VoidGrowthRules;
import net.minecraft.server.level.ServerLevel;

/**
 * 分液池催熟：{@code ItemDrainBlockEntity} 的存水不低于阈值时，按周期随机催熟
 * 范围内一株植物（见 {@link ItemDrainGrowthBoost}），低于阈值/关开关时停催。
 *
 * <p>注入点（{@code tick()V} HEAD + {@code invalidate()V} TAIL）的选择理由与
 * 守卫口径同 {@code ItemDrainIrrigationMixin}：空载分液池 {@code tick()} 开头提前
 * return，TAIL 不可达，故用 HEAD + 内部降拍守卫；父类方法不碰。</p>
 *
 * <p><b>「下界太热」②</b>：分液池位于下界群系时整段跳过——不催熟、不扣水，
 * 倒计时复位（防止护目镜/Jade 的「下次催熟」停在旧值）。注意这里和
 * {@code ItemDrainNetherEvaporation} 不冲突：蒸发是「下界里水会烧掉」，
 * 催熟是「池子把周围烤到不长」；下界里两者同时成立时，本规则让 N2 不再
 * 抵消 ② 的封禁。虚空区同样复位倒计时。其他区域遮挡时暂停倒计时，解除遮挡时继续计时并刷新 HUD。</p>
 */
@Mixin(ItemDrainBlockEntity.class)
public abstract class ItemDrainGrowthBoostMixin implements ItemDrainGrowthBoost.HasState {

    @Unique
    private final ItemDrainGrowthBoost.State dimblend$growth = new ItemDrainGrowthBoost.State();

    @Unique
    private boolean dimblend$growthPausedByCover;

    @Override
    public ItemDrainGrowthBoost.State dimblend$growthState() {
        return this.dimblend$growth;
    }

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$growPlants(CallbackInfo ci) {
        ItemDrainBlockEntity self = (ItemDrainBlockEntity) (Object) this;
        // HEAD 双端都会进：SERVER 配置只在服务端可读，客户端守卫必须在 Config 读取之前
        if (!(self.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        boolean enabled = Config.ITEM_DRAIN_GROWTH.get();
        boolean nether = enabled && ItemDrainNetherEvaporation.isNetherBiome(serverLevel, self.getBlockPos());
        boolean voidRegion = enabled && !nether && VoidGrowthRules.pausesDrainGrowth(serverLevel, self.getBlockPos());
        boolean occluded = enabled && !nether && !voidRegion
                && ItemDrainOcclusion.isOccluded(serverLevel, self.getBlockPos());
        if (!enabled || !ItemDrainOcclusion.allowsGrowthBoost(nether, voidRegion, occluded)) {
            if (occluded) {
                this.dimblend$growthPausedByCover = this.dimblend$growth.countdown > 0;
                return;
            }
            this.dimblend$growthPausedByCover = false;
            boolean wasArmed = this.dimblend$growth.countdown > 0;
            ItemDrainGrowthBoost.reset(this.dimblend$growth);
            if (wasArmed) {
                self.sendData();
            }
            return;
        }
        boolean beat = serverLevel.getGameTime() % 10 == 0;
        // 本拍击发时 tick 自己会同步；其余恢复场景重发新的绝对击发时刻。
        boolean syncOnResume = this.dimblend$growthPausedByCover && (!beat || this.dimblend$growth.countdown > 1);
        this.dimblend$growthPausedByCover = false;
        if (beat) {
            ItemDrainGrowthBoost.tick(serverLevel, self, this.dimblend$growth);
        }
        if (syncOnResume) {
            self.sendData();
        }
    }

    @Inject(method = "invalidate()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$resetGrowthOnInvalidate(CallbackInfo ci) {
        // 双端可跑：只碰自身字段，不读 SERVER 配置
        this.dimblend$growthPausedByCover = false;
        ItemDrainGrowthBoost.reset(this.dimblend$growth);
    }
}
