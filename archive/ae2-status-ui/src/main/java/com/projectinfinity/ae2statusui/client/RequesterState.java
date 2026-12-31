package com.projectinfinity.ae2statusui.client;

import appeng.api.stacks.AEKey;
import appeng.menu.me.crafting.CraftingCPUMenu;
import com.projectinfinity.ae2statusui.logic.RequesterRules;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import com.projectinfinity.ae2statusui.logic.RequesterUndo;
import com.projectinfinity.ae2statusui.logic.RequesterUndo.Change;
import com.projectinfinity.ae2statusui.logic.RequesterView;
import com.projectinfinity.ae2statusui.net.Net;
import com.projectinfinity.ae2statusui.net.RequesterEdit;
import com.projectinfinity.ae2statusui.net.RequesterEditReply;
import com.projectinfinity.ae2statusui.net.RequesterList;
import com.projectinfinity.ae2statusui.net.RequesterQuery;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

/**
 * What the server last said about the ME Requesters of the open menu, the edits it has not shown yet, and what the
 * Requesters screen remembers until logout. Client thread only.
 */
public final class RequesterState {
    private static final long SUMMARY_MS = 2_000;
    private static final long FULL_MS = 1_000;
    private static final long FULL_GAP_MS = 300; // the server drops full queries closer together than 250 ms
    private static final long REPLY_TIMEOUT_MS = 5_000;
    private static final long MESSAGE_MS = 6_000;
    private static final long FLASH_MS = 3_000;

    /** One value of one slot that was sent and is not in a snapshot yet. */
    private record Field(RequesterView.Id id, Op op) {
    }

    /** A highlighted row: a new one, or one an edit failed on. */
    record Flash(String text, boolean bad, long untilMs) {
    }

    /** One action of the user, sent as one or more packets. */
    private static final class Batch {
        final List<Change<AEKey>> changes;
        final List<RequesterEdit> packets;
        final RequesterEditReply[] replies;
        final boolean undoing;
        final long sentMs = System.currentTimeMillis();
        int left;

        Batch(List<Change<AEKey>> changes, List<RequesterEdit> packets, boolean undoing) {
            this.changes = changes;
            this.packets = packets;
            this.replies = new RequesterEditReply[packets.size()];
            this.undoing = undoing;
            this.left = packets.size();
        }
    }

    // ---- the open menu

    @Nullable
    private static CraftingCPUMenu menu;
    private static int inRange;
    @Nullable
    private static RequesterList last;
    private static long summaryAskedMs;
    private static long fullAskedMs;
    private static boolean askNow;
    private static int nextOpId;
    private static final List<Batch> batches = new ArrayList<>();
    /** Answered edits that {@link #last} includes, while the screen may still show an older snapshot. */
    private static final List<Batch> settled = new ArrayList<>();
    private static final Map<Field, Long> sent = new HashMap<>();
    private static final Map<RequesterView.Id, Flash> flashes = new HashMap<>();
    private static List<Change<AEKey>> undo = List.of();
    @Nullable
    private static RequesterView.Id added;
    private static String message = "";
    private static boolean messageBad;
    private static long messageMs;

    // ---- remembered until logout

    static RequesterView.Filter filter = RequesterView.Filter.ALL;
    static String search = "";
    static double scroll;

    private RequesterState() {
    }

    /** Drops everything that belongs to another menu. */
    private static void bind(CraftingCPUMenu open) {
        if (menu == open) {
            return;
        }
        menu = open;
        inRange = 0;
        last = null;
        summaryAskedMs = 0;
        fullAskedMs = 0;
        askNow = false;
        batches.clear();
        settled.clear();
        sent.clear();
        flashes.clear();
        undo = List.of();
        added = null;
        message = "";
    }

    static void logout() {
        menu = null; // the next bind drops the rest
        last = null;
        filter = RequesterView.Filter.ALL;
        search = "";
        scroll = 0;
    }

    /** From the status screen: asks how many requesters are in range, every 2 s. */
    static void pollSummary(CraftingCPUMenu open, long nowMs) {
        bind(open);
        if (nowMs - summaryAskedMs >= SUMMARY_MS && Net.serverHasRequesters()) {
            summaryAskedMs = nowMs;
            Net.CHANNEL.sendToServer(new RequesterQuery(open.containerId, false));
        }
    }

