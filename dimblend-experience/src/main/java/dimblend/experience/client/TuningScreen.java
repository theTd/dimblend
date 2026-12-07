package dimblend.experience.client;

import dimblend.experience.tuning.TuningBatchEditPayload;
import dimblend.experience.tuning.TuningOption;
import dimblend.experience.tuning.TuningSettings;
import dimblend.experience.tuning.TuningSnapshotPayload;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Tuning panel with a confirm/cancel draft model.
 *
 * <p>Every row edit (including the Spyglass source switches and the two local-only switches) is a
 * draft. Nothing is transmitted per keystroke anymore: Confirm sends one
 * {@link TuningBatchEditPayload} that the server applies as a single transaction, Cancel (or the
 * second Esc) discards the drafts, and a snapshot only clears drafts when it answers the request
 * this panel is still waiting for.
 */
public final class TuningScreen extends Screen {
    private static final String KEY = TuningOption.PREFIX;
    private static final String LOCAL_SKY = "sky_time_trace";
    private static final String LOCAL_BAND = "band_rift_visual";
    /** Per-connection, monotonic request ids: a reopened panel must never reuse an old one. */
    private static final AtomicInteger REQUEST_IDS = new AtomicInteger(1);
    /** Title, then one legend line, then the fixed tab bar. */
    private static final int TAB_TOP = 36;
    private static final int TAB_HEIGHT = 20;
    private static final int TAB_GAP = 4;
    private static final int TAB_MIN_WIDTH = 92;
    private static final int BATCH_TIMEOUT_TICKS = 200;
    private static final int SERVER_COLOR = 0xFFFF6666;
    private static final int LOCAL_COLOR = 0xFF55E0E0;

    private final Map<TuningOption, String> drafts = new EnumMap<>(TuningOption.class);
    private final Map<TuningOption, Double> pending = new LinkedHashMap<>();
    private final Set<TuningOption> invalid = new LinkedHashSet<>();
    private final Set<TuningOption> rejected = new LinkedHashSet<>();
    private final Map<String, Boolean> localDrafts = new LinkedHashMap<>();
    private final Map<String, Boolean> sourceDrafts = new LinkedHashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<TabWidget> tabWidgets = new ArrayList<>();
    private TuningSnapshotPayload snapshot;
    private boolean batchInFlight;
    private int batchRequestId;
    private boolean closeWhenSettled;
    private boolean escapeArmed;
    private int age;
    private int sentAt;
    private int scroll;
    private int contentHeight;
    private int left;
    private int panelWidth;
    private int listTop;
    private int listBottom;
    private Component status = Component.empty();
    private boolean updating;
    private boolean draggingScrollbar;
    private TuningOption.Section section = TuningOption.Section.MAIN;
    private Button confirm;
    private Button cancel;

    public TuningScreen(TuningSnapshotPayload snapshot) {
        super(Component.translatable("screen.dimblend_experience.tuning"));
        this.snapshot = snapshot;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(520, width - 24);
        left = (width - panelWidth) / 2;
        List<NavigationButton> tabs = tabs();
        int fittingColumns = Math.max(1, (panelWidth - 16 + TAB_GAP) / (TAB_MIN_WIDTH + TAB_GAP));
        int tabColumns = Math.min(tabs.size(), Math.max(fittingColumns, (tabs.size() + 1) / 2));
        int tabRows = (tabs.size() + tabColumns - 1) / tabColumns;
        listTop = TAB_TOP + tabRows * (TAB_HEIGHT + TAB_GAP) + 4;
        listBottom = height - 60;
        rows.clear();
        tabWidgets.clear();
        contentHeight = 0;
        updating = true;
        for (TuningOption option : TuningOption.values()) {
            if (option.section() == section) {
                addOptionRow(option);
            }
        }
        if (section == TuningOption.Section.MAIN) {
            if (hasSkyTimeTraceApi()) {
                addLocalRow(LOCAL_SKY, false);
            }
            if (hasBandRiftApi()) {
                addLocalRow(LOCAL_BAND, BandRiftVisualClientBridge.defaultEnabled());
            }
        }
        addTabs(tabs, tabColumns);
        updating = false;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        positionRows();
        confirm = addRenderableWidget(Button.builder(Component.translatable(KEY + "apply"), button -> confirmBatch())
                .bounds(width / 2 - 104, height - 26, 100, 20).build());
        cancel = addRenderableWidget(Button.builder(Component.literal(""), button -> onClose())
                .bounds(width / 2 + 4, height - 26, 100, 20).build());
        refreshControls();
    }

