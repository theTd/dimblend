package dimblend.experience.client.compat.copycat;

import dimblend.experience.compat.copycat.CopycatParticleResolver;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;

/**
 * 客户端材质丢失粒子兜底替换助手（2026-12-30）。
 *
 * <p>当任意 {@code TerrainParticle} 最终命中 {@link MissingTextureAtlasSprite}（紫黑格子）时：
 * <ol>
 *   <li>优先尝试按 {@code (level, pos, state)} 解析伪装方块实际材质并应用其对应颜色染色；</li>
 *   <li>仍无有效材质时，统一替换为 {@code create:block/copycat_base} 伪装底框材质（中性 0.6 灰），
 *       杜绝紫黑丢失材质粒子。</li>
 * </ol>
 */
public final class MissingParticleTextureHelper {

    /** 开关：全局缺失材质粒子是否回退到伪装底框颜色（可通过决策项调整）。 */
    public static volatile boolean ENABLE_MISSING_FALLBACK = true;

    public record Replacement(TextureAtlasSprite sprite, float rCol, float gCol, float bCol) {
    }

    private MissingParticleTextureHelper() {
    }

    public static boolean isMissingSprite(@Nullable TextureAtlasSprite sprite) {
        if (sprite == null) {
            return true;
        }
        ResourceLocation name = sprite.contents().name();
        return MissingTextureAtlasSprite.getLocation().equals(name);
    }

    @Nullable
    public static Replacement resolveIfMissing(
            @Nullable ClientLevel level,
            @Nullable BlockState state,
            @Nullable BlockPos pos,
            @Nullable TextureAtlasSprite currentSprite) {
        if (!ENABLE_MISSING_FALLBACK || !isMissingSprite(currentSprite)) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();

        // 1. 优先尝试解析伪装方块真实材质（若恰好携带有效 pos 且为已伪装的伪装方块）
        if (level != null && pos != null && state != null) {
            BlockState disguised = CopycatParticleResolver.resolveDisguise(level, pos, state);
            if (disguised != null && disguised != state) {
                TextureAtlasSprite sprite = shaper.getTexture(disguised, level, pos);
                if (isMissingSprite(sprite)) {
                    sprite = shaper.getParticleIcon(disguised);
                }
                if (!isMissingSprite(sprite)) {
                    return tintedReplacement(mc, level, disguised, pos, sprite);
                }
            }
        }

        // 2. 兜底：替换为 Create 伪装底框（copycat_base）材质，颜色还原为原版未染色灰 0.6F
        BlockState fallbackState = CopycatParticleResolver.copycatBaseFallbackState();
        if (fallbackState != null) {
            TextureAtlasSprite baseSprite = shaper.getParticleIcon(fallbackState);
            if (!isMissingSprite(baseSprite)) {
                return new Replacement(baseSprite, 0.6F, 0.6F, 0.6F);
            }
        }
        TextureAtlasSprite ironFallback = shaper.getParticleIcon(Blocks.IRON_BLOCK.defaultBlockState());
        if (!isMissingSprite(ironFallback)) {
            return new Replacement(ironFallback, 0.6F, 0.6F, 0.6F);
        }
        return null;
    }

    private static Replacement tintedReplacement(
            Minecraft mc, ClientLevel level, BlockState disguised, BlockPos pos, TextureAtlasSprite sprite) {
        float r = 0.6F;
        float g = 0.6F;
        float b = 0.6F;
        if (IClientBlockExtensions.of(disguised).areBreakingParticlesTinted(disguised, level, pos)) {
            int color = mc.getBlockColors().getColor(disguised, level, pos, 0);
            if (color != -1) {
                r *= (float) (color >> 16 & 255) / 255.0F;
                g *= (float) (color >> 8 & 255) / 255.0F;
                b *= (float) (color & 255) / 255.0F;
            }
        }
        return new Replacement(sprite, r, g, b);
    }
}
