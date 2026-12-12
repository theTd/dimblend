package dimblend.blocks.compat.create.filter.client;

import java.util.ArrayList;
import java.util.List;

import dimblend.blocks.compat.create.filter.RecipeFilterData;
import dimblend.blocks.compat.create.filter.RecipeFilterItem;
import dimblend.blocks.compat.create.filter.RecipeFilterMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * 配方过滤器的<b>只读</b>清单屏：Create 过滤器贴图的 2×9 网格，可滚动浏览采集到的全部素材。
 *
 * <p>面板直接用 {@code create:textures/gui/filters.png} 的 {@code (0,0,214,70)} 区域——
 * 这一段正好是"标题条 + 2×9 槽位 + 一条说明栏"，而真正的按钮区在 {@code y=70..98}
 * （确认键与复选框花纹都在那里），这里根本不 blit，所以面板上<b>零按钮</b>；
 * 也不画玩家背包槽位（{@code recipe_filter} 是个"查看器"，不是容器）。</p>
 *
 * <p>滚动：滚轮 / 右侧细滚动条拖动，按行平滑（亚像素 {@code pose.translate} + 剪刀矩形裁切）；
 * 标签素材每格每 1 秒换一个候选物品，与 JEI 的循环展示同节奏。</p>
 */
public class RecipeFilterScreen extends AbstractContainerScreen<RecipeFilterMenu> {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath("create", "textures/gui/filters.png");

    private static final int PANEL_W = 214;
    private static final int PANEL_H = 70;

    private static final int COLS = 9;
    private static final int ROWS = 2;
    /** 槽位框（18×18）在贴图里的左上角，物品画在框内 +1 处。 */
    private static final int GRID_U = 22;
    private static final int GRID_V = 24;
    private static final int CELL = 18;

    private static final int SCROLLBAR_X = 196;
    private static final int SCROLLBAR_W = 5;
    private static final int SCROLLBAR_TRACK_Y = 24;
    private static final int SCROLLBAR_TRACK_H = ROWS * CELL;

    /** 当前显示用的（平滑过的）首行，单位是行。 */
    private float scrollRows;
    private float scrollTargetRow;
    private boolean draggingScrollbar;

    public RecipeFilterScreen(RecipeFilterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = PANEL_W;
        this.imageHeight = PANEL_H;
    }

    @Override
    protected void init() {
        super.init();
        this.scrollRows = 0.0F;
        this.scrollTargetRow = 0.0F;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderIngredients(graphics, partialTick);
        renderScrollbar(graphics);
        renderHoveredIngredientTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(TEXTURE, this.leftPos, this.topPos, 0, 0, PANEL_W, PANEL_H, 256, 256);
        // 贴图 y=70..98 的按钮区（确认键 + 复选框花纹）不画：本屏是只读查看，零按钮
        if (totalRows() > ROWS) {
            int trackX = this.leftPos + SCROLLBAR_X;
            int trackY = this.topPos + SCROLLBAR_TRACK_Y;
            graphics.fill(trackX, trackY, trackX + SCROLLBAR_W, trackY + SCROLLBAR_TRACK_H, 0x40000000);
        }
    }

    /** 标题条与底部说明栏的文字都在"面板相对坐标"里画（基类此时已 translate 到 leftPos/topPos）。 */
    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        RecipeFilterData data = this.menu.data();
        if (data == null) {
            return;
        }
        Component header = Component.translatable(RecipeFilterItem.LANG_TOOLTIP_HEADER,
                data.workstationName(), data.size());
        List<FormattedCharSequence> headerLines = this.font.split(header, PANEL_W - 24);
        if (!headerLines.isEmpty()) {
            FormattedCharSequence headerLine = headerLines.get(0);
            graphics.drawString(this.font, headerLine,
                    (PANEL_W - this.font.width(headerLine)) / 2, 4, 0xFF404040, false);
        }

