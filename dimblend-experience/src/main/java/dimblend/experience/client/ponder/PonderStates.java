package dimblend.experience.client.ponder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * 按注册名取第三方方块/物品、按属性名改方块状态。思索场景只演示状态变化，
 * 不为此给 Yet Another Thirst / Design n' Decor 增加编译依赖。
 */
final class PonderStates {
    static BlockState block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
    }

    static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    /** 属性或取值不存在（上游改名、方块缺席成空气）时原样返回：画面少一次变化，不让整个场景崩掉。 */
    static BlockState with(BlockState state, String property, String value) {
        Property<?> found = state.getBlock().getStateDefinition().getProperty(property);
        return found == null ? state : withParsed(state, found, value);
    }

    private static <T extends Comparable<T>> BlockState withParsed(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(parsed -> state.setValue(property, parsed)).orElse(state);
    }

    private PonderStates() {
    }
}
