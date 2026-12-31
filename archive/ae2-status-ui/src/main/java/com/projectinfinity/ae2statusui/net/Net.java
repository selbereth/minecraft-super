package com.projectinfinity.ae2statusui.net;

import com.projectinfinity.ae2statusui.Ae2StatusUi;
import com.projectinfinity.ae2statusui.client.CalcState;
import com.projectinfinity.ae2statusui.client.LocateTracker;
import com.projectinfinity.ae2statusui.client.RequesterState;
import com.projectinfinity.ae2statusui.client.Session;
import com.projectinfinity.ae2statusui.client.TreeState;
import com.projectinfinity.ae2statusui.logic.RequesterRules;
import com.projectinfinity.ae2statusui.server.CalcTracker;
import com.projectinfinity.ae2statusui.server.RequesterService;
import com.projectinfinity.ae2statusui.server.ServerClocks;
import com.projectinfinity.ae2statusui.server.ServerLocate;
import com.projectinfinity.ae2statusui.server.ServerTree;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The optional link between client and server. Both sides accept every remote version, including none at all,
 * so this mod never gets anyone refused: players without it, with an old client-only version, or joining a
 * server without it all connect as before.
 */
public final class Net {
    /**
     * "2" added the Calculating screen (messages 2 to 4), "3" Locate (5 and 6), "4" shared timers (7 and 8), "5"
     * the Requesters screen (9 to 12). Every version accepts every other.
     */
    private static final String PROTOCOL = "5";
    private static final long MIN_REQUEST_GAP_MS = 200;
    private static final long MIN_CALC_GAP_MS = 250;
    private static final Map<ServerPlayer, Long> LAST_REQUEST = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_CALC_REQUEST = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_CALC_CANCEL_REPLY = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_LOCATE = new WeakHashMap<>();
    private static final long MIN_CLOCK_GAP_MS = 500;
    private static final Map<ServerPlayer, Long> LAST_CLOCK = new WeakHashMap<>();
    private static final Map<ServerPlayer, Integer> LAST_CLOCK_SERIAL = new WeakHashMap<>();
    private static final long MIN_REQUESTER_LIST_GAP_MS = 250;
    private static final long MIN_REQUESTER_SUMMARY_GAP_MS = 500;
    private static final Map<ServerPlayer, Long> LAST_REQUESTER_LIST = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_REQUESTER_SUMMARY = new WeakHashMap<>();
    private static final Map<ServerPlayer, RequesterRules.Bucket> REQUESTER_EDITS = new WeakHashMap<>();