        int pages = Math.max(1, Mth.ceil(totalRows() / (float) ROWS));
        String page = (currentFirstRow() + 1) + "/" + pages;
        graphics.drawString(this.font, page, PANEL_W - 8 - this.font.width(page), 60, 0xFF5A5A5A, false);
        Component readOnly = Component.translatable(RecipeFilterItem.LANG_READ_ONLY);
        graphics.drawString(this.font, readOnly, 8, 60, 0xFF5A5A5A, false);
    }

    private void renderIngredients(GuiGraphics graphics, float partialTick) {
        List<Ingredient> list = ingredients();
        if (list.isEmpty()) {
            return;
        }
        float delta = this.minecraft == null ? 1.0F : this.minecraft.getTimer().getGameTimeDeltaTicks();
        this.scrollRows = Mth.lerp(Mth.clamp(delta * 0.35F, 0.0F, 1.0F), this.scrollRows, this.scrollTargetRow);
        if (Math.abs(this.scrollRows - this.scrollTargetRow) < 0.005F) {
            this.scrollRows = this.scrollTargetRow;
        }
        int firstRow = Mth.floor(this.scrollRows);
        float fraction = this.scrollRows - firstRow;

        int gridX = this.leftPos + GRID_U;
        int gridY = this.topPos + GRID_V;
        graphics.enableScissor(gridX, gridY, gridX + COLS * CELL, gridY + ROWS * CELL);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(0.0F, -fraction * CELL, 0.0F);
        for (int row = 0; row <= ROWS; row++) {
            int absoluteRow = firstRow + row;
            if (absoluteRow >= totalRows()) {
                break;
            }
            for (int col = 0; col < COLS; col++) {
                int index = absoluteRow * COLS + col;
                if (index >= list.size()) {
                    break;
                }
                ItemStack stack = displayStack(list.get(index));
                if (stack.isEmpty()) {
                    continue;
                }
                graphics.renderItem(stack, gridX + col * CELL + 1, gridY + row * CELL + 1);
            }
        }
        pose.popPose();
        graphics.disableScissor();
    }

    private void renderScrollbar(GuiGraphics graphics) {
        int total = totalRows();
        if (total <= ROWS) {
            return;
        }
        int trackX = this.leftPos + SCROLLBAR_X;
        int trackY = this.topPos + SCROLLBAR_TRACK_Y;
        int thumbHeight = Math.max(10, SCROLLBAR_TRACK_H * ROWS / total);
        int maxOffset = SCROLLBAR_TRACK_H - thumbHeight;
        float progress = Mth.clamp(this.scrollRows / (float) Math.max(1, total - ROWS), 0.0F, 1.0F);
        int thumbY = trackY + Math.round(maxOffset * progress);
        graphics.fill(trackX, thumbY, trackX + SCROLLBAR_W, thumbY + thumbHeight, 0xFF8B8B8B);
        graphics.fill(trackX, thumbY, trackX + SCROLLBAR_W - 1, thumbY + thumbHeight - 1, 0xFFC6C6C6);
    }

    private void renderHoveredIngredientTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int index = indexAt(mouseX, mouseY);
        List<Ingredient> list = ingredients();
        if (index < 0 || index >= list.size()) {
            return;
        }
        ItemStack stack = displayStack(list.get(index));
        if (stack.isEmpty()) {
            return;
        }
        List<Component> lines = new ArrayList<>(getTooltipFromItem(this.minecraft, stack));
        int variants = list.get(index).getItems().length;
        if (variants > 1) {
            lines.add(Component.translatable(RecipeFilterItem.LANG_VARIANTS, variants)
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        graphics.renderTooltip(this.font, lines, stack.getTooltipImage(), mouseX, mouseY);
    }

    // ------------------------------------------------------------------ 交互

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, totalRows() - ROWS);
        if (max <= 0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        this.scrollTargetRow = Mth.clamp(this.scrollTargetRow - (float) scrollY, 0.0F, max);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && isOnScrollbar(mouseX, mouseY) && totalRows() > ROWS) {
            this.draggingScrollbar = true;
            applyScrollbar(mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingScrollbar) {
            applyScrollbar(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingScrollbar) {
            this.draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean isOnScrollbar(double mouseX, double mouseY) {
        int trackX = this.leftPos + SCROLLBAR_X;
        int trackY = this.topPos + SCROLLBAR_TRACK_Y;
        return mouseX >= trackX - 2 && mouseX <= trackX + SCROLLBAR_W + 2
                && mouseY >= trackY && mouseY <= trackY + SCROLLBAR_TRACK_H;
    }

    private void applyScrollbar(double mouseY) {
        int total = totalRows();
        if (total <= ROWS) {
            return;
        }
        int thumbHeight = Math.max(10, SCROLLBAR_TRACK_H * ROWS / total);
        int maxOffset = Math.max(1, SCROLLBAR_TRACK_H - thumbHeight);
        float position = (float) (mouseY - (this.topPos + SCROLLBAR_TRACK_Y) - thumbHeight / 2.0D);
        this.scrollTargetRow = Mth.clamp(position / maxOffset, 0.0F, 1.0F) * (total - ROWS);
        this.scrollRows = this.scrollTargetRow;
    }

    // ------------------------------------------------------------------ 数据

    private List<Ingredient> ingredients() {
        RecipeFilterData data = this.menu.data();
        return data == null ? List.of() : data.ingredients();
    }

    private int currentFirstRow() {
        return Mth.floor(this.scrollRows);
    }

    private int totalRows() {
        List<Ingredient> list = ingredients();
        return list.isEmpty() ? 0 : Mth.ceil(list.size() / (float) COLS);
    }

    private int indexAt(double mouseX, double mouseY) {
        int gridX = this.leftPos + GRID_U;
        int gridY = this.topPos + GRID_V;
        if (mouseX < gridX || mouseX >= gridX + COLS * CELL || mouseY < gridY || mouseY >= gridY + ROWS * CELL) {
            return -1;
        }
        int col = (int) ((mouseX - gridX) / CELL);
        int row = (int) ((mouseY - gridY + (this.scrollRows - currentFirstRow()) * CELL) / CELL);
        return (currentFirstRow() + row) * COLS + col;
    }

    /** 标签素材每秒换一个候选物品（与 JEI 同节奏）。 */
    private static ItemStack displayStack(Ingredient ingredient) {
        ItemStack[] items = ingredient.getItems();
        if (items.length == 0) {
            return ItemStack.EMPTY;
        }
        int index = (int) ((System.currentTimeMillis() / 1000L) % items.length);
        return items[index];
    }
}
