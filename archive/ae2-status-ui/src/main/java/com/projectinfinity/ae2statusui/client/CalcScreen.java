package com.projectinfinity.ae2statusui.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import com.projectinfinity.ae2statusui.net.CalcListReply;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * Admin view of every AE2 crafting calculation on the server: the ones running, the ones that ended in the last
 * while (and why they failed), and a Cancel for each running one. Open to every player.
 * Opened from the Crafting Status screen, which stays open behind it: Esc or Back returns there.
 */
public class CalcScreen extends Screen {
    private static final int BG = 0xE0101018;
    private static final int PANEL = 0xF01B1B26;
    private static final int BORDER = 0xFF3C3C54;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int DIM = 0xFF9A9AA8;
    private static final int GREY = 0xFF6E6E7A;
    private static final int GREEN = 0xFF55FF55;
    private static final int AMBER = 0xFFFFAA00;
    private static final int RED = 0xFFFF5555;
    private static final int HOVER = 0x30FFFFFF;

    private static final int ROW_H = 20;
    private static final int HEADER_H = 46;
    private static final int CANCEL_W = 70;
    private static final long CANCEL_CONFIRM_MS = 4000;

    /** One line of the list: a section heading, a running calculation or an ended one. */
    private record Line(@Nullable String heading, @Nullable CalcListReply.Running running,
                        @Nullable CalcListReply.Done done) {
    }

    private final StatusScreen parent;
    private final Session session;
    private boolean failedOnly;
    /** While paused the list shows this snapshot and asks the server for nothing, so it can be read. */
    private boolean paused;
    @Nullable
    private CalcListReply frozen;
    private double scroll;
    private long armedId = -1;
    private long armedUntilMs;
    private final List<Long> cancelling = new ArrayList<>();
    private List<Line> lines = new ArrayList<>();

    private int listX;
    private int listY;
    private int listW;
    private int listH;

    public CalcScreen(StatusScreen parent, Session session) {
        super(Component.literal("Calculating"));
        this.parent = parent;
        this.session = session;
        CalcState.reset();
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
    protected void init() {
        int m = 8;
        listX = m;
        listY = m + HEADER_H + 6;
        listW = width - 2 * m;
        listH = height - m - 14 - listY;
        int bx = width - m - 4 - 60;
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(bx, m + 4, 60, 16)
                .tooltip(Tooltip.create(Component.literal("Back to Crafting Status (Esc).")))
                .build());
        bx -= 4 + 96;
        addRenderableWidget(Button.builder(failedLabel(), b -> {
                    failedOnly = !failedOnly;
                    b.setMessage(failedLabel());
                    scroll = 0;
                })
                .bounds(bx, m + 4, 96, 16)
                .tooltip(Tooltip.create(Component.literal("Show only the ended calculations that failed.")))
                .build());
        bx -= 4 + 64;
        addRenderableWidget(Button.builder(pauseLabel(), b -> {
                    paused = !paused;
                    frozen = paused ? CalcState.last() : null;
                    b.setMessage(pauseLabel());
                })
                .bounds(bx, m + 4, 64, 16)
                .tooltip(Tooltip.create(Component.literal("Stop the list updating so you can read it. "
                        + "Press again to carry on.")))
                .build());
    }

    private Component pauseLabel() {
        return Component.literal(paused ? "Resume" : "Pause");
    }