    private static final ResourceLocation CHANNEL_NAME = new ResourceLocation(Ae2StatusUi.MOD_ID, "main");
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            CHANNEL_NAME, () -> PROTOCOL, remote -> true, remote -> true);

    private Net() {
    }

    public static void register() {
        CHANNEL.registerMessage(0, TreeRequest.class, TreeRequest::write, TreeRequest::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                long now = System.currentTimeMillis();
                Long last = LAST_REQUEST.get(player);
                if (last != null && now - last < MIN_REQUEST_GAP_MS) {
                    return;
                }
                LAST_REQUEST.put(player, now);
                TreeReply reply = ServerTree.answer(player, msg.containerId(), msg.root());
                if (reply != null) {
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), reply);
                }
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, TreeReply.class, TreeReply::write, TreeReply::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> TreeState.accept(msg)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, CalcListRequest.class, CalcListRequest::write, CalcListRequest::read,
                (msg, ctx) -> {
                    ctx.get().enqueueWork(() -> {
                        ServerPlayer player = ctx.get().getSender();
                        if (player == null) {
                            return;
                        }
                        long now = System.currentTimeMillis();
                        Long last = LAST_CALC_REQUEST.get(player);
                        if (last != null && now - last < MIN_CALC_GAP_MS) {
                            return;
                        }
                        LAST_CALC_REQUEST.put(player, now);
                        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), CalcTracker.snapshot());
                    });
                    ctx.get().setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(3, CalcListReply.class, CalcListReply::write, CalcListReply::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CalcState.accept(msg)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(4, CalcCancel.class, CalcCancel::write, CalcCancel::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                String message = CalcTracker.cancel(player, msg.id());
                // The cancel always runs; only the large reply is limited. The screen's next poll catches up.
                long now = System.currentTimeMillis();
                Long last = LAST_CALC_CANCEL_REPLY.get(player);
                if (last != null && now - last < MIN_CALC_GAP_MS) {
                    return;
                }
                LAST_CALC_CANCEL_REPLY.put(player, now);
                CalcListReply reply = CalcTracker.snapshot().withMessage(message);
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), reply);
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(5, LocateQuery.class, LocateQuery::write, LocateQuery::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                long now = System.currentTimeMillis();
                Long last = LAST_LOCATE.get(player);
                if (last != null && now - last < MIN_REQUEST_GAP_MS) {
                    return;
                }
                LAST_LOCATE.put(player, now);
                LocateReply reply = ServerLocate.answer(player, msg.containerId(), msg.what());
                if (reply != null) {
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), reply);
                }
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(6, LocateReply.class, LocateReply::write, LocateReply::read, (msg, ctx) -> {
            ctx.get().enqueueWork(
                    () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> LocateTracker.onReply(msg)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(7, ClockRequest.class, ClockRequest::write, ClockRequest::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                long now = System.currentTimeMillis();
                Long last = LAST_CLOCK.get(player);
                Integer lastSerial = LAST_CLOCK_SERIAL.get(player);
                boolean sameCpu = lastSerial != null && lastSerial == msg.detailSerial();
                if (last != null && now - last < (sameCpu ? MIN_CLOCK_GAP_MS : MIN_REQUEST_GAP_MS)) {
                    return; // a click on another CPU is answered sooner
                }
                LAST_CLOCK.put(player, now);
                LAST_CLOCK_SERIAL.put(player, msg.detailSerial());
                ClockReply reply = ServerClocks.answer(player, msg.containerId(), msg.detailSerial());
                if (reply != null) {
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), reply);
                }
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(8, ClockReply.class, ClockReply::write, ClockReply::read, (msg, ctx) -> {
            ctx.get().enqueueWork(
                    () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> Session.acceptClocks(msg)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(9, RequesterQuery.class, RequesterQuery::write, RequesterQuery::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                long now = System.currentTimeMillis();
                Map<ServerPlayer, Long> asked = msg.full() ? LAST_REQUESTER_LIST : LAST_REQUESTER_SUMMARY;
                long gap = msg.full() ? MIN_REQUESTER_LIST_GAP_MS : MIN_REQUESTER_SUMMARY_GAP_MS;
                Long last = asked.get(player);
                if (last != null && now - last < gap) {
                    return; // the next poll covers it
                }
                asked.put(player, now);
                RequesterList reply = RequesterService.list(player, msg);
                if (reply != null) {
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), reply);
                }
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(10, RequesterList.class, RequesterList::write, RequesterList::read, (msg, ctx) -> {
            ctx.get().enqueueWork(
                    () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> RequesterState.accept(msg)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(11, RequesterEdit.class, RequesterEdit::write, RequesterEdit::read, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                boolean allowed = REQUESTER_EDITS
                        .computeIfAbsent(player, p -> new RequesterRules.Bucket(RequesterRules.EDIT_PACKETS,
                                RequesterRules.EDIT_PERIOD_MS))
                        .take(System.currentTimeMillis());
                RequesterEditReply reply = allowed ? RequesterService.edit(player, msg)
                        : RequesterEditReply.all(msg, RequesterRules.Code.RATE_LIMITED);
                if (reply != null) {
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), reply);
                }
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(12, RequesterEditReply.class, RequesterEditReply::write, RequesterEditReply::read,
                (msg, ctx) -> {
                    ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> RequesterState.acceptReply(msg)));
                    ctx.get().setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    /** True if the server we are connected to has a version of this mod that can send trees. */
    @OnlyIn(Dist.CLIENT)
    public static boolean serverHasTree() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection != null && CHANNEL.isRemotePresent(connection.getConnection());
    }

    /** True if the server has a version of this mod with the Calculating screen (protocol 2 or later). */
    @OnlyIn(Dist.CLIENT)
    public static boolean serverHasCalc() {
        return serverProtocolAtLeast(2);
    }

    /** True if the server can locate providers itself (protocol 3 or later). */
    @OnlyIn(Dist.CLIENT)
    public static boolean serverHasLocate() {
        return serverProtocolAtLeast(3);
    }

    /** True if the server times every CPU's rows itself and shares the times (protocol 4 or later). */
    @OnlyIn(Dist.CLIENT)
    public static boolean serverHasClocks() {
        return serverProtocolAtLeast(4);
    }

    /** True if the server can list and edit ME Requesters (protocol 5 or later). */
    @OnlyIn(Dist.CLIENT)
    public static boolean serverHasRequesters() {
        return serverProtocolAtLeast(5);
    }

    @OnlyIn(Dist.CLIENT)
    private static boolean serverProtocolAtLeast(int min) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) {
            return false;
        }
        ConnectionData data = NetworkHooks.getConnectionData(connection.getConnection());
        String remote = data != null ? data.getChannels().get(CHANNEL_NAME) : null;
        return remote != null && protocolAtLeast(remote, min);
    }

    static boolean protocolAtLeast(String version, int min) {
        try {
            return Integer.parseInt(version.trim()) >= min;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
