package com.projectinfinity.ae2statusui.client;

import com.projectinfinity.ae2statusui.net.CalcCancel;
import com.projectinfinity.ae2statusui.net.CalcListReply;
import com.projectinfinity.ae2statusui.net.CalcListRequest;
import com.projectinfinity.ae2statusui.net.Net;
import org.jetbrains.annotations.Nullable;

/** What the server last said about its crafting calculations, for the Calculating screen. */
public final class CalcState {
    private static final long REFRESH_MS = 1_000;
    private static final long MESSAGE_MS = 6_000;

    @Nullable
    private static CalcListReply last;
    private static long receivedMs;
    private static long askedMs;
    private static String message = "";
    private static long messageMs;

    private CalcState() {
    }

    /** Asks the server again once a second while the screen is open. */
    static void poll(long nowMs) {
        if (nowMs - askedMs >= REFRESH_MS) {
            askedMs = nowMs;
            Net.CHANNEL.sendToServer(new CalcListRequest());
        }
    }

    static void cancel(long id) {
        Net.CHANNEL.sendToServer(new CalcCancel(id));
    }

    /** Forgets everything; called when the screen opens, so it never shows another server's list. */
    static void reset() {
        last = null;
        askedMs = 0;
        message = "";
    }

    @Nullable
    static CalcListReply last() {
        return last;
    }

    static long ageMs(long nowMs) {
        return nowMs - receivedMs;
    }

    /** The server's answer to the last cancel, for a few seconds. */
    static String message(long nowMs) {
        return nowMs - messageMs < MESSAGE_MS ? message : "";
    }

    public static void accept(CalcListReply reply) {
        last = reply;
        receivedMs = System.currentTimeMillis();
        if (!reply.message().isEmpty()) {
            message = reply.message();
            messageMs = receivedMs;
        }
    }
}