    private Component failedLabel() {
        return Component.literal(failedOnly ? "[Failed only]" : "Failed only");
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

    private static String serverTime(long ms) {
        return ms < 1000 ? ms + " ms" : String.format("%.1f s", ms / 1000.0);
    }

    /** 1234 -> "1,234"; 1234567 -> "1.2M". */
    private static String count(long n) {
        if (n < 1_000_000) {
            return String.format("%,d", n);
        }
        if (n < 1_000_000_000) {
            return String.format("%.1fM", n / 1e6);
        }
        return String.format("%.1fB", n / 1e9);
    }

    /** Below this many planning steps a calculation is ordinary: its row shows who asked, not its busiest item. */
    private static final long BUSY_STEPS = 100_000;

    /**
     * The item most worth looking at: the busiest one (most asked for or crafted), unless an item with several
     * patterns (which AE2 tries one craft at a time) is at least half as busy: that is usually the cause.
     */
    @Nullable
    private static CalcListReply.Hot busiest(CalcListReply.Probe p) {
        if (p.hot().isEmpty()) {
            return null;
        }
        CalcListReply.Hot top = p.hot().get(0);
        long topLoad = Math.max(top.requests(), top.crafts());
        CalcListReply.Hot best = null;
        for (CalcListReply.Hot h : p.hot()) {
            if (h.patterns() > 1 && h.crafts() * 2 >= topLoad && (best == null || h.crafts() > best.crafts())) {
                best = h;
            }
        }
        return best != null ? best : top;
    }

    private static String phase(CalcListReply.Probe p) {
        if (p.listingMissing()) {
            return "Every attempt failed; now listing what's missing (attempt " + p.attempt() + ")";
        }
        if (p.attempt() <= 1) {
            return "Attempt 1: planning the full amount (" + count(p.attemptAmount()) + ")";
        }
        return "Attempt " + p.attempt() + ": the full amount failed, trying " + count(p.attemptAmount());
    }

    private static String patterns(CalcListReply.Hot h) {
        if (h.patterns() < 0) {
            return "never crafted (in storage or emitted)";
        }
        if (h.patterns() == 0) {
            return "no usable pattern";
        }
        return h.patterns() == 1 ? "1 pattern" : h.patterns() + " patterns (AE2 tries these one craft at a time)";
    }

    private static String name(@Nullable AEKey key) {
        return key != null ? key.getDisplayName().getString() : "(unknown item)";
    }

    private static String amount(@Nullable AEKey key, long amount, AmountFormat format) {
        return key != null ? key.formatAmount(amount, format) : Long.toString(amount);
    }

    private String clip(String s, int maxWidth) {
        if (font.width(s) <= maxWidth) {
            return s;
        }
        return font.plainSubstrByWidth(s, Math.max(0, maxWidth - font.width("..."))) + "...";
    }

    // ---------------------------------------------------------------- rendering

    private List<Line> buildLines(CalcListReply reply) {
        List<Line> out = new ArrayList<>();
        int shown = reply.running().size();
        int total = Math.max(shown, reply.runningTotal());
        out.add(new Line("Running (" + (total > shown ? shown + " of " + total : shown) + ")", null, null));
        for (CalcListReply.Running r : reply.running()) {
            out.add(new Line(null, r, null));
        }
        if (reply.running().isEmpty()) {
            out.add(new Line("    Nothing is calculating right now.", null, null));
        }
        List<CalcListReply.Done> done = reply.done().stream().filter(d -> !failedOnly || d.failed()).toList();
        out.add(new Line((failedOnly ? "Failed recently (" : "Ended recently (") + done.size() + ")", null, null));
        for (CalcListReply.Done d : done) {
            out.add(new Line(null, null, d));
        }
        return out;
    }

    private double maxScroll() {
        return Math.max(0, lines.size() * ROW_H - listH);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        session.tick(now); // keep the status screen's history going while it is hidden
        if (!paused) {
            CalcState.poll(now);
        }
        CalcListReply reply = paused ? frozen : CalcState.last();

        renderBackground(gg);
        gg.fill(0, 0, width, height, BG);
        renderHeader(gg, reply, now);
        panel(gg, listX, listY, listW, listH);

        if (reply == null) {
            gg.drawCenteredString(font, "Asking the server...", width / 2, listY + listH / 2 - 4, DIM);
        } else if (!reply.allowed()) {
            gg.drawCenteredString(font, "Only server operators can see calculations.", width / 2,
                    listY + listH / 2 - 4, AMBER);
        } else {
            lines = buildLines(reply);
            cancelling.removeIf(id -> reply.running().stream().noneMatch(r -> r.id() == id));
            scroll = Mth.clamp(scroll, 0, maxScroll());
            renderList(gg, mouseX, mouseY, now);
        }
        gg.drawString(font, clip("Cancelling stops the calculation's thread. An ME Requester plans it again within a "
                + "second unless that request is turned off.", width - 16), 8, height - 8 - 9, GREY, false);

        super.render(gg, mouseX, mouseY, partialTick);

        if (reply != null && reply.allowed()) {
            renderTooltip(gg, mouseX, mouseY);
        }
    }

    private void panel(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, BORDER);
        gg.fill(x, y, x + w, y + h, PANEL);
    }

    private void renderHeader(GuiGraphics gg, @Nullable CalcListReply reply, long now) {
        int x = 8;
        int y = 8;
        panel(gg, x, y, width - 16, HEADER_H);
        gg.drawString(font, clip("AE2 crafting calculations on this server", width - 16 - 258), x + 6, y + 6, TEXT,
                false);
        if (reply != null && reply.allowed()) {
            double pct = reply.recentShare() * 100;
            int colour = pct < 5 ? GREEN : pct < 20 ? AMBER : RED;
            String share = String.format("Server thread on calculations: %.1f%% of the last 60 s", pct);
            gg.drawString(font, share, x + 6, y + 19, colour, false);
            String stale = paused ? "  (paused: Resume to update)"
                    : CalcState.ageMs(now) > 5000 ? "  (no answer for " + duration(CalcState.ageMs(now)) + ")" : "";
            gg.drawString(font, stale, x + 6 + font.width(share), y + 19, paused ? AMBER : RED, false);
        }
        String message = CalcState.message(now);
        if (!message.isEmpty()) {
            gg.drawString(font, clip(message, width - 40), x + 6, y + 32, AMBER, false);
        }
    }

