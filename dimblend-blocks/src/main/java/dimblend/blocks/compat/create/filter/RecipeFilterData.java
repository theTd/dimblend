package dimblend.blocks.compat.create.filter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 配方过滤器记录下来的「某工作站的全部输入素材」。
 *
 * <p>只存<b>素材</b>（{@link Ingredient}）不存成品：等价 Ingredient 会去重（{@code Ingredient#equals}
 * 比较 values 数组），空 Ingredient 直接丢弃——一个工作站的几十条配方经常共用同一条
 * {@code #minecraft:planks} 或 {@code minecraft:iron_ingot}，去重后玩家在只读清单里看到的是
 * "这个站点要什么材料"，而不是"有多少条配方"。</p>
 *
 * <p>{@code workstationTitleKey} 是为翻译键与方块 id 不一致的模组留的（TaCZ 的配件台方块是
 * {@code tacz:workbench_c}，界面名却挂在 {@code tacz.block.attachment_workbench.name}）；
 * 空串表示"直接用方块自己的名字"。</p>
 */
public record RecipeFilterData(ResourceLocation workstationId, String workstationTitleKey,
        List<Ingredient> ingredients) {

    /** 单件过滤器最多记这么多条素材；超出的站点按"内容过多"处理，不进这里。 */
    public static final int INGREDIENT_LIMIT = 1024;

    public static final Codec<RecipeFilterData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("workstation").forGetter(RecipeFilterData::workstationId),
            Codec.STRING.optionalFieldOf("title", "").forGetter(RecipeFilterData::workstationTitleKey),
            Ingredient.LIST_CODEC_NONEMPTY.fieldOf("ingredients").forGetter(RecipeFilterData::ingredients))
            .apply(instance, RecipeFilterData::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, RecipeFilterData> STREAM_CODEC =
            StreamCodec.of((buffer, data) -> {
                buffer.writeResourceLocation(data.workstationId());
                buffer.writeUtf(data.workstationTitleKey(), 256);
                buffer.writeVarInt(data.ingredients().size());
                for (Ingredient ingredient : data.ingredients()) {
                    Ingredient.CONTENTS_STREAM_CODEC.encode(buffer, ingredient);
                }
            }, buffer -> {
                ResourceLocation workstationId = buffer.readResourceLocation();
                String titleKey = buffer.readUtf(256);
                int size = buffer.readVarInt();
                List<Ingredient> ingredients = new ArrayList<>(Math.min(size, INGREDIENT_LIMIT));
                for (int i = 0; i < size; i++) {
                    ingredients.add(Ingredient.CONTENTS_STREAM_CODEC.decode(buffer));
                }
                return new RecipeFilterData(workstationId, titleKey, ingredients);
            });

    public RecipeFilterData {
        ingredients = normalize(ingredients);
    }

    /**
     * 去空 + 去重（保序）：同一物品被 30 条配方各引用一次，只留一条。
     *
     * <p>这里<b>不</b>按 {@code getItems().length} 过滤：那要读物品标签表，客户端在网络线程解包时
     * 标签可能还没同步完，按它过滤会把合法的标签素材静默丢掉。标签是否真的解析出物品由
     * 采集端（服务端、标签已就位）负责判。</p>
     */
    public static List<Ingredient> normalize(List<Ingredient> ingredients) {
        Set<Ingredient> unique = new LinkedHashSet<>();
        for (Ingredient ingredient : ingredients) {
            if (ingredient == null || ingredient.isEmpty()) {
                continue;
            }
            unique.add(ingredient);
            if (unique.size() >= INGREDIENT_LIMIT) {
                break;
            }
        }
        return List.copyOf(unique);
    }

    public int size() {
        return this.ingredients.size();
    }

    public boolean isEmpty() {
        return this.ingredients.isEmpty();
    }

    /** 工作站显示名：优先用存下来的翻译键，其次方块自己的名字，最后退回方块 id。 */
    public Component workstationName() {
        if (!this.workstationTitleKey.isBlank()) {
            return Component.translatable(this.workstationTitleKey);
        }
        Block block = BuiltInRegistries.BLOCK.get(this.workstationId);
        if (block != Blocks.AIR) {
            return block.getName();
        }
        return Component.literal(this.workstationId.toString());
    }
}
