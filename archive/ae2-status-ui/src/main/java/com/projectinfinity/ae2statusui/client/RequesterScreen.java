package com.projectinfinity.ae2statusui.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import com.projectinfinity.ae2statusui.compat.JeiCompat;
import com.projectinfinity.ae2statusui.logic.AmountText;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import com.projectinfinity.ae2statusui.logic.RequesterUndo.Change;
import com.projectinfinity.ae2statusui.logic.RequesterView;
import com.projectinfinity.ae2statusui.net.RequesterList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Every request of the ME Requesters in range, as one A to Z list: on/off, keep, batch and status, edited in place
 * or in bulk. JEI's lists stay at both sides, and an ingredient dragged onto the panel starts a new one. Opened from the Crafting Status screen, which stays open behind it.
 * Nothing is sent without a click or Enter; the server checks every edit again.
 */
public class RequesterScreen extends Screen {
    private static final int PANEL = 0xF01B1B26;
    private static final int BORDER = 0xFF3C3C54;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int DIM = 0xFF9A9AA8;
    private static final int GREY = 0xFF6E6E7A;
    private static final int GREEN = 0xFF55FF55;
    private static final int AMBER = 0xFFFFAA00;
    private static final int RED = 0xFFFF5555;
    private static final int SELECT = 0xFF35507A;
    private static final int FIELD_TEXT = 0xE0E0E0;

    private static final int MARGIN = 8;
    private static final int MAX_W = 460;
    private static final int NARROW_W = 390; // below this: no Stock column, a status dot, one filter button
    private static final int JEI_SIDE = 50; // JEI 15.56 hides a list with less than this beside the panel
    private static final long CONFIRM_MS = 4000;
    private static final int[] CHIP_W = {48, 80, 76, 50}; // All, Problems, Crafting, Off

    private final StatusScreen parent;
    private final Session session;
    private final CraftingCPUMenu menu;
    private final boolean jeiAvailable = ModList.get().isLoaded("jei");

    // the snapshot on screen
    @Nullable
    private RequesterList list;
    private RequesterView<AEKey> view = new RequesterView<>(List.of());
    private final Map<RequesterView.Id, RequesterList.Row> rows = new HashMap<>();
    private final Map<RequesterView.Id, RequesterList.Requester> requesters = new HashMap<>();
    private List<RequesterView.Entry<AEKey>> shown = new ArrayList<>();
    private final Map<AEKey, String> nameCache = new HashMap<>();
    private int usedRequesters;
    @Nullable
    private AEKey onlyKey; // the duplicate badge's filter

    /** Selected rows with the key hash each had when picked, so a slot that changed item drops out. */
    private final Map<RequesterView.Id, Integer> selected = new HashMap<>();
    @Nullable
    private RequesterView.Id anchor;

    // inline edit of one Keep or Batch cell
    @Nullable
    private RequesterView.Id editId;
    private Op editOp = Op.SET_KEEP;
    private String editText = "";

    // the request being added: what was dropped, until Enter or Cancel
    @Nullable
    private AEKey addKey;
    private boolean addDuplicateOk;
    private boolean jeiDragging; // an ingredient that can be dropped here is on the mouse

    /** The bulk Apply or Remove waiting for its second click: what would be sent. */
    private List<Change<AEKey>> armed = List.of();
    private boolean armedRemove;
    private long armedUntilMs;

    private final Set<Integer> heldKeys = new HashSet<>(); // so that key repeat never confirms anything
    private boolean draggingBar;
    private double dragGrab;

    // widgets
    private EditBox searchBox;
    private EditBox editBox;
    private EditBox bulkKeep;
    private EditBox bulkBatch;
    private EditBox addKeep;
    private EditBox addBatch;
    private Button backButton;
    private final Button[] chips = new Button[4];
    private Button cycleButton;
    private Button onButton;
    private Button offButton;
    private Button applyButton;
    private Button removeButton;
    private Button clearButton;
    private Button cancelAddButton;

    // geometry (set in layout())
    private int px, py, pw, ph, rowH, listTop, listBottom, footY;
    private int nameRight, stockX, keepX, batchX, statusX, fieldW;
    private boolean narrow;