    private void renderList(GuiGraphics gg, int mx, int my, long now) {
        int nameX = listX + 24;
        int nameW = (int) (listW * 0.30);
        int midX = nameX + nameW + 8;
        int midW = (int) (listW * 0.24);
        int srcX = midX + midW + 8;
        int rightX = listX + listW - 6 - CANCEL_W;
        int srcW = rightX - 8 - srcX;

        gg.enableScissor(listX, listY, listX + listW, listY + listH);
        int y = listY - (int) scroll;
        for (Line line : lines) {
            if (y + ROW_H < listY || y > listY + listH) {
                y += ROW_H;
                continue;
            }
            boolean hover = mx >= listX && mx < listX + listW && my >= Math.max(y, listY) && my < y + ROW_H
                    && my < listY + listH;
            if (line.heading() != null) {
                gg.fill(listX, y, listX + listW, y + ROW_H, 0x40000000);
                gg.drawString(font, line.heading(), listX + 6, y + 6, DIM, false);
            } else if (line.running() != null) {
                CalcListReply.Running r = line.running();
                if (hover) {
                    gg.fill(listX, y, listX + listW, y + ROW_H, HOVER);
                }
                drawItem(gg, r.key(), r.amount(), listX + 4, nameX, nameW, y);
                CalcListReply.Probe p = probe(r);
                String mid = "running " + duration(r.ageMs()) + (p != null ? ", " + count(p.steps()) + " steps"
                        : ", server " + serverTime(r.serverMs()));
                gg.drawString(font, clip(mid, midW), midX, y + 6, r.serverMs() >= 1000 ? AMBER : TEXT, false);
                CalcListReply.Hot hot = p != null && p.steps() >= BUSY_STEPS ? busiest(p) : null;
                if (hot != null) {
                    String why = hot.patterns() > 1 ? hot.patterns() + " patterns, " + count(hot.crafts())
                            + " crafts tried" : count(Math.max(hot.requests(), hot.crafts())) + "x";
                    gg.drawString(font, clip("Busiest: " + name(hot.key()) + " (" + why + ")", srcW), srcX, y + 6,
                            AMBER, false);
                } else {
                    gg.drawString(font, clip(r.source(), srcW), srcX, y + 6, DIM, false);
                }
                drawCancel(gg, r, rightX, y, mx, my, now);
            } else if (line.done() != null) {
                CalcListReply.Done d = line.done();
                if (hover) {
                    gg.fill(listX, y, listX + listW, y + ROW_H, HOVER);
                }
                drawItem(gg, d.key(), d.amount(), listX + 4, nameX, nameW, y);
                gg.drawString(font, clip(d.result(), midW), midX, y + 6, d.failed() ? RED : GREEN, false);
                gg.drawString(font, clip(d.source(), srcW), srcX, y + 6, DIM, false);
                String ago = duration(d.agoMs()) + " ago";
                gg.drawString(font, ago, listX + listW - 6 - font.width(ago), y + 6, GREY, false);
            }
            y += ROW_H;
        }
        gg.disableScissor();

        double max = maxScroll();
        if (max > 0) {
            int barH = Math.max(12, listH * listH / (lines.size() * ROW_H));
            int barY = listY + (int) ((listH - barH) * (scroll / max));
            gg.fill(listX + listW - 3, barY, listX + listW - 1, barY + barH, BORDER);
        }
    }

    private void drawItem(GuiGraphics gg, @Nullable AEKey key, long amount, int iconX, int nameX, int nameW, int y) {
        if (key != null) {
            AEKeyRendering.drawInGui(Minecraft.getInstance(), gg, iconX, y + 2, key);
        }
        String text = name(key) + " x" + amount(key, amount, AmountFormat.SLOT);
        gg.drawString(font, clip(text, nameW), nameX, y + 6, TEXT, false);
    }

    private void drawCancel(GuiGraphics gg, CalcListReply.Running r, int x, int y, int mx, int my, long now) {
        int by = y + 2;
        int bh = ROW_H - 4;
        boolean pending = cancelling.contains(r.id());
        boolean armed = armedId == r.id() && now < armedUntilMs;
        boolean usable = r.cancellable() && !pending;
        boolean over = usable && mx >= x && mx < x + CANCEL_W && my >= by && my < by + bh
                && my >= listY && my < listY + listH;
        int fill = !usable ? 0xFF2A2A34 : armed ? 0xFF6A2020 : over ? 0xFF4A4A66 : 0xFF34344A;
        gg.fill(x, by, x + CANCEL_W, by + bh, BORDER);
        gg.fill(x + 1, by + 1, x + CANCEL_W - 1, by + bh - 1, fill);
        String label = pending ? "Cancelling" : !r.cancellable() ? "-" : armed ? "Confirm?" : "Cancel";
        gg.drawCenteredString(font, label, x + CANCEL_W / 2, by + 4, usable ? (armed ? RED : TEXT) : GREY);
    }