    /** From the Requesters screen: asks for the list every second, and soon after an edit was answered. */
    static void poll(CraftingCPUMenu open, long nowMs) {
        bind(open);
        batches.removeIf(b -> {
            if (b.left == 0 || nowMs - b.sentMs < REPLY_TIMEOUT_MS) {
                return false;
            }
            forget(b);
            if (b.undoing) {
                keepUndo(b.changes);
            }
            say("No answer from the server to the last edit.", true);
            return true;
        });
        if (nowMs - fullAskedMs >= (askNow ? FULL_GAP_MS : FULL_MS) && Net.serverHasRequesters()) {
            fullAskedMs = nowMs;
            askNow = false;
            Net.CHANNEL.sendToServer(new RequesterQuery(open.containerId, true));
        }
    }

    static int inRange(CraftingCPUMenu open) {
        return menu == open ? inRange : 0;
    }

    /** The last full list for the open menu, or null if none has arrived. */
    @Nullable
    static RequesterList list() {
        return last;
    }

    public static void accept(RequesterList list) {
        if (menu == null || list.containerId() != menu.containerId) {
            return;
        }
        inRange = list.inRange();
        if (!list.full()) {
            return;
        }
        last = list;
        // The server answers in order, so this snapshot has every edit whose reply is already here.
        batches.removeIf(b -> b.left == 0 && settled.add(b));
    }

    /** The screen now shows {@link #list}: the sent values it includes need no override any more. */
    static void showing() {
        settled.forEach(RequesterState::forget);
        settled.clear();
    }

    private static void forget(Batch b) {
        for (Change<AEKey> c : b.changes) {
            if (c.dim() != null) {
                sent.remove(field(c), shownValue(c));
            }
        }
    }

    private static Field field(Change<AEKey> c) {
        return new Field(new RequesterView.Id(c.dim(), c.pos(), c.slot()), c.op());
    }

    private static Long shownValue(Change<AEKey> c) {
        return c.op() == Op.REMOVE || c.op() == Op.ADD ? 1L : c.newValue();
    }

    /** The value to show and to build the next edit on: what was last sent, else the snapshot's. */
    static long value(RequesterView.Id id, Op op, long snapshot) {
        return sent.getOrDefault(new Field(id, op), snapshot);
    }

    static boolean pending(RequesterView.Id id, Op op) {
        return sent.containsKey(new Field(id, op));
    }

    /** Sends one user action. Only call this for something the user confirmed. */
    static void send(List<Change<AEKey>> changes) {
        send(changes, false);
    }

    private static void send(List<Change<AEKey>> changes, boolean undoing) {
        if (menu == null || !Net.serverHasRequesters()) {
            return;
        }
        List<Change<AEKey>> fit = new ArrayList<>(changes);
        if (fit.removeIf(c -> c.op() == Op.ADD && !fits(c.key()))) {
            say("An item's data is too large to send; it was left out.", true);
        }
        if (fit.isEmpty()) {
            return;
        }
        List<String> dims = last == null ? List.of()
                : last.requesters().stream().map(r -> r.dim().toString()).distinct().toList();
        List<RequesterEdit> packets = RequesterEdit.split(menu.containerId, nextOpId, dims, fit);
        nextOpId += packets.size();
        batches.add(new Batch(fit, packets, undoing));
        for (Change<AEKey> c : fit) {
            if (c.dim() != null) {
                sent.put(field(c), shownValue(c));
            }
        }
        packets.forEach(Net.CHANNEL::sendToServer);
    }

    /** Whether an ADD of this key is small enough to send. */
    static boolean fits(@Nullable AEKey key) {
        if (key == null) {
            return false;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            AEKey.writeKey(buf, key);
            return buf.readableBytes() <= RequesterEdit.MAX_KEY_BYTES;
        } finally {
            buf.release();
        }
    }

    static void undo() {
        if (batches.stream().anyMatch(b -> b.left > 0)) {
            say("Still waiting for the server; press Ctrl+Z again in a moment.", false);
        } else if (undo.isEmpty()) {
            say("Nothing to undo.", false);
        } else {
            List<Change<AEKey>> changes = undo;
            undo = List.of();
            send(changes, true);
        }
    }

    /** Puts an undo that was not done back for another Ctrl+Z, unless a newer edit has its own by now. */
    private static void keepUndo(List<Change<AEKey>> changes) {
        if (undo.isEmpty()) {
            undo = changes;
        }
    }