    // ---------------------------------------------------------------- rows

    private void addOptionRow(TuningOption option) {
        Component badge = badge(false);
        boolean badgeAbove = badgeAbove();
        int badgeWidth = badgeAbove ? 0 : font.width(badge) + 6;
        int labelWidth = Math.max(40, panelWidth - (option.isCheckbox() ? 98 : 176) - badgeWidth);
        var label = font.split(Component.translatable(option.key()), labelWidth);
        Component description = Component.translatable(option.key() + ".description");
        if (!available(option)) {
            description = description.copy().append(" ").append(Component.translatable(KEY + "missing_mod", option.modId()));
        }
        var lines = font.split(description, panelWidth - 20);
        int topHeight = Math.max(22, label.size() * 10);
        Row row = new Row(option, null, contentHeight, topHeight, lines, badgeAbove,
                left + (option.isCheckbox() ? 32 : 8) + labelWidth + 6, label, badge);
        rows.add(row);
        int y = listTop + contentHeight - scroll;
        if (option.isCheckbox()) {
            Checkbox checkbox = Checkbox.builder(Component.translatable(option.key()), font)
                    .maxWidth(labelWidth).pos(left + 8, y)
                    .selected(displayValue(option) == 1.0D)
                    .onValueChange((box, selected) -> {
                        if (!updating) {
                            stageCheckbox(option, selected);
                        }
                    }).build();
            row.checkbox = checkbox;
            add(row, checkbox);
        } else {
            EditBox box = new EditBox(font, left + panelWidth - 142, y, 58, 20,
                    Component.translatable(option.key()));
            box.setMaxLength(12);
            box.setValue(drafts.getOrDefault(option, option.format(snapshot.value(option))));
            box.setResponder(text -> changed(option, text));
            row.input = box;
            add(row, box);
            add(row, Button.builder(Component.literal("-"), button -> step(option, -1))
                    .bounds(left + panelWidth - 166, y, 20, 20)
                    .tooltip(Tooltip.create(Component.translatable(KEY + "decrease"))).build());
            add(row, Button.builder(Component.literal("+"), button -> step(option, 1))
                    .bounds(left + panelWidth - 80, y, 20, 20)
                    .tooltip(Tooltip.create(Component.translatable(KEY + "increase"))).build());
        }
        add(row, Button.builder(Component.translatable("controls.reset"), button -> reset(option))
                .bounds(left + panelWidth - 56, y, 48, 20)
                .tooltip(Tooltip.create(Component.translatable(KEY + "reset_default"))).build());
        contentHeight += row.height;
    }

    private void addLocalRow(String localKey, boolean defaultValue) {
        Component badge = badge(true);
        boolean badgeAbove = badgeAbove();
        int badgeWidth = badgeAbove ? 0 : font.width(badge) + 6;
        int labelWidth = Math.max(40, panelWidth - 98 - badgeWidth);
        var label = font.split(Component.translatable(KEY + localKey), labelWidth);
        var lines = font.split(Component.translatable(KEY + localKey + ".description"), panelWidth - 20);
        int topHeight = Math.max(22, label.size() * 10);
        Row row = new Row(null, localKey, contentHeight, topHeight, lines, badgeAbove,
                left + 32 + labelWidth + 6, label, badge);
        row.defaultValue = defaultValue;
        rows.add(row);
        int y = listTop + contentHeight - scroll;
        row.checkbox = Checkbox.builder(Component.translatable(KEY + localKey), font)
                .maxWidth(labelWidth).pos(left + 8, y)
                .selected(localDisplay(localKey) == 1.0D)
                .onValueChange((box, selected) -> {
                    if (!updating) {
                        stageLocal(localKey, selected);
                    }
                }).build();
        add(row, row.checkbox);
        add(row, Button.builder(Component.translatable("controls.reset"), button -> resetLocal(localKey))
                .bounds(left + panelWidth - 56, y, 48, 20)
                .tooltip(Tooltip.create(Component.translatable(KEY + "reset_default"))).build());
        contentHeight += row.height;
    }

    private boolean badgeAbove() {
        return panelWidth < 420;
    }

    private Component badge(boolean local) {
        return Component.translatable(KEY + (local ? "scope_local" : "scope_server"));
    }

