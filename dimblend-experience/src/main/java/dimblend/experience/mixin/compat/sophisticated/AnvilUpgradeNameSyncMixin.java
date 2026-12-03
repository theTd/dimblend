package dimblend.experience.mixin.compat.sophisticated;

import dimblend.experience.compat.sophisticated.AnvilNameSync;
import dimblend.experience.compat.sophisticated.SophisticatedWrapperBridge;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 铁砧升级页客户端容器：把"用户正在输入的名字"从服务端回包里隔离出来。
 *
 * <p>上游 {@code setUpgradeWrapper} 每次都把主手槽里发那一刻的旧名称写进 delegate 的 anvilMenu
 * （{@code PersistableAnvilMenu#setItemName}）并跑一遍 {@code nameChangeListener}，
 * 界面随后 {@code setValue} 覆盖输入框——连续输入被逐字回滚、光标每 tick 跳到末尾。
 * 三处接线：</p>
 * <ol>
 *   <li>{@code setItemName} HEAD：本地真实输入先落到 {@link AnvilNameSync} 草稿；</li>
 *   <li>{@code setUpgradeWrapper} 里的 delegate 改名入参：有草稿时用草稿，结果预测与界面一致；</li>
 *   <li>{@code getItemName} RETURN：返回有效名称，监听器读到的就是输入框当前文本（不再覆盖）。</li>
 * </ol>
 *
 * <p>只在客户端容器实例上启用（{@code player.level().isClientSide}）：服务端菜单实例必须保持上游
 * 语义，包频率与字段更新都不变，服务端仍是名称唯一权威。</p>
 */
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeContainer", remap = false)
public abstract class AnvilUpgradeNameSyncMixin {

    @Unique
    private AnvilNameSync dimblend$nameSync;

    @Inject(method = "setItemName(Ljava/lang/String;)V", at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private void dimblend$recordLocalEdit(String value, CallbackInfo ci) {
        AnvilNameSync sync = dimblend$clientSync();
        if (sync == null) {
            return;
        }
        ItemStack input = dimblend$firstInput();
        if (input == null) {
            return;
        }
        sync.recordLocalEdit(input, value);
    }

    /**
     * {@code setUpgradeWrapper} 内唯一一处 {@code PersistableAnvilMenu#setItemName(String)Z}：
     * 换装 wrapper 时把名称写进 delegate，让它据名字出结果。有草稿就换成草稿。
     */
    @ModifyArg(
            method = "setUpgradeWrapper(Lnet/p3pp3rf1y/sophisticatedcore/upgrades/IUpgradeWrapper;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/p3pp3rf1y/sophisticatedbackpacks/upgrades/anvil/"
                            + "AnvilUpgradeContainer$PersistableAnvilMenu;setItemName(Ljava/lang/String;)Z"),
            index = 0,
            remap = false,
            require = 1,
            allow = 1)
    private String dimblend$keepLocalDelegateName(String incoming) {
        AnvilNameSync sync = dimblend$clientSync();
        if (sync == null) {
            return incoming;
        }
        ItemStack input = dimblend$firstInput();
        return input == null ? incoming : sync.effectiveName(input, incoming);
    }

    @Inject(
            method = "getItemName()Ljava/lang/String;",
            at = @At("RETURN"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$effectiveName(CallbackInfoReturnable<String> cir) {
        AnvilNameSync sync = dimblend$clientSync();
        if (sync == null) {
            return;
        }
        ItemStack input = dimblend$firstInput();
        if (input == null) {
            return;
        }
        cir.setReturnValue(sync.effectiveName(input, cir.getReturnValue()));
    }

    /** 服务端菜单实例返回 {@code null}，所有接线保持上游行为。 */
    @Unique
    private AnvilNameSync dimblend$clientSync() {
        if (!dimblend$isClientSide()) {
            return null;
        }
        AnvilNameSync sync = this.dimblend$nameSync;
        if (sync == null) {
            sync = new AnvilNameSync();
            this.dimblend$nameSync = sync;
        }
        return sync;
    }

    @Unique
    private boolean dimblend$isClientSide() {
        Object player = SophisticatedWrapperBridge.getPlayer(this);
        return player instanceof Player self && self.level() != null && self.level().isClientSide;
    }

    /** 第一槽就是铁砧输入槽；改过容器结构时返回 {@code null}，接线整体降级为上游行为。 */
    @Unique
    private ItemStack dimblend$firstInput() {
        List<?> slots = SophisticatedWrapperBridge.getSlots(this);
        if (slots == null || slots.isEmpty()) {
            return null;
        }
        Object first = slots.get(0);
        return first instanceof Slot slot ? slot.getItem() : null;
    }
}