    @Nullable
    private static CalcListReply.Probe probe(CalcListReply.Running r) {
        CalcListReply reply = CalcState.last();
        return reply != null ? reply.probe(r.id()) : null;
    }

    @Nullable
    private Line lineAt(double mx, double my) {
        if (mx < listX || mx >= listX + listW || my < listY || my >= listY + listH) {
            return null;
        }
        int i = (int) ((my - listY + scroll) / ROW_H);
        return i >= 0 && i < lines.size() ? lines.get(i) : null;
    }

    private void renderTooltip(GuiGraphics gg, int mx, int my) {
        Line line = lineAt(mx, my);
        if (line == null || line.heading() != null) {
            return;
        }
        List<Component> tip = new ArrayList<>();
        if (line.running() != null) {
            CalcListReply.Running r = line.running();
            if (mx >= listX + listW - 6 - CANCEL_W) {
                tip.add(Component.literal(r.cancellable() ? "Cancel this calculation (click twice)."
                        : "Can't be cancelled now: it is finishing, or already being cancelled."));
                gg.renderComponentTooltip(font, tip, mx, my);
                return;
            }
            tip.add(Component.literal(name(r.key()) + " x" + amount(r.key(), r.amount(), AmountFormat.FULL)));
            tip.add(Component.literal("Asked by " + r.source()).withStyle(ChatFormatting.GRAY));
            tip.add(Component.literal("Running for " + duration(r.ageMs()) + "; held up the server thread "
                    + serverTime(r.serverMs()) + " over " + r.ticks() + " ticks").withStyle(ChatFormatting.GRAY));
            CalcListReply.Probe p = probe(r);
            if (p != null) {
                tip.add(Component.literal(phase(p)).withStyle(p.attempt() > 1 || p.listingMissing()
                        ? ChatFormatting.YELLOW : ChatFormatting.WHITE));
                tip.add(Component.literal("Planning steps so far: " + count(p.steps()))
                        .withStyle(ChatFormatting.GRAY));
                if (!p.hot().isEmpty()) {
                    tip.add(Component.literal("Asked for most often:").withStyle(ChatFormatting.YELLOW));
                    for (CalcListReply.Hot h : p.hot()) {
                        String crafted = h.crafts() > 0 ? ", " + count(h.crafts()) + " crafts tried" : "";
                        tip.add(Component.literal("  " + name(h.key()) + ": " + count(h.requests()) + "x" + crafted
                                + "; " + patterns(h)).withStyle(h.patterns() > 1 ? ChatFormatting.GOLD
                                : ChatFormatting.WHITE));
                    }
                }
            }
            if (r.requester()) {
                tip.add(Component.literal("ME Requester: turn its request off, or it plans this again.")
                        .withStyle(ChatFormatting.YELLOW));
            }
        } else if (line.done() != null) {
            CalcListReply.Done d = line.done();
            tip.add(Component.literal(name(d.key()) + " x" + amount(d.key(), d.amount(), AmountFormat.FULL)));
            tip.add(Component.literal(d.result()).withStyle(d.failed() ? ChatFormatting.RED : ChatFormatting.GREEN));
            tip.add(Component.literal("Asked by " + d.source()).withStyle(ChatFormatting.GRAY));
            tip.add(Component.literal("Took " + duration(d.wallMs()) + "; held up the server thread "
                    + serverTime(d.serverMs()) + "; ended " + duration(d.agoMs()) + " ago")
                    .withStyle(ChatFormatting.GRAY));
            if (!d.missing().isEmpty()) {
                tip.add(Component.literal("Missing (most first):").withStyle(ChatFormatting.YELLOW));
                for (CalcListReply.Item i : d.missing()) {
                    tip.add(Component.literal("  " + amount(i.key(), i.amount(), AmountFormat.FULL) + " x "
                            + name(i.key())));
                }
            }
        }
        gg.renderComponentTooltip(font, tip, mx, my);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        Line line = lineAt(mx, my);
        if (button != 0 || line == null || line.running() == null) {
            return false;
        }
        int x = listX + listW - 6 - CANCEL_W;
        if (mx < x || mx >= x + CANCEL_W) {
            return false;
        }
        CalcListReply.Running r = line.running();
        if (!r.cancellable() || cancelling.contains(r.id())) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (armedId == r.id() && now < armedUntilMs) {
            armedId = -1;
            cancelling.add(r.id());
            CalcState.cancel(r.id());
        } else {
            armedId = r.id();
            armedUntilMs = now + CANCEL_CONFIRM_MS;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll = Mth.clamp(scroll - delta * 40, 0, maxScroll());
        return true;
    }
}