    private List<NavigationButton> tabs() {
        List<NavigationButton> buttons = new ArrayList<>();
        buttons.add(new NavigationButton(KEY + "section_main",
                () -> openSection(TuningOption.Section.MAIN),
                section == TuningOption.Section.MAIN));
        buttons.add(new NavigationButton(KEY + "section_sable",
                () -> openSection(TuningOption.Section.SABLE),
                section == TuningOption.Section.SABLE));
        if (SpyglassTuningBridge.isLoaded()) {
            buttons.add(new NavigationButton(KEY + "section_spyglass", this::openSpyglassSources, false));
        }
        if (snapshot.available(TuningOption.DRAGON_CHASE_SPEED_FLOOR_ENABLED)) {
            buttons.add(new NavigationButton(KEY + "section_dragon_chase",
                    () -> openSection(TuningOption.Section.DRAGON_CHASE),
                    section == TuningOption.Section.DRAGON_CHASE));
        }
        buttons.add(new NavigationButton(KEY + "section_perf", this::openPerfChecklist, false));
        return buttons;
    }

    private void addTabs(List<NavigationButton> tabs, int columns) {
        int buttonWidth = columns == 1 ? panelWidth - 16
                : (panelWidth - 16 - TAB_GAP * (columns - 1)) / columns;
        for (int index = 0; index < tabs.size(); index++) {
            NavigationButton tab = tabs.get(index);
            int x = left + 8 + (index % columns) * (buttonWidth + TAB_GAP);
            int y = TAB_TOP + (index / columns) * (TAB_HEIGHT + TAB_GAP);
            Button button = Button.builder(Component.translatable(tab.key()),
                            pressed -> {
                                if (!batchInFlight) {
                                    tab.action().run();
                                }
                            })
                    .bounds(x, y, buttonWidth, TAB_HEIGHT).build();
            button.active = !tab.current();
            addRenderableWidget(button);
            tabWidgets.add(new TabWidget(button, tab.current()));
        }
    }

    private void add(Row row, AbstractWidget widget) {
        row.widgets.add(widget);
        addRenderableWidget(widget);
    }

    // ---------------------------------------------------------------- editing

    private double displayValue(TuningOption option) {
        return pending.getOrDefault(option, snapshot.value(option));
    }

    /** Server availability plus this client's optional-owner check; a missing client mod disables the row. */
    private boolean available(TuningOption option) {
        return snapshot.available(option) && TuningSettings.available(option);
    }

    private void changed(TuningOption option, String text) {
        if (updating) {
            return;
        }
        escapeArmed = false;
        drafts.put(option, text);
        try {
            double value = Double.parseDouble(text);
            if (option.isValid(value)) {
                invalid.remove(option);
                rejected.remove(option);
                input(option).setTextColor(0xFFE0E0E0);
                if (Math.abs(value - snapshot.value(option)) < 1.0E-9D) {
                    pending.remove(option);
                    drafts.remove(option);
                } else {
                    pending.put(option, value);
                }
                updateStatus();
                refreshControls();
                return;
            }
        } catch (NumberFormatException ignored) {
        }
        pending.remove(option);
        invalid.add(option);
        input(option).setTextColor(0xFFFF7777);
        status = Component.translatable(KEY + "invalid");
        refreshControls();
    }

    private void stageCheckbox(TuningOption option, boolean selected) {
        if (updating) {
            return;
        }
        escapeArmed = false;
        double value = selected ? 1.0D : 0.0D;
        invalid.remove(option);
        rejected.remove(option);
        drafts.remove(option);
        if (Math.abs(value - snapshot.value(option)) < 1.0E-9D) {
            pending.remove(option);
        } else {
            pending.put(option, value);
        }
        updateStatus();
        refreshControls();
    }

    private EditBox input(TuningOption option) {
        return rows.stream().filter(row -> row.option == option).findFirst().orElseThrow().input;
    }

    private double localDisplay(String localKey) {
        Boolean draft = localDrafts.get(localKey);
        if (draft != null) {
            return draft ? 1.0D : 0.0D;
        }
        return localCurrent(localKey) ? 1.0D : 0.0D;
    }

