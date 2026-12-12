package dimblend.experience.compat.jade;

import dimblend.experience.DimBlend;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

/**
 * 基岩与「磐石」的 Jade「坚不可摧」提示行（红色，与 {@code GrapeRegionJadeProvider} 的
 * {@code ChatFormatting.RED} 警示同色）。
 *
 * <p>判定只有两条：原版 {@link Blocks#BEDROCK} 的方块状态，或注册名恰好是
 * {@code dimblend:panshi}。磐石由 {@code dimblend} 核心模块注册，本模块不编译依赖它的
 * 类——按注册表 id 比对，缺席时永不命中，也不会拖出 NoClassDefFoundError。</p>
 *
 * <p>纯方块态属性，无服务端数据：只注册 client 侧的 {@code registerBlockComponent}。</p>
 */
public final class UnbreakableJadeProvider implements IBlockComponentProvider {

    public static final UnbreakableJadeProvider INSTANCE = new UnbreakableJadeProvider();

    /** Jade 设置项的 uid（{@code config.jade.plugin_dimblend_experience.unbreakable}）。 */
    private static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "unbreakable");

    /** 磐石（核心模块 {@code dimblend} 注册）。 */
    private static final ResourceLocation PANSHI =
            ResourceLocation.fromNamespaceAndPath("dimblend", "panshi");

    /** 提示行翻译键（lang 文件提供，红色）。 */
    static final String TOOLTIP_KEY = "tooltip.dimblend_experience.jade.unbreakable";

    private UnbreakableJadeProvider() {
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        BlockState state = accessor.getBlockState();
        if (state.is(Blocks.BEDROCK) || PANSHI.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()))) {
            tooltip.add(Component.translatable(TOOLTIP_KEY).withStyle(ChatFormatting.RED));
        }
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }
}
