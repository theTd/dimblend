package dimblend.experience.mixin.client.compat.aether;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import dimblend.experience.compat.aether.AetherInvisibilityRules;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 不注册天境「隐身斗篷」的切换键，并把它彻底解绑（R6）。
 *
 * <p>字节码事实（{@code aether-1.21.1-1.5.10-neoforge.jar} 反汇编）：
 * {@code AetherKeys#registerKeyMappings(RegisterKeyMappingsEvent)} 里恰好三次
 * {@code ev.register(KeyMapping)}，顺序是 {@code OPEN_ACCESSORY_INVENTORY} →
 * {@code GRAVITITE_JUMP_ABILITY} → {@code INVISIBILITY_TOGGLE}；
 * 第三个的 {@code getName()} 就是 {@code "key.aether.invisibility_toggle.desc"}。
 * 因此按名字过滤即可，不 {@code @Shadow} 任何字段。</p>
 *
 * <h2>为什么「不注册」还不够：必须解绑 V</h2>
 * <p>{@code KeyMapping} 的构造器（{@code KeyMapping.java:92-100}）在<b>实例化时</b>就把自己塞进
 * 静态表：{@code ALL.put(name, this)} 与 {@code MAP.put(this.key, this)}。
 * {@code AetherKeys.INVISIBILITY_TOGGLE} 是 {@code public static final} 字段，
 * {@code registerKeyMappings} 读它的时候类初始化就跑完了——也就是说这张 {@code KeyMapping}
 * <b>已经</b>在 {@code ALL}/{@code MAP} 里，默认键 {@code V}（{@code InputConstants.Type.KEYSYM} 86）
 * 也已经绑好。{@code RegisterKeyMappingsEvent#register} 只决定它是否出现在「按键绑定」界面里，
 * 不决定 {@code KeyboardHandler} 按键时能不能找到它：{@code KeyMapping.click(key)} 读的是
 * {@code MAP}，于是 {@code V} 照样会把 {@code clickCount} 加一，
 * {@code AetherKeys} 的客户端 tick 照样 {@code consumeClick()} 掉、照样切换隐身。</p>
 *
 * <p>所以跳过注册之后立刻：</p>
 * <ol>
 *   <li>{@code mapping.setKey(InputConstants.UNKNOWN)}（{@code KeyMapping.java:132-134}，
 *       {@code public void}，只改 {@code key} 字段）；</li>
 *   <li>{@code KeyMapping.resetMapping()}（{@code KeyMapping.java:80-86}，
 *       {@code public static void}，{@code MAP.clear()} 后按 {@code ALL} 重建）。</li>
 * </ol>
 * <p>两步之后 {@code V} 在 {@code MAP} 里不再指向它：既不切换隐身，也不会和别的模组的
 * {@code V} 抢同一格。字段本身仍是<b>非空</b>实例（我们只是没 {@code register}、没保留键位），
 * {@code AetherKeys} 里任何 {@code INVISIBILITY_TOGGLE.isDown()/consumeClick()} 都照常安全，
 * 零 NPE。</p>
 *
 * <p>{@code require = 1, allow = 3}：{@code register} 在这个方法里出现<b>三次</b>（三个键位），
 * 注入点因此有三个，{@code allow} 必须放到 3，否则 Mixin 会以"匹配数超出上限"当场抛错；
 * {@code require = 1} 是下限保险——一个都没命中说明 Aether 改了写法，应当当场报错而不是静默失效。
 * 每次调用都会进 handler，只有名字对得上的那一次走解绑分支，另外两次原样放行。</p>
 *
 * <p>混进 {@code client[]}：目标类在 {@code com.aetherteam.aether.client} 包里，
 * 专用服务端不加载它，本 mixin 也就不该被列进 {@code mixins[]}。</p>
 */
@Pseudo
@Mixin(targets = "com.aetherteam.aether.client.AetherKeys", remap = false)
public abstract class AetherInvisibilityKeyMixin {

    @WrapOperation(method = "registerKeyMappings",
            at = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/event/RegisterKeyMappingsEvent;register(Lnet/minecraft/client/KeyMapping;)V"),
            require = 1, allow = 3)
    private static void dimblend$skipAndUnbindInvisibilityToggle(RegisterKeyMappingsEvent event, KeyMapping mapping,
            Operation<Void> original) {
        if (!AetherInvisibilityRules.isInvisibilityToggleKey(mapping.getName())) {
            original.call(event, mapping);
            return;
        }
        // 先解绑再放弃注册：构造器已经把 V -> 这张 KeyMapping 写进了 MAP，只跳过 register 拦不住按键。
        mapping.setKey(InputConstants.UNKNOWN);
        KeyMapping.resetMapping();
    }
}
