package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.EngineUpgrades;
import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import dimblend.experience.compat.cdg.DieselSculkActivation;
import dimblend.experience.compat.cdg.DieselSculkRules;
import dimblend.experience.compat.cdg.DieselSculkRules.EngineKind;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 批次 1229 N6（含玩家决策页消音器细则）：
 * <ol>
 *   <li>三款柴油机（小型 / 模块化 / 大型）运转每 8 秒（160 tick）按有效半径随机激活半径内一个潜声传感器；</li>
 *   <li>模块化柴油机连组后（{@code length > 1}）若原单台装有消音器，自动弹出消音器并清除升级；</li>
 *   <li>大型柴油机安装消音器后潜声触发半径减半（48 → 24 格）。</li>
 * </ol>
 */
@Mixin({DieselEngineBlockEntity.class, ModularDieselEngineBlockEntity.class, HugeDieselEngineBlockEntity.class})
public abstract class DieselEngineSculkMixin {

    @Unique
    private int dimblend$sculkPulseTicks = 0;

    @Inject(method = "tick", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$tickSculkPulse(CallbackInfo ci) {
        IEngine engine = (IEngine) (Object) this;
        Level level = engine.self().getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        EngineKind kind;
        boolean running;
        boolean controller = true;
        if ((Object) this instanceof DieselEngineBlockEntity small) {
            kind = EngineKind.SMALL;
            running = small.enabled() && small.getThrottle() > 0.0f
                    && !small.isOverStressed() && small.validFS() && !small.getTank().isEmpty();
        } else if ((Object) this instanceof ModularDieselEngineBlockEntity modular) {
            kind = EngineKind.MODULAR;
            controller = modular.isController();
            if (controller && !DieselSculkRules.canInstallSilencer(EngineKind.MODULAR, modular.getHeight())
                    && modular.getUpgrade() == EngineUpgrades.SILENCER) {
                ItemStack drop = modular.getUpgrade().getItem();
                modular.setUpgrade(EngineUpgrades.EMPTY);
                modular.setChanged();
                modular.sendData();
                if (!drop.isEmpty()) {
                    Block.popResource(serverLevel, modular.getBlockPos(), drop);
                }
            }
            running = controller && modular.enabled() && modular.getThrottle() > 0.0f
                    && !modular.isOverStressed() && modular.validFS() && !modular.getTank().isEmpty();
        } else if ((Object) this instanceof HugeDieselEngineBlockEntity huge) {
            kind = EngineKind.HUGE;
            PoweredEngineShaftBlockEntity shaft = huge.getShaft();
            running = shaft != null && !shaft.isOverStressed()
                    && huge.enabled() && huge.getThrottle() > 0.0f
                    && huge.validFS() && !huge.getTank().isEmpty();
        } else {
            return;
        }

        boolean hasSilencer = engine.getUpgrade() == EngineUpgrades.SILENCER;
        int radius = DieselSculkRules.activePulseRadius(kind, running, controller, hasSilencer);
        if (radius <= 0) {
            this.dimblend$sculkPulseTicks = 0;
            return;
        }
        this.dimblend$sculkPulseTicks++;
        if (this.dimblend$sculkPulseTicks >= DieselSculkRules.INTERVAL_TICKS) {
            this.dimblend$sculkPulseTicks = 0;
            DieselSculkActivation.pulse(serverLevel, engine, radius);
        }
    }
}