    private boolean localCurrent(String localKey) {
        if (LOCAL_SKY.equals(localKey)) {
            return SkyTimeTraceClientBridge.isLoaded() && SkyTimeTraceClientBridge.enabled();
        }
        // The band-rift API reads "not loaded" as on (the visual must keep rendering without its spec),
        // so do not gate this read on isLoaded() or the row would show off while the effect is on.
        return BandRiftVisualClientBridge.enabled();
    }

    private boolean localLoaded(String localKey) {
        return LOCAL_SKY.equals(localKey) ? SkyTimeTraceClientBridge.isLoaded()
                : BandRiftVisualClientBridge.isLoaded();
    }

    private void stageLocal(String localKey, boolean selected) {
        escapeArmed = false;
        if (selected == localCurrent(localKey)) {
            localDrafts.remove(localKey);
        } else {
            localDrafts.put(localKey, selected);
        }
        updateStatus();
        refreshControls();
    }

    private void step(TuningOption option, int direction) {
        double value;
        try {
            value = Double.parseDouble(input(option).getValue());
        } catch (NumberFormatException ignored) {
            value = displayValue(option);
        }
        value = Math.max(option.minimum(),
                Math.min(option.maximum(), Math.rint(value / option.step() + direction) * option.step()));
        input(option).setValue(option.format(value));
    }

    private void reset(TuningOption option) {
        if (option.isCheckbox()) {
            Row row = rows.stream().filter(candidate -> candidate.option == option).findFirst().orElseThrow();
            updating = true;
            if (row.checkbox.selected() != (option.defaultValue() == 1.0D)) {
                row.checkbox.onPress();
            }
            updating = false;
            stageCheckbox(option, row.checkbox.selected());
        } else {
            input(option).setValue(option.format(option.defaultValue()));
        }
    }

    private void resetLocal(String localKey) {
        Row row = rows.stream().filter(candidate -> localKey.equals(candidate.localKey)).findFirst().orElseThrow();
        updating = true;
        if (row.checkbox.selected() != row.defaultValue) {
            row.checkbox.onPress();
        }
        updating = false;
        stageLocal(localKey, row.checkbox.selected());
    }

    // ---------------------------------------------------------------- confirm / cancel

    private boolean hasChanges() {
        return !pending.isEmpty() || !localDrafts.isEmpty() || !sourceDrafts.isEmpty();
    }

    private boolean hasDraft() {
        return hasChanges() || !drafts.isEmpty() || !invalid.isEmpty();
    }

    private boolean canConfirm() {
        return hasChanges() && invalid.isEmpty() && !batchInFlight;
    }

    private void updateStatus() {
        if (invalid.isEmpty()) {
            int count = pending.size() + localDrafts.size() + sourceDrafts.size();
            status = count == 0 ? Component.empty() : Component.translatable(KEY + "unsaved", count);
        } else {
            status = Component.translatable(KEY + "invalid");
        }
    }

    private void confirmBatch() {
        if (batchInFlight) {
            return;
        }
        if (!invalid.isEmpty()) {
            status = Component.translatable(KEY + "invalid");
            return;
        }
        List<TuningBatchEditPayload.Edit> edits = new ArrayList<>(pending.size());
        for (Map.Entry<TuningOption, Double> entry : pending.entrySet()) {
            edits.add(TuningBatchEditPayload.Edit.of(entry.getKey(), entry.getValue()));
        }
        List<TuningBatchEditPayload.SourceEdit> sources = new ArrayList<>(sourceDrafts.size());
        for (Map.Entry<String, Boolean> entry : sourceDrafts.entrySet()) {
            sources.add(new TuningBatchEditPayload.SourceEdit(entry.getKey(), entry.getValue()));
        }
        if (edits.isEmpty() && sources.isEmpty()) {
            // Local-only batch: nothing to ask the server, apply the staged client values directly.
            // applyLocalDrafts() clears the map only after every write succeeded, so a failure keeps
            // the drafts retryable.
            boolean localOk = applyLocalDrafts();
            status = Component.translatable(KEY + (localOk ? "saved" : "local_save_failed"));
            refreshControls();
            return;
        }
        if (minecraft == null || minecraft.getConnection() == null) {
            status = Component.translatable(KEY + "save_failed");
            return;
        }
        int requestId = REQUEST_IDS.getAndIncrement();
        try {
            PacketDistributor.sendToServer(new TuningBatchEditPayload(requestId, List.copyOf(edits), List.copyOf(sources)));
        } catch (RuntimeException failure) {
            dimblend.experience.DimBlend.LOGGER.warn("Could not send tuning batch {}", requestId, failure);
            status = Component.translatable(KEY + "save_failed");
            return;
        }
        batchInFlight = true;
        batchRequestId = requestId;
        sentAt = age;
        status = Component.translatable(KEY + "saving");
        refreshControls();
    }