    public RequesterScreen(StatusScreen parent, Session session) {
        super(Component.literal("Requesters"));
        this.parent = parent;
        this.session = session;
        this.menu = session.menu;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void removed() {
        stopEdit(); // an unsent edit is reverted
        disarm();
        heldKeys.clear();
        draggingBar = false;
        jeiDragging = false;
    }

    // ---------------------------------------------------------------- widgets and layout

    @Override
    protected void init() {
        editId = null;
        heldKeys.clear();
        searchBox = box(searchBox, "Search", "Search items, @mod...", 64);
        searchBox.setValue(RequesterState.search);
        searchBox.setResponder(s -> {
            RequesterState.search = s;
            RequesterState.scroll = 0;
            refilter();
        });
        backButton = button("Back", b -> onClose());
        backButton.setTooltip(Tooltip.create(Component.literal("Back to Crafting Status (Esc).")));
        for (RequesterView.Filter f : RequesterView.Filter.values()) {
            chips[f.ordinal()] = button("", b -> setFilter(f));
        }
        cycleButton = button("", b -> setFilter(RequesterView.Filter.values()[
                (RequesterState.filter.ordinal() + 1) % RequesterView.Filter.values().length]));
        onButton = button("On", b -> setSelectedOn(true));
        offButton = button("Off", b -> setSelectedOn(false));
        removeButton = button("Remove", b -> removeSelected());
        clearButton = button("Clear", b -> clearSelection());
        bulkKeep = box(bulkKeep, "Keep for selected", "Keep", 24);
        bulkBatch = box(bulkBatch, "Batch for selected", "Batch", 24);
        applyButton = button("Apply", b -> applySelected());
        addKeep = box(addKeep, "Keep", "Keep", 24);
        addBatch = box(addBatch, "Batch", "Batch", 24);
        addKeep.setResponder(s -> addDuplicateOk = false);
        addBatch.setResponder(s -> addDuplicateOk = false);
        cancelAddButton = button("Cancel", b -> endAdd());
        editBox = box(null, "Value", "", 24);
        layout();
        setFocused(searchBox);
    }

    private EditBox box(@Nullable EditBox old, String label, String hint, int maxLength) {
        EditBox box = new EditBox(font, 0, 0, 40, 16, Component.literal(label));
        box.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY));
        box.setMaxLength(maxLength);
        if (old != null) {
            box.setValue(old.getValue());
        }
        return addRenderableWidget(box);
    }

    private Button button(String label, Button.OnPress press) {
        return addRenderableWidget(Button.builder(Component.literal(label), press).bounds(0, 0, 40, 16).build());
    }

    private static void place(net.minecraft.client.gui.components.AbstractWidget w, boolean visible, int x, int y,
                              int width) {
        w.visible = visible;
        w.setX(x);
        w.setY(y);
        w.setWidth(width);
    }

    /** Positions everything for the current size and mode. */
    private void layout() {
        pw = Math.min(width - 2 * MARGIN, MAX_W);
        if (jeiAvailable) { // centred, with room for JEI's lists at both sides
            int side = Mth.clamp(width * 18 / 100, 80, 160);
            pw = Math.min(pw, Math.max(width - 2 * side, Math.min(250, width - 2 * JEI_SIDE)));
        }
        px = (width - pw) / 2;
        py = MARGIN;
        ph = height - 2 * MARGIN;
        narrow = pw < NARROW_W;
        rowH = height < 270 ? 18 : 20;
        if (selected.isEmpty()) {
            blankBulk(); // also when a filter or a new snapshot emptied it
        }
        boolean adding = addKey != null;
        boolean bulk = !adding && !selected.isEmpty();
        listTop = py + 56;
        listBottom = py + ph - 14 - (adding || bulk ? 40 : 0);
        footY = listBottom + 3;

        int right = px + pw - 8; // the scrollbar is right of this
        fieldW = narrow ? 40 : 52;
        statusX = right - (narrow ? 8 : 80);
        batchX = statusX - 4 - fieldW;
        keepX = batchX - 4 - fieldW;
        stockX = narrow ? keepX : keepX - 4 - 40;
        nameRight = stockX - 4;

        int top = py + 4;
        place(backButton, true, px + pw - 4 - 40, top, 40);

        int second = py + 23;
        int chipsW = narrow ? 92 : CHIP_W[0] + CHIP_W[1] + CHIP_W[2] + CHIP_W[3] + 9;
        int searchW = pw - 12 - chipsW;
        place(searchBox, true, px + 4, second, searchW);
        int x = px + 8 + searchW;
        for (int i = 0; i < chips.length; i++) {
            place(chips[i], !narrow, x, second, CHIP_W[i]);
            x += CHIP_W[i] + 3;
        }
        place(cycleButton, narrow, px + 8 + searchW, second, 92);

        int rowB = footY + 20;
        int r = px + pw - 4;
        place(clearButton, bulk, r - 34, footY, 34);
        place(removeButton, bulk, r - 34 - 3 - 52, footY, 52);
        place(offButton, bulk, r - 34 - 3 - 52 - 3 - 26, footY, 26);
        place(onButton, bulk, r - 34 - 3 - 52 - 3 - 26 - 3 - 24, footY, 24);
        place(bulkKeep, bulk, px + 4, rowB, 50);
        place(bulkBatch, bulk, px + 57, rowB, 50);
        place(applyButton, bulk, px + 110, rowB, 76);

        place(cancelAddButton, adding, r - 46, footY, 46);
        place(addKeep, adding, px + 4, rowB, 56);
        place(addBatch, adding, px + 63, rowB, 56);

        int editRow = editId == null ? -1 : indexOf(editId);
        if (editRow < 0) {
            editId = null;
            editBox.visible = false;
        } else {
            place(editBox, true, editOp == Op.SET_KEEP ? keepX : batchX, rowY(editRow) + (rowH - 16) / 2, fieldW);
        }
        if (getFocused() instanceof EditBox box && !box.visible) {
            setFocused(null);
        }
    }

    // ---------------------------------------------------------------- data

    private String nameOf(@Nullable AEKey key) {
        return key == null ? "(unknown item)" : nameCache.computeIfAbsent(key, k -> k.getDisplayName().getString());
    }

    private static int perUnit(@Nullable AEKey key) {
        return key == null ? 1 : key.getAmountPerUnit();
    }

    private static String exact(@Nullable AEKey key, long amount) {
        return key == null ? Long.toString(amount) : key.formatAmount(amount, AmountFormat.FULL);
    }

    /**
     * Takes over a new snapshot; not while a cell is being edited, so that nothing moves under the field.
     *
     * @param overRow the mouse is over a row
     */
    private void sync(boolean overRow) {
        RequesterList latest = RequesterState.list();
        if (latest != list && editId == null) {
            list = latest;
            RequesterState.showing();
            rows.clear();
            requesters.clear();
            List<RequesterView.Entry<AEKey>> entries = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            for (RequesterList.Row r : list == null ? List.<RequesterList.Row>of() : list.rows()) {
                if (r.requester() < 0 || r.requester() >= list.requesters().size()) {
                    continue;
                }
                RequesterList.Requester q = list.requesters().get(r.requester());
                RequesterView.Id id = new RequesterView.Id(q.dim().toString(), q.pos().asLong(), r.slot());
                RequesterStatus status = r.status(q.online());
                entries.add(new RequesterView.Entry<>(id, r.key(), nameOf(r.key()),
                        r.key() == null ? "" : r.key().getModId(), status, status.problem(r.calcMs()), r.on()));
                rows.put(id, r);
                requesters.put(id, q);
                used.add(r.requester());
            }
            usedRequesters = used.size();
            view = new RequesterView<>(entries);
            // While rows are picked or aimed at, none leaves or enters a status chip's list by itself.
            if (RequesterState.filter != RequesterView.Filter.ALL && (overRow || !selected.isEmpty())
                    && RequesterState.added() == null) {
                show(view.still(shown.stream().map(RequesterView.Entry::id).collect(Collectors.toSet())));
            } else {
                refilter();
            }
        }
        RequesterView.Id added = RequesterState.added();
        if (added != null && editId == null && rows.containsKey(added)) {
            if (indexOf(added) < 0) { // the search or filter hides it
                onlyKey = null;
                RequesterState.filter = RequesterView.Filter.ALL;
                searchBox.setValue("");
                refilter();
            }
            layout();
            scrollTo(indexOf(added));
            RequesterState.shownAdded();
        }
    }

    private void refilter() {
        show(view.shown(RequesterState.filter, RequesterState.search, onlyKey));
    }

    private void show(List<RequesterView.Entry<AEKey>> entries) {
        shown = entries;
        RequesterView.retainShown(selected.keySet(), shown);
        selected.entrySet().removeIf(e -> rows.get(e.getKey()).keyHash() != e.getValue());
    }

    private void setFilter(RequesterView.Filter f) {
        RequesterState.filter = f;
        RequesterState.scroll = 0;
        refilter();
    }

    private int indexOf(RequesterView.Id id) {
        for (int i = 0; i < shown.size(); i++) {
            if (shown.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private long current(RequesterView.Id id, Op op, RequesterList.Row r) {
        long snapshot = switch (op) {
            case SET_KEEP -> r.keep();
            case SET_BATCH -> r.batch();
            default -> r.on() ? 1 : 0;
        };
        return RequesterState.value(id, op, snapshot);
    }

    private Change<AEKey> set(RequesterView.Id id, Op op, long value) {
        RequesterList.Row r = rows.get(id);
        return Change.set(op, id.dim(), id.pos(), id.slot(), r.keyHash(), current(id, op, r), value);
    }

    // ---------------------------------------------------------------- edits

    private void startEdit(RequesterView.Id id, Op op) {
        stopEdit();
        RequesterList.Row r = rows.get(id);
        scrollTo(indexOf(id));
        editId = id;
        editOp = op;
        editText = AmountText.edit(current(id, op, r), perUnit(r.key()));
        editBox.setValue(editText);
        layout();
        setFocused(editBox);
        editBox.moveCursorToEnd();
        editBox.setHighlightPos(0);
    }

    /** Closes the cell editor without sending anything. */
    private void stopEdit() {
        if (editId == null) {
            return;
        }
        editId = null;
        editBox.visible = false;
        if (getFocused() == editBox) {
            setFocused(null);
        }
    }

    /** Sends the edited value if it changed. False if the text is not a usable amount. */
    private boolean commitEdit() {
        RequesterList.Row r = rows.get(editId);
        if (!editBox.getValue().equals(editText)) {
            OptionalLong value = amountIn(editBox, editOp, r.key());
            if (value.isEmpty()) {
                RequesterState.say("Not a usable amount, so nothing was sent.", true);
                return false;
            }
            if (value.getAsLong() != current(editId, editOp, r)) {
                RequesterState.send(List.of(set(editId, editOp, value.getAsLong())));
            }
        }
        stopEdit();
        return true;
    }

    private void tabEdit(boolean back) {
        int i = indexOf(editId);
        Op op = editOp;
        if (!commitEdit()) {
            return;
        }
        Op next = op == Op.SET_KEEP ? Op.SET_BATCH : Op.SET_KEEP;
        if (back ? op == Op.SET_KEEP : op == Op.SET_BATCH) {
            i += back ? -1 : 1;
        }
        if (i >= 0 && i < shown.size()) {
            startEdit(shown.get(i).id(), next);
        }
    }

    private static OptionalLong amountIn(EditBox box, Op op, @Nullable AEKey key) {
        OptionalLong value = AmountText.parse(box.getValue(), perUnit(key));
        return value.isPresent() && RequesterState.valid(op, value.getAsLong()) ? value : OptionalLong.empty();
    }

    private void toggle(RequesterView.Id id) {
        RequesterState.send(List.of(set(id, Op.SET_ON, current(id, Op.SET_ON, rows.get(id)) == 0 ? 1 : 0)));
    }

    /** Selected rows in list order. */
    private List<RequesterView.Id> selection() {
        return shown.stream().map(RequesterView.Entry::id).filter(selected::containsKey).toList();
    }

    private void setSelectedOn(boolean on) {
        disarm();
        long value = on ? 1 : 0;
        List<Change<AEKey>> changes = new ArrayList<>();
        for (RequesterView.Id id : selection()) {
            if (current(id, Op.SET_ON, rows.get(id)) != value) {
                changes.add(set(id, Op.SET_ON, value));
            }
        }
        if (changes.isEmpty()) {
            RequesterState.say("The selected requests are already " + (on ? "on." : "off."), false);
        } else {
            RequesterState.send(changes);
        }
    }

    private void applySelected() {
        List<Change<AEKey>> changes = new ArrayList<>();
        Set<RequesterView.Id> touched = new HashSet<>();
        for (RequesterView.Id id : selection()) {
            RequesterList.Row r = rows.get(id);
            for (Op op : new Op[]{Op.SET_KEEP, Op.SET_BATCH}) {
                EditBox box = op == Op.SET_KEEP ? bulkKeep : bulkBatch;
                if (box.getValue().isBlank()) {
                    continue;
                }
                OptionalLong value = amountIn(box, op, r.key());
                if (value.isEmpty()) {
                    disarm();
                    RequesterState.say("Not a usable amount for " + nameOf(r.key()) + "; nothing was sent.", true);
                    return;
                }
                if (value.getAsLong() != current(id, op, r)) {
                    changes.add(set(id, op, value.getAsLong()));
                    touched.add(id);
                }
            }
        }
        if (changes.isEmpty()) {
            disarm();
            RequesterState.say("Nothing to change: type a new Keep or Batch.", false);
        } else if (confirmed(changes, false)) {
            RequesterState.send(changes);
            blankBulk();
        } else {
            applyButton.setMessage(Component.literal("Apply to " + touched.size() + "?"));
            RequesterState.say("Click Apply again to change " + touched.size() + " requests.", false);
        }
    }

    private void removeSelected() {
        List<Change<AEKey>> changes = new ArrayList<>();
        for (RequesterView.Id id : selection()) {
            RequesterList.Row r = rows.get(id);
            // What the client decoded can differ from the server's item; an undo must not add that one instead.
            AEKey key = r.key() != null && RequesterList.keyHash(r.key()) == r.keyHash() ? r.key() : null;
            changes.add(Change.remove(id.dim(), id.pos(), id.slot(), r.keyHash(), key,
                    current(id, Op.SET_KEEP, r), current(id, Op.SET_BATCH, r), current(id, Op.SET_ON, r) != 0));
        }
        if (changes.isEmpty()) {
            return;
        }
        if (confirmed(changes, true)) {
            RequesterState.send(changes);
            selected.clear();
        } else {
            RequesterState.say("Click Remove or press Delete again to remove " + changes.size() + ".", true);
        }
    }

    /** True on the second time for exactly the same changes within 4 s; otherwise arms them. */
    private boolean confirmed(List<Change<AEKey>> changes, boolean remove) {
        long now = System.currentTimeMillis();
        boolean yes = now < armedUntilMs && armedRemove == remove && armed.equals(changes);
        armed = yes ? List.of() : changes;
        armedRemove = remove;
        armedUntilMs = yes ? 0 : now + CONFIRM_MS;
        return yes;
    }

    private void disarm() {
        armed = List.of();
        armedUntilMs = 0;
    }

    private void clearSelection() {
        selected.clear();
        anchor = null;
        disarm();
        blankBulk();
    }

    /** A Keep or Batch typed for one selection must not be applied to another. */
    private void blankBulk() {
        bulkKeep.setValue("");
        bulkBatch.setValue("");
    }

    private void clickSelect(int i) {
        RequesterView.Id id = shown.get(i).id();
        disarm();
        int from = anchor == null ? -1 : indexOf(anchor);
        if (hasShiftDown() && from >= 0) {
            if (!hasControlDown()) {
                selected.clear();
            }
            for (int j = Math.min(from, i); j <= Math.max(from, i); j++) {
                select(shown.get(j).id());
            }
            return;
        }
        if (!hasControlDown()) {
            selected.clear();
            blankBulk();
            select(id);
        } else if (selected.remove(id) == null) {
            select(id);
        }
        anchor = id;
    }

    private void select(RequesterView.Id id) {
        selected.put(id, rows.get(id).keyHash());
    }

    // ---------------------------------------------------------------- add (also called by JeiCompat)

    private void endAdd() {
        addKey = null;
        addDuplicateOk = false;
        addKeep.setValue("");
        addBatch.setValue("");
    }

    /** The panel, for JEI: its lists go outside this, and a drag can be dropped anywhere on it. */
    public Rect2i panelArea() {
        return new Rect2i(px, py, pw, ph);
    }

    /** JEI started or ended a drag of something that can be dropped here. */
    public void jeiDragging(boolean dragging) {
        jeiDragging = dragging;
    }

    /** An ingredient was dropped on the panel. Nothing is sent until Enter. */
    public void dropped(AEKey key) {
        if (!RequesterState.fits(key)) {
            RequesterState.say("That item's data is too large to request.", true);
            return;
        }
        stopEdit();
        clearSelection();
        addKey = key;
        addDuplicateOk = false;
        layout();
        setFocused(addKeep);
    }

    private void confirmAdd() {
        if (addKey == null) {
            return;
        }
        OptionalLong keep = amountIn(addKeep, Op.SET_KEEP, addKey);
        OptionalLong batch = amountIn(addBatch, Op.SET_BATCH, addKey);
        if (keep.isEmpty() || batch.isEmpty()) {
            RequesterState.say("Type a usable Keep and Batch first.", true);
            setFocused(keep.isEmpty() ? addKeep : addBatch);
            return;
        }
        int same = view.sameKey(addKey);
        if (same > 0 && !addDuplicateOk) {
            addDuplicateOk = true;
            RequesterState.say("Already requested (" + same + "). Press Enter again to add another.", true);
            return;
        }
        RequesterState.send(List.of(Change.addFirstFree(RequesterList.keyHash(addKey), addKey, keep.getAsLong(),
                batch.getAsLong(), true)));
        endAdd();
    }

    // ---------------------------------------------------------------- scrolling

    private double maxScroll() {
        return Math.max(0, shown.size() * rowH - (listBottom - listTop));
    }

    private int rowY(int i) {
        return listTop + i * rowH - (int) RequesterState.scroll;
    }

    /** Brings row i fully into view. */
    private void scrollTo(int i) {
        if (i >= 0) {
            RequesterState.scroll = Mth.clamp(RequesterState.scroll, (i + 1) * rowH - (listBottom - listTop), i * rowH);
            RequesterState.scroll = Mth.clamp(RequesterState.scroll, 0, maxScroll());
        }
    }

    private int knobH() {
        int track = listBottom - listTop;
        return Math.min(track, Math.max(12, (int) (track * (track / (double) (shown.size() * rowH)))));
    }

    private void dragTo(double my) {
        double travel = listBottom - listTop - knobH();
        RequesterState.scroll = travel > 0 ? Mth.clamp((my - dragGrab - listTop) / travel, 0, 1) * maxScroll() : 0;
    }

    private int rowAt(double mx, double my) {
        if (mx < px || mx >= px + pw - 8 || my < listTop || my >= listBottom) {
            return -1;
        }
        int i = (int) ((my - listTop + (int) RequesterState.scroll) / rowH);
        return i >= 0 && i < shown.size() ? i : -1;
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        session.tick(now); // keep the status screen's history going while it is hidden
        RequesterState.poll(menu, now);
        layout();
        sync(rowAt(mouseX, mouseY) >= 0);
        layout();
        if (list != null) { // not before, so the remembered scroll survives the wait for the server
            RequesterState.scroll = Mth.clamp(RequesterState.scroll, 0, maxScroll());
        }
        if (now >= armedUntilMs) {
            disarm();
        }
        refreshWidgets();

        renderBackground(gg); // no full-screen fill after this: JEI draws its list on the background
        gg.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, BORDER);
        gg.fill(px, py, px + pw, py + ph, PANEL);
        renderHeader(gg);
        renderList(gg, mouseX, mouseY, now);
        renderFooter(gg, now);
        if (jeiDragging) { // only the hint line lights up; the whole panel still takes the drop
            gg.fill(px, py + ph - 14, px + pw, py + ph, 0x6013C90A);
        }

        super.render(gg, mouseX, mouseY, partialTick);

        if (editId == null && !draggingBar) {
            renderRowTooltip(gg, mouseX, mouseY, now);
        }
    }

    private void refreshWidgets() {
        String[] labels = {"All", "Problems", "Crafting", "Off"};
        for (RequesterView.Filter f : RequesterView.Filter.values()) {
            String label = labels[f.ordinal()] + " " + view.count(f);
            boolean on = f == RequesterState.filter;
            chips[f.ordinal()].setMessage(Component.literal(on ? "[" + label + "]" : label));
            if (on) {
                cycleButton.setMessage(Component.literal(label));
            }
        }
        if (armed.isEmpty() || armedRemove) {
            applyButton.setMessage(Component.literal("Apply"));
        }
        removeButton.setMessage(!armed.isEmpty() && armedRemove
                ? Component.literal("Confirm?").withStyle(ChatFormatting.RED) : Component.literal("Remove"));

        if (editId != null) {
            tint(editBox, amountIn(editBox, editOp, rows.get(editId).key()).isPresent());
        }
        Set<AEKey> units = new HashSet<>(); // one key of each unit size in the selection
        Set<Integer> sizes = new HashSet<>();
        for (RequesterView.Id id : selected.keySet()) {
            AEKey key = rows.get(id).key();
            if (key != null && sizes.add(perUnit(key))) {
                units.add(key);
            }
        }
        tint(bulkKeep, bulkKeep.getValue().isBlank()
                || units.stream().allMatch(k -> amountIn(bulkKeep, Op.SET_KEEP, k).isPresent()));
        tint(bulkBatch, bulkBatch.getValue().isBlank()
                || units.stream().allMatch(k -> amountIn(bulkBatch, Op.SET_BATCH, k).isPresent()));
        tint(addKeep, addKeep.getValue().isBlank() || amountIn(addKeep, Op.SET_KEEP, addKey).isPresent());
        tint(addBatch, addBatch.getValue().isBlank() || amountIn(addBatch, Op.SET_BATCH, addKey).isPresent());
    }

    private static void tint(EditBox box, boolean valid) {
        box.setTextColor(valid ? FIELD_TEXT : RED);
    }

    private String clip(String s, int maxWidth) {
        if (font.width(s) <= maxWidth) {
            return s;
        }
        if (maxWidth < font.width("...")) {
            return font.plainSubstrByWidth(s, Math.max(0, maxWidth));
        }
        return font.plainSubstrByWidth(s, maxWidth - font.width("...")) + "...";
    }

    private void right(GuiGraphics gg, String s, int x, int w, int y, int colour) {
        String t = clip(s, w);
        gg.drawString(font, t, x + w - font.width(t), y, colour, false);
    }

    private void renderHeader(GuiGraphics gg) {
        int room = backButton.getX() - 6 - (px + 6);
        gg.drawString(font, "Requesters", px + 6, py + 8, TEXT, false);
        if (list != null) {
            String summary = list.truncated() ? "List too large, showing the first " + list.rows().size()
                    : view.all().size() + " requests, " + usedRequesters + " of " + list.requesters().size()
                    + " requesters used";
            int x = px + 6 + font.width("Requesters") + 8;
            gg.drawString(font, clip(summary, room - (x - px - 6)), x, py + 8, list.truncated() ? AMBER : DIM, false);
        }
        int y = py + 43;
        gg.drawString(font, "On", px + 6, y, DIM, false);
        gg.drawString(font, clip(onlyKey == null ? "Item (A-Z)" : "Only " + nameOf(onlyKey), nameRight - px - 40),
                px + 40, y, onlyKey == null ? DIM : AMBER, false);
        if (!narrow) {
            right(gg, "Stock", stockX, 40, y, DIM);
            gg.drawString(font, "Status", statusX, y, DIM, false);
        }
        right(gg, "Keep", keepX, fieldW, y, DIM);
        right(gg, "Batch", batchX, fieldW, y, DIM);
        gg.fill(px, py + 54, px + pw, py + 55, BORDER);
    }

    private void renderList(GuiGraphics gg, int mx, int my, long now) {
        String empty = list == null ? "Waiting for the server..."
                : list.inRange() == 0 ? "No requesters on this network"
                : view.all().isEmpty() ? (jeiAvailable ? "No requests yet: drag one here from JEI" : "No requests yet")
                : shown.isEmpty() ? "Nothing matches" : null;
        if (empty != null) {
            gg.drawString(font, clip(empty, pw - 16), px + 8, listTop + 6, GREY, false);
            return;
        }
        int hover = rowAt(mx, my);
        gg.enableScissor(px, listTop, px + pw, listBottom);
        for (int i = Math.max(0, (int) RequesterState.scroll / rowH); i < shown.size() && rowY(i) < listBottom; i++) {
            renderRow(gg, shown.get(i), rowY(i), i, i == hover, now);
        }
        gg.disableScissor();
        if (maxScroll() > 0) {
            int knobY = listTop + (int) ((listBottom - listTop - knobH()) * (RequesterState.scroll / maxScroll()));
            gg.fill(px + pw - 6, listTop, px + pw - 2, listBottom, 0xFF2A2A38);
            gg.fill(px + pw - 6, knobY, px + pw - 2, knobY + knobH(), draggingBar ? 0xFF9A9ABA : 0xFF6A6A88);
        }
    }

    private void renderRow(GuiGraphics gg, RequesterView.Entry<AEKey> e, int y, int i, boolean hover, long now) {
        RequesterView.Id id = e.id();
        RequesterList.Row r = rows.get(id);
        RequesterState.Flash flash = RequesterState.flash(id, now);
        int bg = flash != null ? (flash.bad() ? 0xFF6B1F1F : 0xFF1F5A2F)
                : selected.containsKey(id) ? SELECT
                : hover ? 0xFF303046 : i % 2 == 0 ? 0xFF22222E : 0xFF1E1E29;
        gg.fill(px + 1, y, px + pw - 8, y + rowH - 1, bg);
        int ty = y + (rowH - 8) / 2;
        boolean removing = RequesterState.pending(id, Op.REMOVE);

        boolean on = current(id, Op.SET_ON, r) != 0;
        int by = y + (rowH - 12) / 2;
        gg.fill(px + 6, by, px + 18, by + 12, RequesterState.pending(id, Op.SET_ON) ? GREY : DIM);
        gg.fill(px + 7, by + 1, px + 17, by + 11, 0xFF101018);
        if (on) {
            gg.fill(px + 9, by + 3, px + 15, by + 9, RequesterState.pending(id, Op.SET_ON) ? GREY : GREEN);
        }

        if (r.key() != null) {
            AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, px + 20, y + (rowH - 16) / 2, r.key());
        }
        int same = e.key() == null ? 0 : view.sameKey(e.key());
        int nameW = nameRight - (px + 40);
        if (same > 1) {
            String badge = "x" + same;
            gg.drawString(font, badge, nameRight - font.width(badge), ty, AMBER, false);
            nameW -= font.width(badge) + 3;
        }
        gg.drawString(font, clip(e.name(), nameW), px + 40, ty, removing || !on ? DIM : TEXT, false);

        int unit = perUnit(r.key());
        long keep = current(id, Op.SET_KEEP, r);
        if (!narrow) {
            String stock = r.stock() < 0 ? "?" : AmountText.format(r.stock(), unit);
            right(gg, stock, stockX, 40, ty, r.stock() >= 0 && r.stock() < keep ? AMBER : TEXT);
        }
        if (!id.equals(editId) || editOp != Op.SET_KEEP) {
            right(gg, AmountText.format(keep, unit), keepX, fieldW, ty,
                    removing || RequesterState.pending(id, Op.SET_KEEP) ? GREY : TEXT);
        }
        if (!id.equals(editId) || editOp != Op.SET_BATCH) {
            right(gg, AmountText.format(current(id, Op.SET_BATCH, r), unit), batchX, fieldW, ty,
                    removing || RequesterState.pending(id, Op.SET_BATCH) ? GREY : TEXT);
        }
        int colour = colour(e.status());
        if (narrow) {
            gg.fill(statusX + 1, ty + 1, statusX + 7, ty + 7, colour);
        } else {
            gg.drawString(font, clip(e.status().label(r.on(), r.calcMs()), 80), statusX, ty, colour, false);
        }
    }

    private static int colour(RequesterStatus s) {
        return switch (s) {
            case CRAFTING, EXPORTING -> GREEN;
            case CALCULATING, NO_FREE_CPU -> AMBER;
            case OFFLINE, NO_PATTERN, MISSING, CPU_TOO_SMALL -> RED;
            case OFF -> GREY;
            case CHECKING, STOCKED, WAITING -> DIM;
        };
    }

    private void renderFooter(GuiGraphics gg, long now) {
        if (addKey != null) {
            int room = cancelAddButton.getX() - 6 - (px + 6);
            AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, px + 6, footY, addKey);
            gg.drawString(font, clip("New: " + nameOf(addKey), room - 20), px + 26, footY + 4, TEXT, false);
            gg.drawString(font, clip("Enter = add", pw - 127), px + 123, footY + 24, DIM, false);
        } else if (!selected.isEmpty()) {
            int room = onButton.getX() - 4 - (px + 6);
            String text = selected.size() + " selected";
            if (font.width(text) > room) {
                text = String.valueOf(selected.size());
            }
            gg.drawString(font, text, px + 6, footY + 4, TEXT, false);
        }

        int y = py + ph - 11;
        int room = pw - 12;
        if (list != null && list.outOfRange() > 0) {
            String far = list.outOfRange() + " more out of range";
            gg.drawString(font, far, px + pw - 6 - font.width(far), y, DIM, false);
            room -= font.width(far) + 8;
        }
        String message = RequesterState.message(now);
        if (!message.isEmpty()) {
            gg.drawString(font, clip(message, room), px + 6, y, RequesterState.messageBad() ? AMBER : GREEN, false);
        } else {
            String hint = onlyKey != null ? "Esc shows all rows again."
                    : (jeiAvailable ? "Drag from JEI to add. " : "") + "Click a name to select. Shift/Ctrl = more.";
            gg.drawString(font, clip(hint, room), px + 6, y, GREY, false);
        }
    }

    // ---------------------------------------------------------------- tooltips

    private void renderRowTooltip(GuiGraphics gg, int mx, int my, long now) {
        int i = rowAt(mx, my);
        if (i < 0) {
            return;
        }
        RequesterView.Entry<AEKey> e = shown.get(i);
        RequesterList.Row r = rows.get(e.id());
        List<Component> tip = new ArrayList<>();
        RequesterState.Flash flash = RequesterState.flash(e.id(), now);
        if (flash != null && flash.bad()) {
            add(tip, "Not changed: " + flash.text(), ChatFormatting.RED);
        }
        if (mx < px + 20) {
            add(tip, current(e.id(), Op.SET_ON, r) != 0 ? "On: click to turn off" : "Off: click to turn on",
                    ChatFormatting.WHITE);
            if (r.raw().locked()) {
                add(tip, "Off stops new starts, but this job can start another if stock is still below Keep. "
                        + "Lower Keep or cancel the job to stop it.", ChatFormatting.YELLOW);
            }
        } else if (mx < px + 38 && jeiAvailable && r.key() != null) {
            add(tip, nameOf(r.key()), ChatFormatting.WHITE);
            add(tip, "Click: JEI recipes", ChatFormatting.GRAY);
        } else if (onBadge(e, mx)) {
            add(tip, view.sameKey(e.key()) + " requests for " + e.name(), ChatFormatting.YELLOW);
            for (RequesterView.Entry<AEKey> other : view.all()) {
                if (e.key().equals(other.key()) && tip.size() < 12) {
                    RequesterList.Row o = rows.get(other.id());
                    add(tip, "Keep " + exact(o.key(), o.keep()) + ", batch " + exact(o.key(), o.batch()) + ", at "
                            + position(other.id()) + (o.on() ? "" : " (off)"), ChatFormatting.WHITE);
                }
            }
            add(tip, "Click: show only these", ChatFormatting.GRAY);
        } else if (mx >= statusX) {
            explain(tip, e, r);
            if (e.status() == RequesterStatus.CRAFTING && menu instanceof CraftingStatusMenu) {
                add(tip, "Click: show the job", ChatFormatting.GRAY);
            }
        } else {
            RequesterList.Requester q = requesters.get(e.id());
            add(tip, e.name(), ChatFormatting.WHITE);
            add(tip, "Stock: " + (r.stock() < 0 ? "?" : exact(r.key(), r.stock())), ChatFormatting.GRAY);
            add(tip, "Keep: " + exact(r.key(), current(e.id(), Op.SET_KEEP, r)), ChatFormatting.GRAY);
            add(tip, "Batch: " + exact(r.key(), current(e.id(), Op.SET_BATCH, r)), ChatFormatting.GRAY);
            add(tip, (q.name().isEmpty() ? "ME Requester" : q.name()) + ", slot " + (e.id().slot() + 1) + " of "
                    + q.slots(), ChatFormatting.GRAY);
            add(tip, q.dim() + " at " + position(e.id()), ChatFormatting.GRAY);
            explain(tip, e, r);
        }
        gg.renderComponentTooltip(font, tip, mx, my);
    }

    private static String position(RequesterView.Id id) {
        BlockPos p = BlockPos.of(id.pos());
        return p.getX() + ", " + p.getY() + ", " + p.getZ();
    }

    private void explain(List<Component> tip, RequesterView.Entry<AEKey> e, RequesterList.Row r) {
        add(tip, e.status().label(r.on(), r.calcMs()) + ": " + switch (e.status()) {
            case OFFLINE -> "the requester is not active (no power or channel).";
            case CRAFTING -> r.on() ? "a job for this request is running."
                    : "this job can start another if stock is still below Keep.";
            case EXPORTING -> "the result is being stored in the network.";
            case OFF -> "this request is turned off.";
            case CHECKING -> "the server has not counted the stock yet.";
            case STOCKED -> "stock is at or above Keep.";
            case NO_PATTERN -> "below Keep, and nothing on the network can craft or emit it.";
            case MISSING -> "the last calculation was missing ingredients.";
            case NO_FREE_CPU -> "no crafting CPU was free to take the job.";
            case CPU_TOO_SMALL -> "no crafting CPU is large enough for this batch.";
            case CALCULATING -> "AE2 is planning the craft.";
            case WAITING -> "below Keep, not started yet.";
        }, ChatFormatting.WHITE);
        if (e.status() == RequesterStatus.MISSING) {
            for (RequesterList.Missing m : r.missing()) {
                add(tip, "  " + exact(m.key(), m.amount()) + " x " + nameOf(m.key()), ChatFormatting.RED);
            }
        }
    }

    private void add(List<Component> tip, String text, ChatFormatting colour) {
        for (net.minecraft.network.chat.FormattedText line : font.getSplitter()
                .splitLines(text, 260, net.minecraft.network.chat.Style.EMPTY)) {
            tip.add(Component.literal(line.getString()).withStyle(colour));
        }
    }

    private boolean onBadge(RequesterView.Entry<AEKey> e, double mx) {
        return e.key() != null && view.sameKey(e.key()) > 1 && mx < nameRight
                && mx >= nameRight - font.width("x" + view.sameKey(e.key()));
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (editId != null && !editBox.isMouseOver(mx, my)) {
            stopEdit(); // clicking elsewhere reverts
        }
        if (super.mouseClicked(mx, my, button)) {
            if (getFocused() instanceof Button) {
                setFocused(null); // a focused button would take the next Enter or Space
            }
            return true;
        }
        setFocused(null);
        if (button != 0) {
            return false;
        }
        if (maxScroll() > 0 && mx >= px + pw - 8 && mx < px + pw && my >= listTop && my < listBottom) {
            int knobY = listTop + (int) ((listBottom - listTop - knobH()) * (RequesterState.scroll / maxScroll()));
            dragGrab = my >= knobY && my < knobY + knobH() ? my - knobY : knobH() / 2.0;
            draggingBar = true;
            dragTo(my);
            return true;
        }
        int i = rowAt(mx, my);
        if (i < 0) {
            return false;
        }
        RequesterView.Entry<AEKey> e = shown.get(i);
        RequesterList.Row r = rows.get(e.id());
        if (mx < px + 20) {
            toggle(e.id());
        } else if (mx < px + 38 && jeiAvailable && r.key() != null) {
            JeiCompat.showRecipes(r.key());
        } else if (mx >= keepX && mx < keepX + fieldW) {
            startEdit(e.id(), Op.SET_KEEP);
        } else if (mx >= batchX && mx < batchX + fieldW) {
            startEdit(e.id(), Op.SET_BATCH);
        } else if (mx >= statusX) {
            if (e.status() == RequesterStatus.CRAFTING && menu instanceof CraftingStatusMenu && r.key() != null) {
                if (parent.selectJobOf(r.key(), r.batch())) {
                    onClose();
                } else {
                    RequesterState.say("No CPU is crafting this now.", false);
                }
            }
        } else if (onBadge(e, mx)) {
            onlyKey = e.key();
            RequesterState.scroll = 0;
            refilter();
        } else if (mx < nameRight + (narrow ? 0 : 44)) {
            endAdd(); // selecting rows puts the unsent new request away
            clickSelect(i);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingBar) {
            dragTo(my);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (draggingBar && button == 0) {
            draggingBar = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (editId == null) { // the list stays put under an open field
            RequesterState.scroll = Mth.clamp(RequesterState.scroll - delta * 2 * rowH, 0, maxScroll());
        }
        return true;
    }

    private void escape() {
        if (editId != null) {
            stopEdit();
        } else if (addKey != null) {
            endAdd();
        } else if (getFocused() instanceof EditBox) {
            setFocused(null);
        } else if (onlyKey != null) {
            onlyKey = null;
            refilter();
        } else if (!selected.isEmpty()) {
            clearSelection();
        } else {
            onClose();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean repeat = !heldKeys.add(keyCode);
        boolean enter = keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER;
        EditBox typing = getFocused() instanceof EditBox box && box.isFocused() ? box : null;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            escape();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            if (editId != null) {
                tabEdit(hasShiftDown());
            } else if (typing == bulkKeep || typing == bulkBatch) {
                setFocused(typing == bulkKeep ? bulkBatch : bulkKeep);
            } else if (typing == addKeep || typing == addBatch) {
                setFocused(typing == addKeep ? addBatch : addKeep);
            }
            return true; // never let Tab walk onto the buttons
        }
        if (enter) {
            if (!repeat) {
                if (editId != null) {
                    commitEdit();
                } else if (typing == bulkKeep || typing == bulkBatch) {
                    applySelected();
                } else if (typing == addKeep || typing == addBatch) {
                    confirmAdd();
                }
            }
            return true;
        }
        if (typing != null) {
            typing.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (isSelectAll(keyCode)) {
            endAdd();
            disarm();
            shown.forEach(e -> select(e.id()));
        } else if (keyCode == GLFW.GLFW_KEY_SPACE && !selected.isEmpty()) {
            if (!repeat) {
                setSelectedOn(selection().stream().anyMatch(id -> current(id, Op.SET_ON, rows.get(id)) == 0));
            }
        } else if (keyCode == GLFW.GLFW_KEY_DELETE && !selected.isEmpty()) {
            if (!repeat) {
                removeSelected();
            }
        } else if (keyCode == GLFW.GLFW_KEY_Z && hasControlDown() && !hasShiftDown() && !hasAltDown()) {
            if (!repeat) {
                RequesterState.undo();
            }
        } else {
            return false;
        }
        return true;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        heldKeys.remove(keyCode);
        return super.keyReleased(keyCode, scanCode, modifiers);
    }
}
