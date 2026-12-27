package dimblend.blocks.compat.enderstorage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * Source and texture contract for the unlocked train ender chest: no personal lock code in the
 * block/item/BE/mounted storage and no {@code diamondLock} branch in the renderer, with the gold
 * lock UV patch recolored to iron gray.
 */
class TrainEnderChestUnlockContractTest {

    private static final String JAVA_ROOT = "src/main/java/dimblend/blocks/compat/enderstorage/";
    private static final String TEXTURE_PATH =
            "src/main/resources/assets/dimblend_blocks/textures/entity/train_ender_chest.png";

    private static String read(String relative) throws IOException {
        Path path = Path.of(relative);
        assertTrue(Files.exists(path), "missing source file " + path.toAbsolutePath());
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    @Test
    void blockOverridesUseItemOnWithoutAnyPersonalLockBranch() throws IOException {
        String source = read(JAVA_ROOT + "BlockTrainEnderChest.java");

        assertTrue(source.contains("public static final int LATCH_SUB_HIT = 4;"));
        assertTrue(source.contains(
                "public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level world, BlockPos pos,"),
                "BlockTrainEnderChest must override useItemOn");
        assertTrue(source.contains("rawHit instanceof SubHitBlockHitResult hit && hit.subHit == LATCH_SUB_HIT"),
                "the latch (subHit 4) must be intercepted before delegating to upstream");
        assertTrue(source.contains("owner.activate(player, hit.subHit, hand)"),
                "clicking the latch falls through to the normal open/activate rule");
        assertTrue(source.contains("return super.useItemOn(stack, state, world, pos, player, hand, clientHit);"),
                "dye coloring (subHit 1..3) and chest opening stay upstream's");

        assertFalse(source.contains("withOwner"), "the latch must never turn the frequency private");
        assertFalse(source.contains("getPersonalItem"), "no personal item is consumed or refunded");
        assertFalse(source.contains("shrink("), "no diamond (or any item) may be consumed by the latch");
        assertFalse(source.contains("hasOwner"), "no owner check may remain in the block interaction");
        assertFalse(source.contains("withoutOwner"), "the block never needs to unlock a private frequency");
    }

    @Test
    void blockEntityNormalizesEveryFrequencyEntryPoint() throws IOException {
        String source = read(JAVA_ROOT + "TrainEnderChestBlockEntity.java");

        assertTrue(source.contains("public void setFreq(Frequency frequency)"));
        assertTrue(source.contains("super.setFreq(publicFrequency(frequency))"));
        assertTrue(source.contains("static Frequency publicFrequency(Frequency frequency)"));
        assertTrue(source.contains("frequency.withoutOwner()"));
        assertTrue(source.contains("this.frequency = publicFrequency(this.frequency);"),
                "loadAdditional and readFromPacket must normalize the field");
        int normalizations = source.split("publicFrequency\\(", -1).length - 1;
        assertTrue(normalizations >= 4,
                "expected publicFrequency in setFreq, helper, loadAdditional and readFromPacket");
    }

    @Test
    void itemNeverPlacesOrShowsALegacyOwner() throws IOException {
        String item = read(JAVA_ROOT + "TrainEnderChestItem.java");
        assertTrue(item.contains("public Frequency getFreq(ItemStack stack)"));
        assertTrue(item.contains("TrainEnderChestBlockEntity.publicFrequency(super.getFreq(stack))"));
        assertTrue(item.contains("tooltip.add(getFreq(stack).getTooltip());"));
        assertFalse(item.contains("super.appendHoverText"),
                "super would print the legacy owner name on the tooltip");
        assertFalse(item.contains("ownerName"), "the train chest tooltip never shows an owner name");
    }

    @Test
    void mountedStorageStripsLegacyOwnerInItsRecordConstructor() throws IOException {
        String source = read(JAVA_ROOT + "TrainEnderChestMountedStorage.java");
        assertTrue(source.contains("ChestData {"));
        assertTrue(source.contains("frequency = TrainEnderChestBlockEntity.publicFrequency(frequency);"));
    }

    @Test
    void rendererTintsOnlyTheWorldLatchAndHasNoDiamondLockBranch() throws IOException {
        String renderer = read(JAVA_ROOT + "client/TrainEnderChestRenderer.java");
        assertFalse(renderer.contains("diamondLock"), "no diamondLock model field or branch may remain");
        assertFalse(renderer.contains("diamond_lock"), "the diamond_lock child must not be looked up");
        assertFalse(renderer.contains("hasOwner"), "rendering must not depend on an owner");
        assertTrue(renderer.contains("this.lock = chestRoot.getChild(\"lock\");"));
        assertTrue(renderer.contains("this.lock.render(pose, chestCons, ccrs.brightness, ccrs.overlay,"),
                "the single iron lock is always drawn");
        assertTrue(renderer.contains("chest.status().locked()"));
        assertTrue(renderer.contains("channelLocked ? 0xFFFF2020 : 0xFFFFFFFF"));
        assertTrue(renderer.contains("铁灰色锁扣"), "the renderer doc describes the iron lock");

        String itemRenderer = read(JAVA_ROOT + "client/TrainEnderChestItemRenderer.java");
        assertTrue(itemRenderer.contains("source, 2, freq, 0.0f, 0, false)"));
        assertTrue(itemRenderer.contains("铁灰色锁扣"));
        assertFalse(itemRenderer.contains("钻石锁"), "the item renderer doc must not mention a diamond lock");
    }

    @Test
    void statusWireValuesLatchTintAndWarningTranslations() throws IOException {
        assertEquals(TrainChestStatus.NORMAL, TrainChestStatus.fromId(0));
        assertEquals(TrainChestStatus.CHANNEL_SPLIT, TrainChestStatus.fromId(1));
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION, TrainChestStatus.fromId(2));
        assertFalse(TrainChestStatus.NORMAL.locked());
        assertTrue(TrainChestStatus.CHANNEL_SPLIT.locked());
        assertTrue(TrainChestStatus.UNAVAILABLE_POSITION.locked());
        String screen = read(JAVA_ROOT + "client/TrainEnderChestScreen.java");
        assertTrue(screen.contains("case CHANNEL_SPLIT -> SPLIT"));
        assertTrue(screen.contains("case UNAVAILABLE_POSITION -> UNAVAILABLE"));
        String lang = "src/main/resources/assets/dimblend_blocks/lang/";
        var zh = com.google.gson.JsonParser.parseString(read(lang + "zh_cn.json")).getAsJsonObject();
        var en = com.google.gson.JsonParser.parseString(read(lang + "en_us.json")).getAsJsonObject();
        String prefix = "gui.dimblend_blocks.train_ender_chest.";
        assertEquals("频道未处于同一列车", zh.get(prefix + "channel_not_same_train").getAsString());
        assertEquals("此位置不可用", zh.get(prefix + "position_unavailable").getAsString());
        assertEquals("Position unavailable", en.get(prefix + "position_unavailable").getAsString());
    }

