package com.projectinfinity.ae2statusui.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.SwitchGuisPacket;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import com.projectinfinity.ae2statusui.compat.ExtendedAePlusCompat;
import com.projectinfinity.ae2statusui.compat.JeiCompat;
import com.projectinfinity.ae2statusui.logic.CraftTree;
import com.projectinfinity.ae2statusui.logic.CpuStall;
import com.projectinfinity.ae2statusui.logic.JobRecord;
import com.projectinfinity.ae2statusui.logic.Row;
import com.projectinfinity.ae2statusui.logic.PushWhy;
import com.projectinfinity.ae2statusui.logic.Stall;
import com.projectinfinity.ae2statusui.net.ClockReply;
import com.projectinfinity.ae2statusui.net.LocateQuery;
import com.projectinfinity.ae2statusui.net.Net;
import com.projectinfinity.ae2statusui.net.TreeReply;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Large, resizable replacement for AE2's Crafting Status / Crafting CPU screens.
 * Plain Screen (not AbstractContainerScreen/AEBaseScreen) on purpose: other addons' mixins on those
 * classes do not apply to it. It reuses the same menu and the same client actions as AE2's screen.
 */
public class StatusScreen extends Screen implements MenuAccess<CraftingCPUMenu> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BG = 0xE0101018;
    private static final int PANEL = 0xF01B1B26;
    private static final int BORDER = 0xFF3C3C54;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int DIM = 0xFF9A9AA8;
    private static final int GREY = 0xFF6E6E7A;
    private static final int GREEN = 0xFF55FF55;
    private static final int AMBER = 0xFFFFAA00;
    private static final int RED = 0xFFFF5555;
    private static final int SELECT = 0xFF35507A;

    private static final int CPU_ENTRY_H = 36;
    private static final int ROW_H = 20;
    private static final int UPDATE_BANNER_H = 16;
    private static final int HEADER_H = 56;
    private static final int TH_H = 14;
    private static final int PAD = 6;
    private static final long CANCEL_CONFIRM_MS = 4000;

    private enum CpuFilter {
        ALL("All"), BUSY("Busy"), IDLE("Idle");

        final String label;

        CpuFilter(String label) {
            this.label = label;
        }
    }

    /** Table columns that can be clicked to sort once. */
    private enum Col { SERIAL, ITEM, CRAFTING, SCHEDULED, STORED, CHANGED, STATUS }

    /** Smooth scrolling helper: wheel moves the target, the position eases toward it each frame. */
    private static final class Smooth {
        double pos;
        double target;

        void wheel(double delta, double step, double max) {
            target = Mth.clamp(target - delta * step, 0, Math.max(0, max));
        }

        void update(double dtSec, double max) {
            target = Mth.clamp(target, 0, Math.max(0, max));
            pos += (target - pos) * Math.min(1.0, dtSec * 16.0);
            if (Math.abs(target - pos) < 0.2) {
                pos = target;
            }
            pos = Mth.clamp(pos, 0, Math.max(0, max));
        }
    }

    private final Session session;
    private final CraftingCPUMenu menu;
    @Nullable
    private final CraftingStatusMenu statusMenu;
    /** Our own server-side search when the server has it, else ExtendedAE Plus's. */
    private final boolean serverLocate = Net.serverHasLocate();
    private final boolean locateAvailable = serverLocate || ModList.get().isLoaded(ExtendedAePlusCompat.MOD_ID);
    private final boolean jeiAvailable = ModList.get().isLoaded("jei");
    /** Only a server that has this mod can say which item needs which. */
    private final boolean treeAvailable = Net.serverHasTree();

    private static final int TREE_ROW_H = 18;
    private static final int TREE_INDENT = 14;
    private static final int TREE_HEAD_H = 34;
    @Nullable
    private TreeState tree;
    private List<CraftTree.Node<AEKey>> treeNodes = new ArrayList<>();
    private List<CraftTree.Node<AEKey>> treeShown = new ArrayList<>(); // treeNodes under the search and hide filters
    private String tableSearch = ""; // the table's search text, put back when the tree closes
    private final Smooth treeScroll = new Smooth();

    private CpuFilter cpuFilter = CpuFilter.ALL;
    private boolean hideFinished = true;
    private String search = "";
    private Col sortCol = Col.SERIAL;
    private boolean sortAsc = true;
    private long cancelArmedUntilMs;
    private long cancelSentMs;
    private long locateSentMs;
    private String locateName = "";
    private String locateError = "";

    private final Smooth cpuScroll = new Smooth();
    private final Smooth rowScroll = new Smooth();
    private boolean updateBannerShown; // the layout leaves room for the update banner
    private boolean draggingRows;
    private double dragGrab; // where on the knob the mouse holds it, in pixels from the knob's top
    private long lastFrameNanos = System.nanoTime();

    private final Map<AEKey, String> nameCache = new HashMap<>();
    private List<Row<AEKey>> visible = new ArrayList<>();

    // widgets
    private EditBox searchBox;
    @Nullable
    private Button calcButton; // on a server with the Calculating screen
    @Nullable
    private Button requestersButton; // shown while an ME Requester is in range
    private Button cancelButton;
    private Button hideButton;
    private final List<Button> filterButtons = new ArrayList<>();

    // geometry (set in layout())
    private int cpuX, cpuY, cpuW, cpuH, cpuListY;
    private int jobX, jobW, headerY, bannerY, toolY, thY, tableY, tableBottom;
    private int colSerial, colName, colCraft, colSched, colStored, colChanged, colStatus, colLocate, colTree, tableRight;

    public StatusScreen(Session session, Component title) {
        super(title);
        this.session = session;
        this.menu = session.menu;
        this.statusMenu = menu instanceof CraftingStatusMenu s ? s : null;
    }

    private JobRecord<AEKey> rec() {
        return session.view();
    }

    @Override
    public CraftingCPUMenu getMenu() {
        return menu;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        // Same as AE2's container screens: tell the server the menu is closed.
        if (minecraft != null && minecraft.player != null) {
            minecraft.player.closeContainer();
        } else {
            super.onClose();
        }
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void init() {
        String keepSearch = searchBox != null ? searchBox.getValue() : search;
        filterButtons.clear();
        UpdateCheck.start();
        updateBannerShown = UpdateCheck.bannerVersion() != null;
        int m = 8;
        int left = m;
        int right = width - m;
        int top = m + (updateBannerShown ? UPDATE_BANNER_H + 4 : 0);
        int bottom = height - m;

        boolean cpuPanel = statusMenu != null;
        cpuX = left;
        cpuY = top;
        cpuW = cpuPanel ? Mth.clamp(width / 4, 150, 230) : 0;
        cpuH = bottom - top;
        cpuListY = cpuY + 26;
        jobX = cpuPanel ? cpuX + cpuW + PAD : left;
        jobW = right - jobX;
        headerY = top;
        bannerY = headerY + HEADER_H + 2;
        toolY = bannerY + 18;
        thY = toolY + 22;
        tableY = thY + TH_H;
        tableBottom = bottom;

        if (cpuPanel) {
            int bw = (cpuW - 8 - 8) / 3;
            int x = cpuX + 4;
            for (CpuFilter f : CpuFilter.values()) {
                Button b = Button.builder(filterLabel(f), btn -> {
                    cpuFilter = f;
                    cpuScroll.target = 0;
                    refreshFilterLabels();
                }).bounds(x, cpuY + 4, bw, 16).build();
                filterButtons.add(addRenderableWidget(b));
                x += bw + 4;
            }
        }

        // Header buttons (right aligned inside the header).
        int bx = jobX + jobW - 4;
        int by = headerY + 4;
        if (statusMenu != null) {
            bx -= 62;
            addRenderableWidget(Button.builder(Component.literal("Terminal"), b -> NetworkHandler.instance()
                            .sendToServer(SwitchGuisPacket.returnToParentMenu()))
                    .bounds(bx, by, 62, 16)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(
                            Component.literal("Back to the terminal (same as AE2's back tab).")))
                    .build());
            bx -= 4;
        }
        bx -= 76;
        addRenderableWidget(Button.builder(Component.literal("AE2 screen"), b -> ClientEvents.showOriginal(session))
                .bounds(bx, by, 76, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "Open the original AE2 screen (keeps other addons' extra features). Press "
                                + ClientEvents.TOGGLE_KEY.getTranslatedKeyMessage().getString()
                                + " there to come back.")))
                .build());
        bx -= 4 + 84;
        cancelButton = addRenderableWidget(Button.builder(Component.literal("Cancel job"), b -> onCancelClicked())
                .bounds(bx, by, 84, 16).build());

        // Bottom right of the header, on the Elapsed line; hidden until the server says a requester is in range.
        requestersButton = null;
        if (Net.serverHasRequesters()) {
            int w = jobW < 240 ? 28 : 68;
            requestersButton = addRenderableWidget(Button.builder(Component.literal(jobW < 240 ? "Req" : "Requesters"),
                            b -> minecraft.setScreen(new RequesterScreen(this, session)))
                    .bounds(jobX + jobW - 4 - w, headerY + 38, w, 16)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                            "The requests of the ME Requesters on this network: see, change and add them.")))
                    .build());
            requestersButton.visible = RequesterState.inRange(menu) > 0;
        }

        // On a server with the Calculating screen, its button goes at the right of this row; the search box gives
        // way so it always fits.
        boolean calcShown = Net.serverHasCalc() && minecraft != null;
        int calcX = jobX + jobW - 4 - 72;
        int searchW = Math.min(200, jobW / 2);
        if (calcShown) {
            searchW = Math.max(40, Math.min(searchW, calcX - 6 - 110 - 6 - (jobX + 2)));
        }
        searchBox = new EditBox(font, jobX + 2, toolY + 1, searchW, 16, Component.literal("Search"));
        searchBox.setHint(Component.literal("Search items..."));
        searchBox.setMaxLength(64);
        searchBox.setValue(keepSearch);
        searchBox.setResponder(s -> {
            search = s.toLowerCase(Locale.ROOT).trim();
            (tree != null ? treeScroll : rowScroll).target = 0;
        });
        search = keepSearch.toLowerCase(Locale.ROOT).trim();
        addRenderableWidget(searchBox);

        hideButton = addRenderableWidget(Button.builder(hideLabel(), b -> {
            hideFinished = !hideFinished;
            b.setMessage(hideLabel());
        }).bounds(searchBox.getX() + searchBox.getWidth() + 6, toolY, 110, 18).build());

        calcButton = null;
        if (calcShown) {
            calcButton = addRenderableWidget(Button.builder(Component.literal("Calculating"),
                            b -> minecraft.setScreen(new CalcScreen(this, session)))
                    .bounds(calcX, toolY, 72, 18)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                            "Every AE2 crafting calculation on the server, what failed and why, "
                                    + "and Cancel.")))
                    .build());
        }

        // Table columns, laid out from the right edge.
        tableRight = jobX + jobW - 6;
        int x = tableRight;
        if (locateAvailable) {
            x -= 22;
            colLocate = x;
        } else {
            colLocate = -1;
        }
        if (treeAvailable) {
            x -= 22;
            colTree = x;
        } else {
            colTree = -1;
        }
        x -= 118;
        colStatus = x;
        x -= 58;
        colChanged = x;
        x -= 56;
        colStored = x;
        x -= 56;
        colSched = x;
        x -= 56;
        colCraft = x;
        colSerial = jobX + 4;
        colName = jobX + 4 + 26;
        refreshFilterLabels();
        refreshButtons();
    }

    private Component hideLabel() {
        return Component.literal("Hide finished: " + (hideFinished ? "on" : "off"));
    }

    private Component filterLabel(CpuFilter f) {
        return Component.literal(f.label);
    }

    private void refreshFilterLabels() {
        CpuFilter[] all = CpuFilter.values();
        for (int i = 0; i < filterButtons.size(); i++) {
            String l = all[i].label;
            filterButtons.get(i).setMessage(Component.literal(all[i] == cpuFilter ? "[" + l + "]" : l));
        }
    }

    private void refreshButtons() {
        boolean armed = System.currentTimeMillis() < cancelArmedUntilMs;
        cancelButton.setMessage(armed ? Component.literal("Confirm cancel?").withStyle(net.minecraft.ChatFormatting.RED)
                : Component.literal("Cancel job"));
        cancelButton.active = rec().model.hasLiveRows() || selectedCpuBusy();
    }

    private void onCancelClicked() {
        long now = System.currentTimeMillis();
        if (now < cancelArmedUntilMs) {
            cancelArmedUntilMs = 0;
            cancelSentMs = now;
            LOGGER.info("[ae2statusui] cancel confirmed, sending cancelCrafting (selected CPU serial {})",
                    statusMenu != null ? statusMenu.getSelectedCpuSerial() : -1);
            menu.cancelCrafting();
        } else {
            cancelArmedUntilMs = now + CANCEL_CONFIRM_MS;
        }
        refreshButtons();
    }

    /** For the Requesters screen: selects the CPU that is crafting this item. False if none is. */
    boolean selectJobOf(AEKey key, long batch) {
        if (statusMenu == null) {
            return false;
        }
        CraftingStatusMenu.CraftingCpuListEntry found = null;
        for (CraftingStatusMenu.CraftingCpuListEntry e : statusMenu.cpuList.cpus()) {
            GenericStack job = e.currentJob();
            if (job != null && job.what().equals(key) && (found == null || job.amount() == batch)) {
                found = e; // of several jobs for the item, prefer one of the request's batch size
            }
        }
        if (found == null) {
            return false;
        }
        cpuFilter = CpuFilter.ALL;
        refreshFilterLabels();
        cpuScroll.target = Math.max(0, cpuEntries().indexOf(found)) * CPU_ENTRY_H; // clamped when drawn
        if (found.serial() != statusMenu.getSelectedCpuSerial()) {
            session.selectingOtherCpu();
        }
        statusMenu.selectCpu(found.serial());
        return true;
    }

    // ---------------------------------------------------------------- data helpers

    @Nullable
    private CraftingStatusMenu.CraftingCpuListEntry selectedCpu() {
        if (statusMenu == null) {
            return null;
        }
        int serial = statusMenu.getSelectedCpuSerial();
        for (CraftingStatusMenu.CraftingCpuListEntry e : statusMenu.cpuList.cpus()) {
            if (e.serial() == serial) {
                return e;
            }
        }
        return null;
    }

    private boolean selectedCpuBusy() {
        CraftingStatusMenu.CraftingCpuListEntry e = selectedCpu();
        return e != null && e.currentJob() != null;
    }

    /** CPUs in AE2 serial order (stable), filtered by the busy/idle/all buttons. */
    private List<CraftingStatusMenu.CraftingCpuListEntry> cpuEntries() {
        List<CraftingStatusMenu.CraftingCpuListEntry> out = new ArrayList<>();
        if (statusMenu == null) {
            return out;
        }
        for (CraftingStatusMenu.CraftingCpuListEntry e : statusMenu.cpuList.cpus()) {
            boolean busy = e.currentJob() != null;
            if (cpuFilter == CpuFilter.ALL || (cpuFilter == CpuFilter.BUSY) == busy) {
                out.add(e);
            }
        }
        out.sort(Comparator.comparingInt(CraftingStatusMenu.CraftingCpuListEntry::serial));
        return out;
    }

    private String nameOf(AEKey key) {
        return nameCache.computeIfAbsent(key, k -> k.getDisplayName().getString());
    }

    private Component cpuName(CraftingStatusMenu.CraftingCpuListEntry e) {
        return e.name() != null ? e.name() : Component.literal("CPU #" + e.serial());
    }

    private void refreshVisible() {
        visible = new ArrayList<>();
        for (Row<AEKey> r : rec().model.rows()) {
            if (hideFinished && r.active == 0 && r.pending == 0) { // done, or only stored
                continue;
            }
            if (!matchesSearch(r.key)) {
                continue;
            }
            visible.add(r);
        }
    }

    private boolean matchesSearch(AEKey key) {
        return search.isEmpty() || nameOf(key).toLowerCase(Locale.ROOT).contains(search)
                || key.getModId().toLowerCase(Locale.ROOT).contains(search);
    }

    private double rowMaxScroll() {
        return visible.size() * ROW_H - (tableBottom - tableY);
    }

    private double cpuMaxScroll(int count) {
        return count * CPU_ENTRY_H - (cpuY + cpuH - cpuListY - 2);
    }

    // ---------------------------------------------------------------- formatting

    private static String duration(long ms) {
        long s = Math.max(0, ms) / 1000;
        if (s < 60) {
            return s + "s";
        }
        if (s < 3600) {
            return (s / 60) + "m " + String.format("%02d", s % 60) + "s";
        }
        return (s / 3600) + "h " + String.format("%02d", (s % 3600) / 60) + "m";
    }

    private static String amount(AEKey key, long amount) {
        return key.formatAmount(amount, AmountFormat.SLOT);
    }

    private String clip(String s, int maxWidth) {
        if (font.width(s) <= maxWidth) {
            return s;
        }
        return font.plainSubstrByWidth(s, Math.max(0, maxWidth - font.width("..."))) + "...";
    }

    private static int statusColour(Stall.Status s) {
        return switch (s) {
            case MOVING -> GREEN;
            case TRICKLING -> AMBER;
            case OUT_IN_MACHINE, WAITING_TO_PUSH -> RED;
            case STORED, WATCHING -> DIM;
            case DONE -> GREY;
        };
    }

    private static String statusWord(Stall.Status s) {
        return switch (s) {
            case MOVING -> "Moving";
            case TRICKLING -> "Trickling";
            case OUT_IN_MACHINE -> "Out in machine, no return";
            case WAITING_TO_PUSH -> "Waiting to push";
            case STORED -> "In stock";
            case WATCHING -> "Watching";
            case DONE -> "Done";
        };
    }

    private static String statusHint(Stall.Status s) {
        return switch (s) {
            case MOVING -> "Counts are changing.";
            case TRICKLING -> "Changes in small bursts with long gaps: back-pressure or a slow machine.";
            case OUT_IN_MACHINE ->
                    "Crafting > 0 and unchanged for a long time: the machine may be stuck, or its output is not routed back to the network.";
            case WAITING_TO_PUSH ->
                    "Scheduled > 0, nothing sent, unchanged. The server has not said why (it needs this mod 0.6.2 or later): check its ingredients, then its machine.";
            case STORED -> "Already in the CPU; nothing left to craft for this item.";
            case WATCHING ->
                    "First seen this long ago and no change watched yet: the last real change may be much older.";
            case DONE -> "Finished. Stays greyed until the job ends.";
        };
    }

    /**
     * The server's reason, for a row that has crafts still to send, or one partly sent; else null.
     */
    @Nullable
    private ClockReply.Why whyFor(Row<AEKey> r, long nowMs) {
        if (r.finished || r.pending <= 0 && r.active <= 0) {
            return null;
        }
        ClockReply.Why w = session.why(selectedSerial(), r.key, nowMs);
        return w != null && (r.pending > 0 || w.why() == PushWhy.CLEARING) ? w : null;
    }

    /** Whether the reason replaces the guessed status; see {@link PushWhy#showsOnRow}. */
    private static boolean showsWhy(Row<AEKey> r, long nowMs, @Nullable ClockReply.Why w) {
        return w != null && w.why().showsOnRow(r.active, r.pending, r.known, nowMs - r.lastChangeMs);
    }

    /** True if the job is still going to make this item, so a row missing it just has to wait. */
    private boolean beingCrafted(AEKey key) {
        for (Row<AEKey> row : rec().model.rows()) {
            if (!row.finished && (row.active > 0 || row.pending > 0) && row.key.equals(key)) {
                return true;
            }
        }
        return false;
    }

    private String whyWord(ClockReply.Why w) {
        if (w.why() == PushWhy.MISSING_INPUT && w.other() != null) {
            return (beingCrafted(w.other()) ? "Waiting for " : "Missing ") + nameOf(w.other());
        }
        return w.why().label();
    }

    /** Amber for waits that clear up by themselves, red for ones that need a look. */
    private int whyColour(ClockReply.Why w) {
        boolean waits = w.why().passing() || w.why() == PushWhy.UNCHECKED
                || w.why() == PushWhy.MISSING_INPUT && w.other() != null && beingCrafted(w.other());
        return waits ? AMBER : RED;
    }

    private List<String> whyDetails(ClockReply.Why w) {
        List<String> out = new ArrayList<>();
        if (w.why() == PushWhy.MISSING_INPUT && w.other() != null) {
            out.add("Short " + w.other().formatAmount(w.shortBy(), AmountFormat.FULL) + " " + nameOf(w.other())
                    + " for one craft.");
            out.add(beingCrafted(w.other()) ? "This job is still making it: look at that row."
                    : "This job is not making it any more. Add some to the network, or cancel and request again.");
        } else {
            out.addAll(wrap(w.why().hint(), 260));
            if (w.why() == PushWhy.WONT_TAKE && w.other() != null) {
                out.add("Will not take: " + nameOf(w.other()));
            }
            if (w.why() == PushWhy.CLEARING && w.other() != null) {
                out.add("Still to go in: " + nameOf(w.other()));
            }
        }
        if (w.machine() != null && w.pos() != null) {
            out.add((w.why() == PushWhy.MISSING_INPUT ? "Goes to: " : "At: ") + w.machine().getString() + " ("
                    + w.pos().getX() + ", " + w.pos().getY() + ", " + w.pos().getZ() + ")");
        }
        return out;
    }

    private static int changedColour(Stall.Colour c) {
        return switch (c) {
            case GREEN -> GREEN;
            case AMBER -> AMBER;
            case RED -> RED;
        };
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        long nowNs = System.nanoTime();
        double dt = Math.min(0.1, (nowNs - lastFrameNanos) / 1e9);
        lastFrameNanos = nowNs;
        long nowMs = System.currentTimeMillis();

        if ((UpdateCheck.bannerVersion() != null) != updateBannerShown) {
            // The check answered (or the banner was closed): redo the layout, keeping the search box focused if it was,
            // so typing doesn't fall through to the screen's key shortcuts.
            boolean typing = searchBox != null && searchBox.isFocused();
            rebuildWidgets();
            if (typing && searchBox != null) {
                setFocused(searchBox);
            }
        }
        session.tick(nowMs);
        refreshButtons();
        if (requestersButton != null) {
            RequesterState.pollSummary(menu, nowMs);
            requestersButton.visible = RequesterState.inRange(menu) > 0;
        }
        refreshVisible();
        List<CraftingStatusMenu.CraftingCpuListEntry> cpus = cpuEntries();
        cpuScroll.update(dt, cpuMaxScroll(cpus.size()));
        rowScroll.update(dt, rowMaxScroll());

        renderBackground(gg);
        if (statusMenu != null) {
            renderCpuPanel(gg, cpus, mouseX, mouseY, nowMs);
        }
        renderUpdateBanner(gg, mouseX, mouseY);
        renderHeader(gg, nowMs);
        renderBanner(gg, nowMs);
        renderNotes(gg, nowMs);
        updateTree(nowMs);
        if (tree != null) {
            treeScroll.update(dt, treeMaxScroll());
            renderTree(gg, nowMs, mouseX, mouseY);
        } else {
            renderTable(gg, nowMs, mouseX, mouseY);
        }

        super.render(gg, mouseX, mouseY, partialTick); // widgets on top of the panels

        renderHoverTooltips(gg, cpus, nowMs, mouseX, mouseY);
    }

    private void panel(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, BORDER);
        gg.fill(x, y, x + w, y + h, PANEL);
    }

    private void renderCpuPanel(GuiGraphics gg, List<CraftingStatusMenu.CraftingCpuListEntry> cpus, int mx, int my,
                                long nowMs) {
        panel(gg, cpuX, cpuY, cpuW, cpuH);
        int listBottom = cpuY + cpuH - 2;
        gg.enableScissor(cpuX, cpuListY, cpuX + cpuW, listBottom);
        int selected = statusMenu.getSelectedCpuSerial();
        int y = cpuListY - (int) cpuScroll.pos;
        for (CraftingStatusMenu.CraftingCpuListEntry e : cpus) {
            if (y + CPU_ENTRY_H >= cpuListY && y <= listBottom) {
                int ex = cpuX + 3;
                int ew = cpuW - 6;
                boolean hover = mx >= ex && mx < ex + ew && my >= Math.max(y, cpuListY) && my < Math.min(y + CPU_ENTRY_H - 2, listBottom);
                gg.fill(ex, y, ex + ew, y + CPU_ENTRY_H - 2, e.serial() == selected ? SELECT : hover ? 0xFF2A2A3A : 0xFF222230);
                gg.drawString(font, clip(cpuName(e).getString(), ew - 60), ex + 4, y + 3, TEXT, false);
                String size = (e.storage() / 1024L) + "k" + (e.coProcessors() > 0 ? " +" + e.coProcessors() : "");
                gg.drawString(font, size, ex + ew - 4 - font.width(size), y + 3, DIM, false);
                GenericStack job = e.currentJob();
                if (job != null) {
                    AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, ex + 3, y + 13, job.what());
                    gg.drawString(font, clip(amount(job.what(), job.amount()) + " " + job.what().getDisplayName().getString(),
                            ew - 28), ex + 22, y + 13, TEXT, false);
                    long secs = e.elapsedTimeNanos() / 1_000_000L;
                    String prog = duration(secs) + "  " + (int) (e.progress() * 100) + "%";
                    gg.drawString(font, prog, ex + 22, y + 22, DIM, false);
                    CpuStall.State st = cpuState(e, nowMs);
                    gg.fill(ex, y, ex + 3, y + CPU_ENTRY_H - 2, cpuColour(st));
                    String shortReason = cpuShort(e, st, nowMs);
                    if (!shortReason.isEmpty()) {
                        gg.drawString(font, shortReason, ex + ew - 4 - font.width(shortReason), y + 22, cpuColour(st), false);
                    }
                    int barW = ew - 8;
                    gg.fill(ex + 4, y + CPU_ENTRY_H - 6, ex + 4 + barW, y + CPU_ENTRY_H - 3, 0xFF101018);
                    gg.fill(ex + 4, y + CPU_ENTRY_H - 6, ex + 4 + (int) (barW * Mth.clamp(e.progress(), 0f, 1f)),
                            y + CPU_ENTRY_H - 3, GREEN);
                } else {
                    gg.drawString(font, "Idle", ex + 22, y + 17, GREY, false);
                }
            }
            y += CPU_ENTRY_H;
        }
        gg.disableScissor();
        if (cpus.isEmpty()) {
            gg.drawString(font, "No CPUs match", cpuX + 8, cpuListY + 6, GREY, false);
        }
    }

    private CpuStall.State cpuState(CraftingStatusMenu.CraftingCpuListEntry e, long nowMs) {
        JobRecord<AEKey> r = session.cpuRecord(e.serial());
        long since = r != null ? nowMs - r.progressChangeMs : 0;
        return CpuStall.classify(e.currentJob() != null, e.progress(), e.elapsedTimeNanos() / 1_000_000L, since);
    }

    private static int cpuColour(CpuStall.State st) {
        return switch (st) {
            case OK -> GREEN;
            case SLOW -> AMBER;
            case STALLED, NO_PROGRESS -> RED;
            case IDLE -> GREY;
        };
    }

    private long sinceProgress(CraftingStatusMenu.CraftingCpuListEntry e, long nowMs) {
        JobRecord<AEKey> r = session.cpuRecord(e.serial());
        return r != null ? nowMs - r.progressChangeMs : 0;
    }

    /** "≥ " when the row's change time is only a lower bound (first sighting, or older than this sighting). */
    private String rowLowerBound(Row<AEKey> row, long sinceMs) {
        return !row.known ? "≥ " : lowerBound(rec(), row.lastChangeMs, sinceMs);
    }

    private String lowerBound(JobRecord<AEKey> r, long changeMs, long sinceMs) {
        return r != null && sinceMs >= 10_000 && r.isLowerBound(changeMs) ? "\u2265 " : "";
    }

    private static String clock(long epochMs) {
        java.time.LocalTime t = java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(epochMs),
                java.time.ZoneId.systemDefault());
        return String.format("%02d:%02d", t.getHour(), t.getMinute());
    }

    private String cpuShort(CraftingStatusMenu.CraftingCpuListEntry e, CpuStall.State st, long nowMs) {
        JobRecord<AEKey> r = session.cpuRecord(e.serial());
        long since = sinceProgress(e, nowMs);
        String lb = r != null ? lowerBound(r, r.progressChangeMs, since) : "";
        return switch (st) {
            case NO_PROGRESS -> "no progress in " + duration(e.elapsedTimeNanos() / 1_000_000L);
            case STALLED -> "stuck " + lb + duration(since);
            case SLOW -> "quiet " + lb + duration(since);
            default -> "";
        };
    }

    /** Tooltip lines explaining the CPU state. AE2 never sends the exact time of the last change. */
    private List<Component> cpuReasonLines(CraftingStatusMenu.CraftingCpuListEntry e, CpuStall.State st, long nowMs) {
        List<Component> out = new ArrayList<>();
        JobRecord<AEKey> r = session.cpuRecord(e.serial());
        long since = sinceProgress(e, nowMs);
        long ageMs = e.elapsedTimeNanos() / 1_000_000L;
        net.minecraft.ChatFormatting colour = switch (st) {
            case OK -> net.minecraft.ChatFormatting.GREEN;
            case SLOW -> net.minecraft.ChatFormatting.GOLD;
            default -> net.minecraft.ChatFormatting.RED;
        };
        String lb = r != null && r.isLowerBound(r.progressChangeMs) ? "at least " : "";
        switch (st) {
            case NO_PROGRESS -> out.add(Component.literal("No progress in " + duration(ageMs)
                    + ": still at 0% after the job's whole age.").withStyle(colour));
            case STALLED, SLOW -> out.add(Component.literal((st == CpuStall.State.STALLED ? "Stalled" : "Slow")
                    + " for " + lb + duration(since) + " (last change seen at "
                    + clock(nowMs - since) + ").").withStyle(colour));
            case OK -> out.add(Component.literal("Progress changed " + lb + duration(since) + " ago.")
                    .withStyle(colour));
            case IDLE -> {
            }
        }
        if (st != CpuStall.State.IDLE && ageMs > 0) {
            out.add(Component.literal(String.format("Average: %.2f%% per minute over %s.",
                    e.progress() * 100.0 / (ageMs / 60_000.0), duration(ageMs))));
            if (st != CpuStall.State.NO_PROGRESS && st != CpuStall.State.OK && r != null
                    && r.isLowerBound(r.progressChangeMs)) {
                out.add(Component.literal(r.serverTimesMs != 0
                        ? "The server started watching this job at " + clock(r.sightingStartMs)
                                + ", so this is a lower bound."
                        : "AE2 does not send the time of the last change, so this is a lower bound"
                                + " (it includes time this screen was closed).").withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        }
        return out;
    }

    private double elapsedMs(long nowMs, @Nullable CraftingStatusMenu.CraftingCpuListEntry cpu) {
        if (cpu != null && cpu.currentJob() != null) {
            return cpu.elapsedTimeNanos() / 1e6;
        }
        double base = rec().elapsedNanos / 1e6;
        return rec().model.hasLiveRows() ? base + Math.max(0, nowMs - rec().receivedAtMs) : base;
    }

    private void renderHeader(GuiGraphics gg, long nowMs) {
        panel(gg, jobX, headerY, jobW, HEADER_H);
        CraftingStatusMenu.CraftingCpuListEntry cpu = selectedCpu();
        int x = jobX + 6;
        GenericStack job = cpu != null ? cpu.currentJob() : null;
        if (job != null) {
            AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, x, headerY + 3, job.what());
            gg.drawString(font, clip("Crafting " + amount(job.what(), job.amount()) + " "
                    + job.what().getDisplayName().getString(), jobW - 270), x + 20, headerY + 8, TEXT, false);
        } else {
            String t = statusMenu != null ? (cpu != null ? cpuName(cpu).getString() + ": idle" : "No CPU selected")
                    : getTitle().getString();
            gg.drawString(font, clip(t, jobW - 270), x, headerY + 8, DIM, false);
        }

        // AE2 startItemCount is always Integer.MAX_VALUE and remaining is derived from the progress fraction,
        // so they are not real item totals: only the ratio is used.
        long start = rec().startItems;
        long remaining = rec().remainingItems;
        long done = Math.max(0, start - remaining);
        float progress = start > 0 ? Mth.clamp((float) ((double) done / (double) start), 0f, 1f)
                : (cpu != null ? Mth.clamp(cpu.progress(), 0f, 1f) : 0f);
        if (cpu != null && cpu.currentJob() != null) {
            progress = Mth.clamp(cpu.progress(), 0f, 1f); // the list value is the server's own fraction
        }
        int barX = jobX + 6;
        int barY = headerY + 25;
        int barW = jobW - 12;
        gg.fill(barX, barY, barX + barW, barY + 11, 0xFF101018);
        gg.fill(barX, barY, barX + (int) (barW * progress), barY + 11, 0xFF2E8B57);
        String ptxt = String.format("%.1f%%", progress * 100f);
        gg.drawString(font, ptxt, barX + barW / 2 - font.width(ptxt) / 2, barY + 2, TEXT, false);

        double elapsed = elapsedMs(nowMs, cpu);
        String eta = "ETA -";
        double elapsedForEta = rec().elapsedNanos / 1e6;
        if (remaining > 0 && done > 0 && elapsedForEta > 0 && rec().model.hasLiveRows()) {
            eta = "ETA " + duration((long) (elapsedForEta / Math.max(1, done) * remaining));
        }
        String line = "Elapsed " + duration((long) elapsed) + "    " + eta;
        // The line ends before the Requesters button when that is shown.
        int lineEnd = requestersButton != null && requestersButton.visible ? requestersButton.getX() - 4
                : Integer.MAX_VALUE;
        String warning = "Can't store items!";
        int warnX = barX + font.width(line) + 14;
        int lineX = barX;
        if (menu.isCantStoreItems()) {
            // The warning is shown nowhere else: if both don't fit, it comes first and the times get what is left.
            if (warnX + font.width(warning) > lineEnd) {
                warnX = barX;
                lineX = barX + font.width(warning) + 8;
            }
            gg.drawString(font, clip(warning, lineEnd - warnX), warnX, headerY + 41, RED, false);
        }
        if (lineX + font.width("...") < lineEnd) {
            gg.drawString(font, clip(line, lineEnd - lineX), lineX, headerY + 41, DIM, false);
        }
    }

    private static final int UPDATE_BANNER_Y = 8;

    private void renderUpdateBanner(GuiGraphics gg, int mx, int my) {
        String newer = UpdateCheck.bannerVersion();
        if (!updateBannerShown || newer == null) {
            return;
        }
        int x0 = 8;
        int x1 = width - 8;
        int y = UPDATE_BANNER_Y;
        boolean overClose = onUpdateClose(mx, my);
        boolean over = !overClose && onUpdateBanner(mx, my);
        gg.fill(x0, y, x1, y + UPDATE_BANNER_H, over ? 0xFF2F5A94 : 0xFF1F3F6B);
        String text = "Update available: AE2 Crafting Status UI " + newer + " (you have " + UpdateCheck.installedVersion()
                + "). Click here for the download page, then replace the old jar in your mods folder.";
        gg.drawString(font, clip(text, x1 - x0 - 26), x0 + 5, y + 4, 0xFFFFFFFF, false);
        gg.fill(x1 - 16, y + 1, x1 - 1, y + UPDATE_BANNER_H - 1, overClose ? 0xFF8A3030 : 0xFF2A3A55);
        gg.drawString(font, "x", x1 - 11, y + 3, 0xFFFFFFFF, false);
    }

    private boolean onUpdateBanner(double mx, double my) {
        return updateBannerShown && mx >= 8 && mx < width - 8 && my >= UPDATE_BANNER_Y && my < UPDATE_BANNER_Y + UPDATE_BANNER_H;
    }

    private boolean onUpdateClose(double mx, double my) {
        return onUpdateBanner(mx, my) && mx >= width - 8 - 16;
    }

    private void renderBanner(GuiGraphics gg, long nowMs) {
        if (!Stall.jobStalled(rec().model, nowMs)) {
            return;
        }
        gg.fill(jobX, bannerY, jobX + jobW, bannerY + 16, 0xFF6B1F1F);
        long idle = nowMs - rec().model.lastAnyChangeMs();
        StringBuilder sb = new StringBuilder("STALLED: nothing changed for ").append(duration(idle));
        List<String> blockers = blockers(nowMs);
        if (!blockers.isEmpty()) {
            // The rows that hold up the others, with the reason.
            sb.append(". Blocked at: ").append(String.join(", ", blockers));
        } else {
            sb.append(" (last server update ").append(duration(session.lastPacketAgeMs(nowMs)))
                    .append(" ago). Oldest stuck: ");
            List<Row<AEKey>> stuck = Stall.stuckRows(rec().model, nowMs, 4);
            for (int i = 0; i < stuck.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(nameOf(stuck.get(i).key));
            }
        }
        gg.drawString(font, clip(sb.toString(), jobW - 10), jobX + 5, bannerY + 4, 0xFFFFDDDD, false);
    }

    /** Stuck rows whose reason is not simply "waiting for another row of this job": at most 3. */
    private List<String> blockers(long nowMs) {
        List<String> out = new ArrayList<>();
        for (Row<AEKey> r : Stall.stuckRows(rec().model, nowMs, Integer.MAX_VALUE)) {
            ClockReply.Why w = whyFor(r, nowMs);
            if (w == null || r.active > 0 && w.why() != PushWhy.CLEARING || w.why() == PushWhy.READY
                    || w.why() == PushWhy.MISSING_INPUT && w.other() != null && beingCrafted(w.other())) {
                continue;
            }
            out.add(nameOf(r.key) + " (" + whyWord(w) + ")");
            if (out.size() == 3) {
                break;
            }
        }
        return out;
    }

    /** Short feedback next to the toolbar for actions whose result the server never reports back. */
    private void renderNotes(GuiGraphics gg, long nowMs) {
        int x = hideButton.getX() + hideButton.getWidth() + 8;
        int w = (calcButton != null ? calcButton.getX() : jobX + jobW) - x - 4;
        if (w < 60) {
            return;
        }
        long cancelAge = nowMs - cancelSentMs;
        if (cancelSentMs > 0 && cancelAge < 5000) {
            gg.drawString(font, clip("Cancel request sent to the server.", w), x, toolY + 5, GREEN, false);
            return;
        }
        long locateAge = nowMs - locateSentMs;
        if (serverLocate) {
            if (!locateError.isEmpty() && locateAge < 10000) {
                gg.drawString(font, clip(locateError, w), x, toolY + 5, RED, false);
            }
        } else if (locateSentMs > 0 && locateAge >= 2000 && locateAge < 10000) {
            // If a provider had been found, the server would have opened its menu and this screen would be closed by now.
            gg.drawString(font, clip("Locate: no provider found for " + locateName
                    + " (ExtendedAE Plus found no active pattern provider with that pattern).", w), x, toolY + 5, RED, false);
        }
    }

    private String colTitle(Col c, String label) {
        return c == sortCol ? label + (sortAsc ? " ^" : " v") : label;
    }

    private void renderTable(GuiGraphics gg, long nowMs, int mx, int my) {
        int h = tableBottom - thY;
        panel(gg, jobX, thY, jobW, h);
        // Column headers
        int hy = thY + 3;
        gg.drawString(font, colTitle(Col.SERIAL, "#"), colSerial, hy, DIM, false);
        gg.drawString(font, colTitle(Col.ITEM, "Item"), colName, hy, DIM, false);
        gg.drawString(font, colTitle(Col.CRAFTING, "Crafting"), colCraft, hy, DIM, false);
        gg.drawString(font, colTitle(Col.SCHEDULED, "Scheduled"), colSched, hy, DIM, false);
        gg.drawString(font, colTitle(Col.STORED, "Stored"), colStored, hy, DIM, false);
        gg.drawString(font, colTitle(Col.CHANGED, "Changed"), colChanged, hy, DIM, false);
        gg.drawString(font, colTitle(Col.STATUS, "Status"), colStatus, hy, DIM, false);
        gg.fill(jobX, tableY - 1, jobX + jobW, tableY, BORDER);

        gg.enableScissor(jobX, tableY, jobX + jobW, tableBottom);
        int y = tableY - (int) rowScroll.pos;
        int idx = 0;
        for (Row<AEKey> r : visible) {
            if (y + ROW_H >= tableY && y <= tableBottom) {
                renderRow(gg, r, y, idx, nowMs, mx, my);
            }
            y += ROW_H;
            idx++;
        }
        gg.disableScissor();
        if (visible.isEmpty()) {
            String msg = !rec().model.isEmpty() ? "No rows match the filter."
                    : selectedCpuBusy() ? "The server has sent no rows for this CPU's job (yet)."
                    : "No active job on this CPU.";
            gg.drawString(font, msg, jobX + 8, tableY + 8, GREY, false);
        }
        // Scrollbar (drag the knob, or click the track to jump)
        if (rowMaxScroll() > 0) {
            int knobH = rowKnobH();
            int knobY = rowKnobY(knobH);
            boolean hot = draggingRows || onRowScrollbar(mx, my);
            gg.fill(jobX + jobW - 6, tableY, jobX + jobW - 2, tableBottom, 0xFF2A2A38);
            gg.fill(jobX + jobW - 6, knobY, jobX + jobW - 2, knobY + knobH, hot ? 0xFF9A9ABA : 0xFF6A6A88);
        }
    }

    private int rowKnobH() {
        int trackH = tableBottom - tableY;
        return Math.min(trackH, Math.max(12, (int) (trackH * (trackH / (double) (visible.size() * ROW_H)))));
    }

    private int rowKnobY(int knobH) {
        double max = rowMaxScroll();
        return tableY + (max > 0 ? (int) ((tableBottom - tableY - knobH) * (rowScroll.pos / max)) : 0);
    }

    /** The strip right of the last column (the L buttons end 10 px from the edge). */
    private boolean onRowScrollbar(double mx, double my) {
        return mx >= jobX + jobW - 8 && mx < jobX + jobW && my >= tableY && my < tableBottom;
    }

    private void dragRowsTo(double my) {
        double max = rowMaxScroll();
        int knobH = rowKnobH();
        double travel = tableBottom - tableY - knobH;
        double pos = travel > 0 ? Mth.clamp((my - dragGrab - tableY) / travel, 0, 1) * max : 0;
        rowScroll.target = pos;
        rowScroll.pos = pos; // follow the mouse directly, no easing
    }

    private void renderRow(GuiGraphics gg, Row<AEKey> r, int y, int idx, long nowMs, int mx, int my) {
        boolean hover = mx >= jobX && mx < jobX + jobW && my >= Math.max(y, tableY) && my < Math.min(y + ROW_H, tableBottom);
        gg.fill(jobX + 1, y, jobX + jobW - 1, y + ROW_H - 1, hover ? 0xFF303046 : (idx % 2 == 0 ? 0xFF22222E : 0xFF1E1E29));
        int tc = r.finished ? GREY : TEXT;
        int ty = y + 6;
        gg.drawString(font, String.valueOf(r.serial), colSerial, ty, GREY, false);
        AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, colName, y + 1, r.key);
        if (r.finished) {
            gg.fill(colName, y + 1, colName + 16, y + 17, 0x88101018);
        }
        gg.drawString(font, clip(nameOf(r.key), colCraft - (colName + 22) - 4), colName + 20, ty, tc, false);

        // AE2's colour language: green = Crafting (out in machine), yellow = Scheduled
        if (r.active > 0 && !r.finished) {
            gg.fill(colCraft - 3, y, colSched - 3, y + ROW_H - 1, 0x4400AA00);
        }
        if (r.pending > 0 && !r.finished) {
            gg.fill(colSched - 3, y, colStored - 3, y + ROW_H - 1, 0x44AAAA00);
        }
        gg.drawString(font, r.finished ? "-" : cell(r.key, r.active), colCraft, ty, tc, false);
        gg.drawString(font, r.finished ? "-" : cell(r.key, r.pending), colSched, ty, tc, false);
        gg.drawString(font, r.finished ? "-" : cell(r.key, r.stored), colStored, ty, tc, false);

        Stall.Status status = Stall.classify(r, nowMs);
        long since = nowMs - r.lastChangeMs;
        if (r.finished) {
            gg.drawString(font, "-", colChanged, ty, GREY, false);
        } else {
            // Nothing crafting and nothing scheduled: not waiting on anything, so a neutral colour.
            int changedCol = status == Stall.Status.STORED || status == Stall.Status.WATCHING ? GREY
                    : changedColour(Stall.colour(since));
            gg.drawString(font, rowLowerBound(r, since) + duration(since), colChanged, ty,
                    changedCol, false);
        }
        ClockReply.Why why = whyFor(r, nowMs);
        boolean explained = showsWhy(r, nowMs, why);
        gg.drawString(font, clip(explained ? whyWord(why) : statusWord(status), statusRight() - colStatus - 4),
                colStatus, ty, explained ? whyColour(why) : statusColour(status), false);

        if (colTree > 0) {
            boolean th = hover && mx >= colTree && mx < colTree + 18;
            gg.fill(colTree, y + 2, colTree + 18, y + ROW_H - 3, th ? 0xFF4A6A9A : 0xFF33334A);
            gg.drawString(font, "T", colTree + 6, ty, r.finished ? GREY : TEXT, false);
        }
        if (colLocate > 0) {
            boolean lh = hover && mx >= colLocate && mx < colLocate + 18;
            gg.fill(colLocate, y + 2, colLocate + 18, y + ROW_H - 3, lh ? 0xFF4A6A9A : 0xFF33334A);
            gg.drawString(font, "L", colLocate + 6, ty, r.finished ? GREY : TEXT, false);
        }
    }

    /** Right edge of the Status column: where the row buttons start. */
    private int statusRight() {
        return colTree > 0 ? colTree : colLocate > 0 ? colLocate : tableRight;
    }

    // ---------------------------------------------------------------- crafting tree

    private void openTree(AEKey key) {
        tree = TreeState.open(menu.containerId, selectedSerial(), key, System.currentTimeMillis());
        treeNodes = new ArrayList<>();
        treeShown = new ArrayList<>();
        // The tree starts unfiltered: a search used to find this item in the table would hide its ingredients.
        tableSearch = searchBox.getValue();
        searchBox.setValue("");
        treeScroll.pos = 0;
        treeScroll.target = 0;
    }

    private void closeTree() {
        searchBox.setValue(tableSearch); // before tree is cleared, so the table keeps its scroll position
        tree = null;
        TreeState.close();
    }

    private int selectedSerial() {
        return statusMenu != null ? statusMenu.getSelectedCpuSerial() : -1;
    }

    private void updateTree(long nowMs) {
        if (tree == null) {
            return;
        }
        if (tree.cpuSerial != selectedSerial()) {
            closeTree(); // another CPU, another job
            return;
        }
        tree.refresh(nowMs);
        TreeReply reply = tree.reply;
        treeNodes = reply == null ? new ArrayList<>()
                : CraftTree.build(tree.root, reply.recipes(), rec().model.rows(), nowMs);
        treeShown = CraftTree.filter(treeNodes, hideFinished, this::matchesSearch);
    }

    private double treeMaxScroll() {
        return treeShown.size() * TREE_ROW_H - (tableBottom - thY - TREE_HEAD_H);
    }

    private boolean onTreeClose(double mx, double my) {
        return mx >= jobX + jobW - 20 && mx < jobX + jobW - 4 && my >= thY + 3 && my < thY + 17;
    }

    @Nullable
    private CraftTree.Node<AEKey> treeNodeAt(double mx, double my) {
        int top = thY + TREE_HEAD_H;
        if (tree == null || mx < jobX || mx >= jobX + jobW || my < top || my >= tableBottom) {
            return null;
        }
        int idx = (int) ((my - top + treeScroll.pos) / TREE_ROW_H);
        return idx >= 0 && idx < treeShown.size() ? treeShown.get(idx) : null;
    }

    private void renderTree(GuiGraphics gg, long nowMs, int mx, int my) {
        panel(gg, jobX, thY, jobW, tableBottom - thY);
        gg.drawString(font, clip("Crafting tree: " + nameOf(tree.root), jobW - 36), jobX + 6, thY + 5, TEXT, false);
        gg.fill(jobX + jobW - 20, thY + 3, jobX + jobW - 4, thY + 17, onTreeClose(mx, my) ? 0xFF8A3030 : 0xFF33334A);
        gg.drawString(font, "x", jobX + jobW - 15, thY + 6, TEXT, false);

        TreeReply reply = tree.reply;
        String summary;
        int colour = DIM;
        if (reply == null) {
            summary = nowMs - tree.openedMs < 3000 ? "Asking the server..." : "No answer from the server yet.";
        } else if (reply.state() == TreeReply.State.UNAVAILABLE) {
            summary = "The server cannot read this CPU's job (idle, or an unsupported kind of CPU).";
        } else {
            List<AEKey> culprits = CraftTree.culprits(treeNodes);
            if (culprits.isEmpty() && CraftTree.undecided(treeNodes, nowMs)) {
                summary = "Too early to tell: watching for changes (up to " + Stall.STUCK_MS / 1000 + " s).";
            } else if (culprits.isEmpty()) {
                summary = "Nothing under this item looks stuck right now.";
                colour = CraftTree.cut(treeNodes) ? DIM : GREEN; // a left-out item may be the stuck one
            } else {
                summary = "Stuck at: " + String.join(", ", culprits.stream().map(this::nameOf).toList());
                colour = RED;
            }
            if (reply.state() == TreeReply.State.PARTIAL) {
                summary = "(old job, may be incomplete) " + summary;
            } else if (reply.state() == TreeReply.State.TRUNCATED) {
                summary = "(too large, deepest levels left out) " + summary;
            }
            if (CraftTree.cut(treeNodes)) {
                summary = "(over " + CraftTree.MAX_NODES + " items, deepest left out) " + summary;
            }
        }
        gg.drawString(font, clip(summary, jobW - 12), jobX + 6, thY + 20, colour, false);
        gg.fill(jobX, thY + TREE_HEAD_H - 1, jobX + jobW, thY + TREE_HEAD_H, BORDER);

        int top = thY + TREE_HEAD_H;
        CraftTree.Node<AEKey> hovered = treeNodeAt(mx, my);
        gg.enableScissor(jobX, top, jobX + jobW, tableBottom);
        int y = top - (int) treeScroll.pos;
        for (CraftTree.Node<AEKey> n : treeShown) {
            if (y + TREE_ROW_H >= top && y <= tableBottom) {
                renderTreeNode(gg, n, y, nowMs, hovered == n);
            }
            y += TREE_ROW_H;
        }
        gg.disableScissor();
        if (treeShown.isEmpty() && !treeNodes.isEmpty()) {
            gg.drawString(font, "No rows match the filter.", jobX + 8, top + 8, GREY, false);
        }
    }

    private void renderTreeNode(GuiGraphics gg, CraftTree.Node<AEKey> n, int y, long nowMs, boolean hover) {
        boolean here = n.mark() == CraftTree.Mark.STUCK_HERE;
        gg.fill(jobX + 1, y, jobX + jobW - 1, y + TREE_ROW_H - 1, here ? 0xFF4A1C1C : hover ? 0xFF303046 : 0xFF1E1E29);
        // Deep trees stop indenting at the middle of the panel so the text stays readable.
        int x = jobX + 6 + Math.min(n.depth() * TREE_INDENT, jobW / 3);
        if (n.depth() > 0) {
            gg.fill(x - 9, y, x - 8, y + 9, BORDER);
            gg.fill(x - 9, y + 8, x - 2, y + 9, BORDER);
        }
        if (n.mark() == CraftTree.Mark.STUCK_BELOW) {
            gg.fill(jobX + 1, y, jobX + 3, y + TREE_ROW_H - 1, AMBER);
        }
        AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, x, y, n.key());
        Row<AEKey> r = n.row();
        String detail;
        int colour;
        if (r == null || r.finished) {
            detail = "Done / not tracked";
            colour = GREY;
        } else {
            Stall.Status status = Stall.classify(r, nowMs);
            long since = nowMs - r.lastChangeMs;
            ClockReply.Why why = whyFor(r, nowMs);
            boolean explained = showsWhy(r, nowMs, why);
            detail = (explained ? whyWord(why) : statusWord(status)) + " " + rowLowerBound(r, since) + duration(since)
                    + "  (crafting " + cell(r.key, r.active) + ", scheduled " + cell(r.key, r.pending) + ")";
            colour = explained ? whyColour(why) : statusColour(status);
        }
        if (n.repeated()) {
            detail = "(listed above) " + detail;
        }
        int detailX = jobX + jobW / 2;
        gg.drawString(font, clip(nameOf(n.key()), detailX - x - 24), x + 20, y + 5, r == null ? GREY : TEXT, false);
        gg.drawString(font, clip(detail, jobX + jobW - detailX - 4), detailX, y + 5, colour, false);
    }

    private static String cell(AEKey key, long v) {
        return v == 0 ? "0" : amount(key, v);
    }

    // ---------------------------------------------------------------- tooltips

    private void renderHoverTooltips(GuiGraphics gg, List<CraftingStatusMenu.CraftingCpuListEntry> cpus, long nowMs,
                                     int mx, int my) {
        // CPU entry
        if (statusMenu != null) {
            CraftingStatusMenu.CraftingCpuListEntry e = cpuAt(mx, my, cpus);
            if (e != null) {
                List<Component> lines = new ArrayList<>();
                lines.add(cpuName(e));
                lines.add(Component.literal("Storage: " + String.format("%,d", e.storage()) + " bytes"));
                lines.add(Component.literal("Co-processors: " + e.coProcessors()));
                switch (e.mode()) {
                    case PLAYER_ONLY -> lines.add(Component.literal("Player requests only"));
                    case MACHINE_ONLY -> lines.add(Component.literal("Automation requests only"));
                    default -> {
                    }
                }
                if (e.currentJob() != null) {
                    lines.add(Component.literal("Crafting " + amount(e.currentJob().what(), e.currentJob().amount())
                            + " ").append(e.currentJob().what().getDisplayName()));
                    lines.add(Component.literal((int) (e.progress() * 100) + "% in "
                            + duration(e.elapsedTimeNanos() / 1_000_000L)));
                    CpuStall.State st = cpuState(e, nowMs);
                    lines.addAll(cpuReasonLines(e, st, nowMs));
                }
                gg.renderComponentTooltip(font, lines, mx, my);
                return;
            }
        }
        if (tree != null) {
            CraftTree.Node<AEKey> n = treeNodeAt(mx, my);
            if (n != null && hasShiftDown()) {
                if (n.row() != null) {
                    drawRowTooltip(gg, n.row(), nowMs, mx, my);
                } else {
                    gg.renderComponentTooltip(font, AEKeyRendering.getTooltip(n.key()), mx, my);
                }
            }
            return;
        }
        // Table row: only while Shift is held, so the tooltip doesn't cover the table while browsing.
        if (hasShiftDown() && !draggingRows && my >= tableY && my < tableBottom && mx >= jobX && mx < jobX + jobW) {
            Row<AEKey> r = rowAt(my);
            if (r == null) {
                return;
            }
            if (colTree > 0 && mx >= colTree && mx < colTree + 18) {
                gg.renderComponentTooltip(font, List.of(Component.literal("Crafting tree (T)"),
                        Component.literal("What this item is made from, and where it is stuck.")), mx, my);
                return;
            }
            if (colLocate > 0 && mx >= colLocate && mx < colLocate + 18) {
                List<Component> lines = new ArrayList<>();
                lines.add(Component.literal(serverLocate ? "Locate machine" : "Locate machine (ExtendedAE Plus)"));
                String first = serverLocate
                        ? "Highlights every provider that has this item's pattern and the machines they push into. "
                        + "If there is only one machine and it is within "
                        : "Finds the first available provider that has this item's pattern (not necessarily "
                        + "the one running this job) and highlights the machine it pushes into. If the machine is within ";
                for (String s : wrap(first + "reach, its screen opens too (needs an empty hotbar slot).", 260)) {
                    lines.add(Component.literal(s));
                }
                for (String s : wrap("Needs ExtendedAE Plus on the server as well. Right-click the row does the same.", 260)) {
                    lines.add(Component.literal(s));
                }
                gg.renderComponentTooltip(font, lines, mx, my);
                return;
            }
            drawRowTooltip(gg, r, nowMs, mx, my);
        }
    }

    private void drawRowTooltip(GuiGraphics gg, Row<AEKey> r, long nowMs, int mx, int my) {
        List<Component> lines = new ArrayList<>(AEKeyRendering.getTooltip(r.key));
        lines.add(Component.literal("Crafting (out in machine): " + r.key.formatAmount(r.active, AmountFormat.FULL)));
        lines.add(Component.literal("Scheduled (still to push): " + r.key.formatAmount(r.pending, AmountFormat.FULL)));
        lines.add(Component.literal("Stored (in the CPU): " + r.key.formatAmount(r.stored, AmountFormat.FULL)));
        Stall.Status st = Stall.classify(r, nowMs);
        long since = nowMs - r.lastChangeMs;
        ClockReply.Why why = whyFor(r, nowMs);
        boolean explained = showsWhy(r, nowMs, why);
        lines.add(Component.literal((explained ? whyWord(why) : statusWord(st)) + (r.finished ? "" : "  (last changed "
                + rowLowerBound(r, since) + duration(since) + " ago, at " + clock(r.lastChangeMs) + ")")));
        List<String> hint = new ArrayList<>(explained ? whyDetails(why) : wrap(statusHint(st), 260));
        if (!explained && why != null && r.active > 0 && r.pending > 0) {
            hint.add("The rest is not sent yet: " + whyWord(why));
            hint.addAll(whyDetails(why));
        }
        for (String h : hint) {
            lines.add(Component.literal(h));
        }
        StringBuilder acts = new StringBuilder();
        if (jeiAvailable) {
            acts.append("Click: JEI recipes");
        }
        if (locateAvailable) {
            acts.append(acts.length() > 0 ? "   " : "").append("Right-click: locate machine");
        }
        if (treeAvailable && tree == null) {
            acts.append(acts.length() > 0 ? "   " : "").append("T: crafting tree");
        }
        if (acts.length() > 0) {
            lines.add(Component.literal(acts.toString()));
        }

        int w = 0;
        for (Component c : lines) {
            w = Math.max(w, font.width(c));
        }
        int sparkH = 34;
        int boxW = Math.max(w, 150) + 8;
        int boxH = lines.size() * 10 + 8 + sparkH + 10;
        int x = mx + 12;
        int y = my - 12;
        if (x + boxW > width - 2) {
            x = Math.max(2, mx - boxW - 12);
        }
        if (y + boxH > height - 2) {
            y = Math.max(2, height - 2 - boxH);
        }
        gg.pose().pushPose();
        gg.pose().translate(0, 0, 400);
        gg.fill(x - 1, y - 1, x + boxW + 1, y + boxH + 1, 0xFF5028A0);
        gg.fill(x, y, x + boxW, y + boxH, 0xF0100010);
        int ly = y + 4;
        for (int i = 0; i < lines.size(); i++) {
            gg.drawString(font, lines.get(i), x + 4, ly, i == 0 ? TEXT : (i >= lines.size() - 1 - hint.size() - (acts.length() > 0 ? 1 : 0) ? DIM : 0xFFBBBBBB), false);
            ly += 10;
        }
        drawSparkline(gg, r, nowMs, x + 4, ly + 4, boxW - 8, sparkH);
        gg.pose().popPose();
    }

    private List<String> wrap(String text, int maxWidth) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = cur.length() == 0 ? word : cur + " " + word;
            if (font.width(next) > maxWidth && cur.length() > 0) {
                out.add(cur.toString());
                cur = new StringBuilder(word);
            } else {
                cur = new StringBuilder(next);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    /** Last 5 minutes of Crafting (green) and Scheduled (yellow) as step lines. */
    private void drawSparkline(GuiGraphics gg, Row<AEKey> r, long nowMs, int x, int y, int w, int h) {
        gg.fill(x, y, x + w, y + h, 0xFF0A0A12);
        long window = Stall.HISTORY_MS;
        long t0 = nowMs - window;
        long max = 1;
        for (Row.Sample s : r.samples) {
            max = Math.max(max, Math.max(s.active(), s.pending()));
        }
        drawSeries(gg, r, x, y, w, h, t0, window, nowMs, max, true, 0xFF55FF55);
        drawSeries(gg, r, x, y, w, h, t0, window, nowMs, max, false, 0xFFFFD84A);
        gg.drawString(font, "5 min: Crafting / Scheduled", x + 2, y + h + 1, GREY, false);
    }

    private void drawSeries(GuiGraphics gg, Row<AEKey> r, int x, int y, int w, int h, long t0, long window,
                            long nowMs, long max, boolean active, int colour) {
        Row.Sample prev = null;
        List<Row.Sample> list = new ArrayList<>(r.samples);
        for (int i = 0; i <= list.size(); i++) {
            Row.Sample cur = i < list.size() ? list.get(i) : null;
            if (prev != null) {
                long from = Math.max(prev.timeMs(), t0);
                long to = cur != null ? cur.timeMs() : nowMs;
                if (to > t0 && !r.finished || cur != null) {
                    long v = active ? prev.active() : prev.pending();
                    int py = y + h - 2 - (int) ((h - 4) * (v / (double) max));
                    int x1 = x + (int) (w * Mth.clamp((from - t0) / (double) window, 0, 1));
                    int x2 = x + (int) (w * Mth.clamp((to - t0) / (double) window, 0, 1));
                    gg.fill(x1, py, Math.max(x1 + 1, x2), py + 1, colour);
                    if (cur != null) {
                        long v2 = active ? cur.active() : cur.pending();
                        int py2 = y + h - 2 - (int) ((h - 4) * (v2 / (double) max));
                        gg.fill(x2, Math.min(py, py2), x2 + 1, Math.max(py, py2) + 1, colour);
                    }
                }
            }
            prev = cur;
        }
    }

    // ---------------------------------------------------------------- input

    @Nullable
    private CraftingStatusMenu.CraftingCpuListEntry cpuAt(double mx, double my, List<CraftingStatusMenu.CraftingCpuListEntry> cpus) {
        if (statusMenu == null || mx < cpuX || mx >= cpuX + cpuW || my < cpuListY || my >= cpuY + cpuH - 2) {
            return null;
        }
        int idx = (int) ((my - cpuListY + cpuScroll.pos) / CPU_ENTRY_H);
        return idx >= 0 && idx < cpus.size() ? cpus.get(idx) : null;
    }

    @Nullable
    private Row<AEKey> rowAt(double my) {
        if (my < tableY || my >= tableBottom) {
            return null;
        }
        int idx = (int) ((my - tableY + rowScroll.pos) / ROW_H);
        return idx >= 0 && idx < visible.size() ? visible.get(idx) : null;
    }

    private void sortBy(Col c) {
        if (sortCol == c) {
            sortAsc = !sortAsc;
        } else {
            sortCol = c;
            // numbers start with biggest first, text and order columns with smallest/A first
            sortAsc = !(c == Col.CRAFTING || c == Col.SCHEDULED || c == Col.STORED);
        }
        Comparator<Row<AEKey>> cmp = switch (c) {
            case SERIAL -> Comparator.comparingLong(r -> r.serial);
            case ITEM -> Comparator.comparing(r -> nameOf(r.key).toLowerCase(Locale.ROOT));
            case CRAFTING -> Comparator.comparingLong(r -> r.active);
            case SCHEDULED -> Comparator.comparingLong(r -> r.pending);
            case STORED -> Comparator.comparingLong(r -> r.stored);
            case CHANGED -> Comparator.comparingLong(r -> -r.lastChangeMs); // longest unchanged first
            case STATUS -> {
                long now = System.currentTimeMillis();
                yield Comparator.comparingInt(r -> Stall.classify(r, now).ordinal());
            }
        };
        // One-off reorder: later packets never re-sort, new rows append.
        rec().model.sortOnce(sortAsc ? cmp : cmp.reversed());
    }

    private Col headerAt(double mx) {
        if (mx >= colStatus && mx < statusRight()) {
            return Col.STATUS;
        }
        if (mx >= colChanged && mx < colStatus) {
            return Col.CHANGED;
        }
        if (mx >= colStored && mx < colChanged) {
            return Col.STORED;
        }
        if (mx >= colSched && mx < colStored) {
            return Col.SCHEDULED;
        }
        if (mx >= colCraft && mx < colSched) {
            return Col.CRAFTING;
        }
        if (mx >= colName && mx < colCraft) {
            return Col.ITEM;
        }
        if (mx >= colSerial && mx < colName) {
            return Col.SERIAL;
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button == 0 && onUpdateBanner(mx, my)) {
            if (onUpdateClose(mx, my)) {
                UpdateCheck.dismiss();
            } else {
                Util.getPlatform().openUri(UpdateCheck.DOWNLOAD_URL);
            }
            return true;
        }
        if (statusMenu != null && button == 0) {
            CraftingStatusMenu.CraftingCpuListEntry e = cpuAt(mx, my, cpuEntries());
            if (e != null) {
                LOGGER.info("[ae2statusui] select CPU serial {}", e.serial());
                if (e.serial() != statusMenu.getSelectedCpuSerial()) {
                    session.selectingOtherCpu(); // the server answers a change with a full status
                }
                statusMenu.selectCpu(e.serial()); // sends AE2's "selectCpu" client action
                return true;
            }
        }
        if (tree != null && mx >= jobX && mx < jobX + jobW && my >= thY && my < tableBottom) {
            if (button == 0 && onTreeClose(mx, my)) {
                closeTree();
                return true;
            }
            CraftTree.Node<AEKey> n = treeNodeAt(mx, my);
            if (n != null) {
                if (locateAvailable && button == 1) {
                    locate(n.key());
                } else if (button == 0 && jeiAvailable) {
                    JeiCompat.showRecipes(n.key());
                }
            }
            return true;
        }
        if (my >= thY && my < tableY && mx >= jobX && mx < jobX + jobW && button == 0) {
            Col c = headerAt(mx);
            if (c != null) {
                sortBy(c);
                return true;
            }
        }
        if (tree == null && button == 0 && onRowScrollbar(mx, my) && rowMaxScroll() > 0) {
            int knobH = rowKnobH();
            int knobY = rowKnobY(knobH);
            // Grab the knob where it was clicked; a click on the track centres the knob on the mouse.
            dragGrab = my >= knobY && my < knobY + knobH ? my - knobY : knobH / 2.0;
            draggingRows = true;
            dragRowsTo(my);
            return true;
        }
        if (my >= tableY && my < tableBottom && mx >= jobX && mx < jobX + jobW) {
            refreshVisible();
            Row<AEKey> r = rowAt(my);
            if (r != null) {
                boolean onLocate = colLocate > 0 && mx >= colLocate && mx < colLocate + 18;
                if (locateAvailable && (button == 1 || (button == 0 && onLocate))) {
                    locate(r.key);
                    return true;
                }
                if (button == 0 && colTree > 0 && mx >= colTree && mx < colTree + 18) {
                    openTree(r.key);
                    return true;
                }
                if (button == 0 && jeiAvailable && !onLocate) {
                    JeiCompat.showRecipes(r.key);
                    return true;
                }
            }
        }
        return false;
    }

    private void locate(AEKey key) {
        LOGGER.info("[ae2statusui] locate provider for {} (menu {}, container id {})", key,
                menu.getClass().getSimpleName(), menu.containerId);
        locateSentMs = System.currentTimeMillis();
        locateName = nameOf(key);
        locateError = "";
        if (serverLocate) {
            LocateTracker.markAsked(menu.containerId, locateName);
            Net.CHANNEL.sendToServer(new LocateQuery(menu.containerId, key));
        } else {
            ExtendedAePlusCompat.locateProvider(key);
            LocateTracker.markPending(locateName);
        }
    }

    /** The server found nothing; keep the screen open and say why. */
    void locateFailed(String why) {
        locateError = why;
        locateSentMs = System.currentTimeMillis();
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingRows) {
            dragRowsTo(my);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (draggingRows && button == 0) {
            draggingRows = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (statusMenu != null && mx >= cpuX && mx < cpuX + cpuW && my >= cpuListY) {
            cpuScroll.wheel(delta, 36, cpuMaxScroll(cpuEntries().size()));
            return true;
        }
        if (tree != null && my >= thY && my < tableBottom && mx >= jobX) {
            treeScroll.wheel(delta, 36, treeMaxScroll());
            return true;
        }
        if (my >= tableY && my < tableBottom && mx >= jobX) {
            rowScroll.wheel(delta, 40, rowMaxScroll());
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (tree != null && (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_T)) {
            closeTree();
            return true;
        }
        if (tree == null && treeAvailable && keyCode == GLFW.GLFW_KEY_T && minecraft != null) {
            double my = minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
            double mx = minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
            Row<AEKey> r = mx >= jobX && mx < jobX + jobW ? rowAt(my) : null;
            if (r != null) {
                openTree(r.key);
                return true;
            }
        }
        if (ClientEvents.TOGGLE_KEY.matches(keyCode, scanCode)) {
            ClientEvents.showOriginal(session);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