    /** Applies staged local switches; on failure restores what this call already changed. */
    private boolean applyLocalDrafts() {
        if (localDrafts.isEmpty()) {
            return true;
        }
        List<Runnable> undo = new ArrayList<>();
        for (Map.Entry<String, Boolean> entry : localDrafts.entrySet()) {
            boolean before = localCurrent(entry.getKey());
            // Register the undo before writing: a config writer that throws after flipping the value
            // must still be restored.
            undo.add(() -> setLocal(entry.getKey(), before));
            try {
                setLocal(entry.getKey(), entry.getValue());
            } catch (RuntimeException failure) {
                dimblend.experience.DimBlend.LOGGER.error("Could not save local tuning switch {}",
                        entry.getKey(), failure);
                for (int index = undo.size() - 1; index >= 0; index--) {
                    try {
                        undo.get(index).run();
                    } catch (RuntimeException restoreFailure) {
                        failure.addSuppressed(restoreFailure);
                    }
                }
                return false;
            }
        }
        localDrafts.clear();
        return true;
    }

    private void setLocal(String localKey, boolean enabled) {
        if (LOCAL_SKY.equals(localKey)) {
            SkyTimeTraceClientBridge.setEnabled(enabled);
        } else {
            BandRiftVisualClientBridge.setEnabled(enabled);
        }
    }

    private void discardDrafts() {
        pending.clear();
        drafts.clear();
        invalid.clear();
        rejected.clear();
        localDrafts.clear();
        sourceDrafts.clear();
        escapeArmed = false;
        status = Component.empty();
        refreshRowsFromSnapshot();
        refreshControls();
    }

    private void closeNow() {
        super.onClose();
    }