    @Test
    void textureLockPatchIsIronGrayAndTheRestOfTheGoldTrimIsUntouched() throws IOException {
        Path texture = Path.of(TEXTURE_PATH);
        assertTrue(Files.exists(texture), "missing texture " + texture.toAbsolutePath());
        BufferedImage image = ImageIO.read(texture.toFile());
        assertNotNull(image, "texture must be a readable PNG");
        assertEquals(64, image.getWidth());
        assertEquals(64, image.getHeight());

        // The lock cube (texOffs(0,0), size 2x4x1) samples exactly the [0,6) x [0,5) UV patch.
        int oldGold = 0;
        int newIron = 0;
        int opaque = 0;
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 6; x++) {
                int argb = image.getRGB(x, y);
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha == 0) {
                    continue;
                }
                opaque++;
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                int rgb = (r << 16) | (g << 8) | b;
                if (rgb == 0xB9931C || rgb == 0xB36B19 || rgb == 0xFFF32D
                        || rgb == 0x9B5607 || rgb == 0xFFF87E || rgb == 0xB15B10) {
                    oldGold++;
                }
                if (rgb == 0xF2F4F6 || rgb == 0xA7ADB4 || rgb == 0x7C838B || rgb == 0x565C63) {
                    newIron++;
                }
                int spread = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                assertTrue(spread <= 20, "lock pixel must be neutral iron gray, got " + Integer.toHexString(rgb));
                assertTrue(b >= r, "iron gray must be cool/neutral, never warm yellow: " + Integer.toHexString(rgb));
            }
        }
        assertEquals(0, oldGold, "the gold lock palette must be gone from the lock UV patch");
        assertEquals(28, opaque, "the lock keeps its original 28 opaque pixels");
        assertEquals(28, newIron, "every opaque lock pixel uses the iron-gray palette");

        // Gold trim elsewhere on the chest body must be preserved (recolor is scoped to the lock).
        int goldElsewhere = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (x < 6 && y < 5) {
                    continue;
                }
                int argb = image.getRGB(x, y);
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                if ((r == 0xB9 && g == 0x93 && b == 0x1C) || (r == 0xFF && g == 0xF3 && b == 0x2D)) {
                    goldElsewhere++;
                }
            }
        }
        assertTrue(goldElsewhere > 50, "chest trim outside the lock patch must stay gold");
    }
}