    public static void acceptReply(RequesterEditReply reply) {
        if (menu == null || reply.containerId() != menu.containerId) {
            return;
        }
        for (Batch b : batches) {
            for (int i = 0; i < b.packets.size(); i++) {
                if (b.packets.get(i).opId() == reply.opId() && b.replies[i] == null) {
                    b.replies[i] = reply;
                    askNow = true;
                    if (--b.left == 0) {
                        finish(b);
                    }
                    return;
                }
            }
        }
    }

    private static void finish(Batch b) {
        long now = System.currentTimeMillis();
        List<Change<AEKey>> applied = new ArrayList<>();
        List<Code> codes = new ArrayList<>();
        Set<String> reasons = new LinkedHashSet<>();
        int ok = 0;
        int k = 0;
        for (int p = 0; p < b.packets.size(); p++) {
            RequesterEdit packet = b.packets.get(p);
            List<RequesterEditReply.Result> results = b.replies[p].results();
            for (int i = 0; i < packet.entries().size(); i++, k++) {
                Change<AEKey> c = b.changes.get(k);
                RequesterEditReply.Result r = i < results.size() ? results.get(i) : null;
                Code code = r == null ? Code.FAILED : r.code();
                if (c.dim() == null && code == Code.OK && r.dimIndex() >= 0 && r.dimIndex() < packet.dims().size()) {
                    c = c.at(packet.dims().get(r.dimIndex()).toString(), r.pos(), r.slot(), r.keyHash());
                }
                RequesterView.Id id = c.dim() == null ? null : new RequesterView.Id(c.dim(), c.pos(), c.slot());
                if (code == Code.OK) {
                    ok++;
                    if (c.op() == Op.ADD && id != null) {
                        added = id;
                    }
                } else {
                    reasons.add(reason(code));
                    if (id != null) {
                        sent.remove(field(c), shownValue(c));
                        flashes.put(id, new Flash(reason(code), true, now + FLASH_MS));
                    }
                }
                applied.add(c);
                // An ADD whose slot the reply could not name can't be taken back.
                codes.add(c.dim() == null && code == Code.OK ? Code.FAILED : code);
            }
        }
        int lost = 0; // edits that went through but can't be taken back
        if (b.undoing) {
            keepUndo(RequesterUndo.notDone(applied, codes));
        } else if (ok > 0) {
            List<Change<AEKey>> inverse = RequesterUndo.inverse(applied, codes);
            undo = inverse.stream()
                    .filter(c -> c.acceptable() && (c.op() != Op.ADD || fits(c.key())))
                    .toList();
            lost = inverse.size() - undo.size();
        }
        int skipped = k - ok;
        String text = ok + (b.undoing ? " undone" : " changed");
        if (skipped > 0) {
            text += ", " + skipped + " skipped: " + String.join(", ", reasons);
        }
        if (lost > 0) {
            text += ", Ctrl+Z can't bring back " + lost;
        }
        say(text, skipped > 0 || lost > 0);
    }

    private static String reason(Code code) {
        return switch (code) {
            case OK -> "done";
            case GONE -> "requester gone";
            case OUT_OF_RANGE -> "out of range";
            case CHANGED -> "changed meanwhile";
            case LOCKED -> "crafting";
            case BAD_VALUE -> "value not allowed";
            case NO_FREE_SLOT -> "no free slot";
            case DENIED -> "not allowed";
            case RATE_LIMITED -> "too many edits, wait a moment";
            case FAILED -> "server error";
        };
    }

    static boolean valid(Op op, long value) {
        return op == Op.SET_KEEP ? RequesterRules.validKeep(value) : RequesterRules.validBatch(value);
    }

    /** The slot a successful ADD went to; the screen clears it once it has shown the row. */
    @Nullable
    static RequesterView.Id added() {
        return added;
    }

    static void shownAdded() {
        if (added != null) {
            flashes.put(added, new Flash("new", false, System.currentTimeMillis() + FLASH_MS));
            added = null;
        }
    }

    @Nullable
    static Flash flash(RequesterView.Id id, long nowMs) {
        Flash f = flashes.get(id);
        return f != null && nowMs < f.untilMs() ? f : null;
    }

    static void say(String text, boolean bad) {
        message = text;
        messageBad = bad;
        messageMs = System.currentTimeMillis();
    }

    static String message(long nowMs) {
        return nowMs - messageMs < MESSAGE_MS ? message : "";
    }

    static boolean messageBad() {
        return messageBad;
    }
}