    @Override
    public void onClose() {
        if (batchInFlight) {
            // The submitted batch cannot be undone; close once the reply (or the timeout) arrives.
            closeWhenSettled = true;
            return;
        }
        if (hasDraft()) {
            discardDrafts();
        }
        closeNow();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (batchInFlight) {
                closeWhenSettled = true;
                return true;
            }
            if (!hasDraft()) {
                closeNow();
                return true;
            }
            if (!escapeArmed) {
                escapeArmed = true;
                status = Component.translatable(KEY + "discard_confirm");
                return true;
            }
            discardDrafts();
            closeNow();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ---------------------------------------------------------------- snapshot handling

    public void receive(TuningSnapshotPayload next) {
        snapshot = next;
        boolean answersThisBatch = next.requestId() != 0 && batchInFlight && next.requestId() == batchRequestId;
        if (answersThisBatch) {
            batchInFlight = false;
            boolean localOk = true;
            if ("saved".equals(next.message())) {
                pending.clear();
                drafts.clear();
                invalid.clear();
                rejected.clear();
                sourceDrafts.clear();
                localOk = applyLocalDrafts();
                status = Component.translatable(KEY + (localOk ? "saved" : "local_save_failed"));
            } else {
                if (!next.message().isEmpty()) {
                    status = Component.translatable(KEY + next.message());
                }
                TuningOption rejectedOption = TuningOption.byId(next.acknowledged());
                if (rejectedOption != null && pending.containsKey(rejectedOption)) {
                    rejected.add(rejectedOption);
                }
                // A rejection keeps every draft (server and local) exactly as staged.
            }
            if (closeWhenSettled) {
                closeWhenSettled = false;
                if (localOk) {
                    closeNow();
                    return;
                }
                // A local switch failed to persist: stay open so the draft is not lost silently.
            }
        } else if (next.requestId() != 0) {
            // Stale acknowledgement: never let it clear or apply the current drafts.
        } else if (!next.message().isEmpty()) {
            status = Component.translatable(KEY + next.message());
        }
        refreshRowsFromSnapshot();
        refreshControls();
    }

    private void refreshRowsFromSnapshot() {
        updating = true;
        for (Row row : rows) {
            if (row.option == null) {
                continue;
            }
            if (pending.containsKey(row.option) || invalid.contains(row.option) || rejected.contains(row.option)) {
                if (rejected.contains(row.option) && row.input != null) {
                    row.input.setTextColor(0xFFFF7777);
                }
                continue;
            }
            if (row.checkbox != null && row.checkbox.selected() != (snapshot.value(row.option) == 1.0D)) {
                row.checkbox.onPress();
            }
            if (row.input != null) {
                row.input.setValue(row.option.format(snapshot.value(row.option)));
                drafts.remove(row.option);
            } else {
                drafts.remove(row.option);
            }
        }
        updating = false;
        refreshLocalRows();
    }

    private void refreshLocalRows() {
        updating = true;
        for (Row row : rows) {
            if (row.localKey == null || row.checkbox == null) {
                continue;
            }
            if (localDrafts.containsKey(row.localKey)) {
                continue;
            }
            if (row.checkbox.selected() != localCurrent(row.localKey)) {
                row.checkbox.onPress();
            }
        }
        updating = false;
    }

    private void refreshControls() {
        for (Row row : rows) {
            boolean loaded = row.localKey != null ? localLoaded(row.localKey) : available(row.option);
            for (AbstractWidget widget : row.widgets) {
                widget.active = loaded && !batchInFlight;
            }
        }
        for (TabWidget tab : tabWidgets) {
            tab.button().active = !tab.current() && !batchInFlight;
        }
        if (confirm != null) {
            confirm.active = canConfirm();
        }
        if (cancel != null) {
            cancel.setMessage(Component.translatable(hasDraft() ? KEY + "cancel" : "gui.done"));
        }
    }

    @Override
    public void tick() {
        age++;
        if (batchInFlight && age - sentAt > BATCH_TIMEOUT_TICKS) {
            batchInFlight = false;
            status = Component.translatable(KEY + "timeout");
            if (closeWhenSettled) {
                closeWhenSettled = false;
                closeNow();
                return;
            }
        }
        refreshLocalRows();
        refreshControls();
    }

    // ---------------------------------------------------------------- navigation

    private void openSection(TuningOption.Section next) {
        if (batchInFlight) {
            return;
        }
        section = next;
        scroll = 0;
        rebuildWidgets();
    }

    void showSection(TuningOption.Section next) {
        section = next;
        scroll = 0;
    }

    private void openPerfChecklist() {
        if (batchInFlight) {
            return;
        }
        // Drafts live in this instance; the child screen keeps the parent, so nothing is lost.
        minecraft.setScreen(new PerfChecklistScreen(this));
    }

    private void openSpyglassSources() {
        if (batchInFlight) {
            return;
        }
        minecraft.setScreen(new SpyglassSourceScreen(this));
    }

    // ---------------------------------------------------------------- source-page bridge

    /** Current staged value for a namespace, or {@code null} when the row follows the server. */
    Boolean sourceDraft(String namespace) {
        return sourceDrafts.get(namespace);
    }

    /** Stages one source switch; a toggle back to the server value removes the draft. */
    void stageSource(String namespace, boolean enabled, boolean serverEnabled) {
        escapeArmed = false;
        if (enabled == serverEnabled) {
            sourceDrafts.remove(namespace);
        } else {
            sourceDrafts.put(namespace, enabled);
        }
        updateStatus();
        refreshControls();
    }

    // ---------------------------------------------------------------- layout / render

    private int maxScroll() { return Math.max(0, contentHeight - (listBottom - listTop)); }

    private void positionRows() {
        for (Row row : rows) {
            int y = listTop + row.offset - scroll;
            for (AbstractWidget widget : row.widgets) {
                widget.setY(y);
                widget.visible = y >= listTop && y + widget.getHeight() <= listBottom;
                if (!widget.visible) {
                    widget.setFocused(false);
                }
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseY >= listTop && mouseY <= listBottom) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (vertical * 30)));
            positionRows();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && maxScroll() > 0 && mouseX >= left + panelWidth - 6
                && mouseX <= left + panelWidth && mouseY >= listTop && mouseY <= listBottom) {
            draggingScrollbar = true;
            dragScrollbar(mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (draggingScrollbar && button == 0) {
            dragScrollbar(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingScrollbar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragScrollbar(double mouseY) {
        int track = listBottom - listTop;
        int thumb = Math.max(16, track * track / contentHeight);
        scroll = Math.max(0, Math.min(maxScroll(),
                (int) Math.round((mouseY - listTop - thumb / 2.0D) * maxScroll() / (track - thumb))));
        positionRows();
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(graphics);
        graphics.fill(left, 4, left + panelWidth, listBottom + 4, 0xE0181818);
        graphics.drawCenteredString(font, title, width / 2, 14, 0xFFFFFFFF);
        drawLegend(graphics);
        graphics.enableScissor(left, listTop, left + panelWidth, listBottom);
        for (Row row : rows) {
            int y = listTop + row.offset - scroll;
            int labelX = left + (row.checkbox != null ? 32 : 8);
            if (row.checkbox == null) {
                for (int i = 0; i < row.label.size(); i++) {
                    graphics.drawString(font, row.label.get(i), labelX, y + 4 + i * 10, 0xFFFFFFFF);
                }
            }
            int badgeY = row.badgeAbove ? y + row.topHeight : y + 4;
            graphics.drawString(font, row.badge, row.badgeX, badgeY, row.localKey != null ? LOCAL_COLOR : SERVER_COLOR);
            int descriptionY = y + row.descriptionOffset;
            for (int i = 0; i < row.description.size(); i++) {
                graphics.drawString(font, row.description.get(i), left + 8, descriptionY + i * 10, 0xFFAAAAAA);
            }
            graphics.fill(left + 8, y + row.height - 4, left + panelWidth - 8, y + row.height - 3, 0xFF383838);
        }
        graphics.disableScissor();
        for (var renderable : renderables) {
            renderable.render(graphics, mouseX, mouseY, partialTick);
        }
        if (maxScroll() > 0) {
            int track = listBottom - listTop;
            int thumb = Math.max(16, track * track / contentHeight);
            int thumbTop = listTop + scroll * (track - thumb) / maxScroll();
            graphics.fill(left + panelWidth - 3, thumbTop, left + panelWidth, thumbTop + thumb, 0xFFAAAAAA);
        }
        var statusLines = font.split(status, panelWidth);
        for (int i = 0; i < Math.min(2, statusLines.size()); i++) {
            graphics.drawCenteredString(font, statusLines.get(i), width / 2, height - 52 + i * 10, 0xFFFFFFFF);
        }
    }

    private void drawLegend(GuiGraphics graphics) {
        Component server = badge(false);
        Component local = badge(true);
        int x = left + 8;
        graphics.drawString(font, server, x, 26, SERVER_COLOR);
        x += font.width(server) + 14;
        graphics.drawString(font, local, x, 26, LOCAL_COLOR);
    }

    // ---------------------------------------------------------------- presence checks

    private static boolean hasSkyTimeTraceApi() {
        var core = ModList.get().getModFileById("dimblend");
        // Older core jars share the same version string; check the optional public API before loading the bridge.
        return core != null && Files.isRegularFile(core.getFile().findResource("dimblend", "api", "SkyTimeTraceTuning.class"));
    }

    private static boolean hasBandRiftApi() {
        var core = ModList.get().getModFileById("dimblend");
        return core != null && Files.isRegularFile(
                core.getFile().findResource("dimblend", "api", "BandRiftVisualTuning.class"));
    }

    /** One top-bar tab: a lang key, what pressing it does, and whether it is the page on show. */
    private record NavigationButton(String key, Runnable action, boolean current) {
    }

    private record TabWidget(Button button, boolean current) {
    }

    private static final class Row {
        final TuningOption option;
        final String localKey;
        final int offset;
        final int height;
        final int topHeight;
        final int descriptionOffset;
        final boolean badgeAbove;
        final int badgeX;
        final List<FormattedCharSequence> label;
        final List<FormattedCharSequence> description;
        final Component badge;
        final List<AbstractWidget> widgets = new ArrayList<>();
        EditBox input;
        Checkbox checkbox;
        boolean defaultValue;

        Row(TuningOption option, String localKey, int offset, int topHeight,
            List<FormattedCharSequence> description, boolean badgeAbove, int badgeX,
            List<FormattedCharSequence> label, Component badge) {
            this.option = option;
            this.localKey = localKey;
            this.offset = offset;
            this.topHeight = topHeight;
            this.badgeAbove = badgeAbove;
            this.badgeX = badgeX;
            this.label = label;
            this.description = description;
            this.badge = badge;
            this.descriptionOffset = topHeight + 4 + (badgeAbove ? 10 : 0);
            this.height = descriptionOffset + description.size() * 10 + 10;
        }
    }
}
