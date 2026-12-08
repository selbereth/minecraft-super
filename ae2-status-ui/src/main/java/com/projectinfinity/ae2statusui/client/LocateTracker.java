package com.projectinfinity.ae2statusui.client;

import appeng.api.networking.IInWorldGridNodeHost;
import appeng.block.crafting.PatternProviderBlock;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.compat.ExtendedAeCompat;
import com.projectinfinity.ae2statusui.logic.LocateRequest;
import com.projectinfinity.ae2statusui.logic.MachineOpen;
import com.projectinfinity.ae2statusui.logic.PushTargets;
import com.projectinfinity.ae2statusui.net.LocateReply;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * "Locate". A server with this mod answers {@link #onReply} with every provider and machine it found. Without
 * it we fall back to ExtendedAE Plus and follow its answer one step further: it makes the server open the provider's GUI and send a
 * highlight packet for the provider; an observe-only mixin hands that packet's data here. If the player just
 * clicked L in our screen, we work out which machine(s) the provider pushes into (from the client's copy of the
 * level), highlight them with ExtendedAE's own renderer and print what they are.
 * Opening the machine's GUI is not done: the server only accepts a block use within reach of the player.
 */
public final class LocateTracker {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final LocateRequest REQUEST = new LocateRequest();
    private static int askedContainer = -1;
    private static String askedName = "";

    private LocateTracker() {
    }

    /** Called when the player clicks L for an item. */
    public static void markPending(String itemName) {
        REQUEST.request(System.currentTimeMillis());
    }

    /**
     * True once for the provider menu that the server opens because of our L click. ExtendedAE Plus's handler
     * always opens the provider GUI; the caller cancels that screen and closes the container.
     */
    public static boolean takeSuppressProviderScreen() {
        return REQUEST.takeSuppress(System.currentTimeMillis());
    }

    /** Main thread. Data of ExtendedAE Plus's SetBlockHighlightS2CPacket. */
    public static void onProviderHighlight(BlockPos pos, @Nullable Direction face, ResourceLocation dim, long durationMs) {
        long now = System.currentTimeMillis();
        if (!REQUEST.takeHighlight(now)) {
            return; // a highlight we did not ask for
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        try {
            follow(mc, level, pos, face, dim, durationMs, now);
        } catch (Throwable t) {
            LOGGER.warn("[ae2statusui] could not follow provider at {}", pos, t);
        }
    }

    /** Called for an L click that goes to a server with this mod. */
    public static void markAsked(int containerId, String itemName) {
        askedContainer = containerId;
        askedName = itemName;
    }

    /** Main thread. Returns to the world with boxes around what was found, or says on the screen why nothing was. */
    public static void onReply(LocateReply reply) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || reply.containerId() != askedContainer
                || mc.player.containerMenu.containerId != askedContainer) {
            return; // the screen that asked is gone
        }
        askedContainer = -1;
        if (reply.result() != LocateReply.Result.FOUND) {
            String why = reply.result() == LocateReply.Result.NONE
                    ? "nothing on this network has a pattern for " + askedName + " right now"
                    : "the network could not be read";
            sayBoth(mc, Component.literal("Locate: " + why + ".").withStyle(ChatFormatting.GOLD));
            if (mc.screen instanceof StatusScreen screen) {
                screen.locateFailed("Locate: " + why + ".");
            }
            return;
        }
        mc.player.closeContainer();
        try {
            show(mc, mc.level, reply);
        } catch (Throwable t) {
            LOGGER.warn("[ae2statusui] could not show the located provider", t);
        }
    }

    private static void show(Minecraft mc, ClientLevel level, LocateReply reply) {
        long now = System.currentTimeMillis();
        boolean canHighlight = ModList.get().isLoaded(ExtendedAeCompat.MOD_ID);
        for (LocateReply.Spot spot : reply.spots()) {
            ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, spot.dim());
            boolean here = level.dimension().equals(dim);
            double blocks = here ? Math.sqrt(mc.player.blockPosition().distSqr(spot.pos())) : 0;
            long until = now + (long) (6000 * Math.max(2, Math.min(30, blocks / 8)));
            MutableComponent line = Component.literal(spot.emitter() ? "Level emitter: " : "Provider: ")
                    .append(spot.name()).append(" at " + spot.pos().toShortString());
            if (!here) {
                line.append(" in " + spot.dim());
            }
            if (!spot.online()) {
                line.append(" (offline: no power or channel)");
            }
            say(mc, line.withStyle(spot.online() ? ChatFormatting.AQUA : ChatFormatting.GOLD));
            if (canHighlight) {
                ExtendedAeCompat.highlight(spot.pos(), dim, until);
            }
            for (LocateReply.Target target : spot.targets()) {
                say(mc, Component.literal("  pushes into ").append(target.name())
                        .append(" at " + target.pos().toShortString()).withStyle(ChatFormatting.AQUA));
                if (canHighlight) {
                    ExtendedAeCompat.highlight(target.pos(), dim, until);
                }
            }
        }
        if (reply.total() > reply.spots().size()) {
            say(mc, Component.literal("  and " + (reply.total() - reply.spots().size()) + " more providers.")
                    .withStyle(ChatFormatting.GRAY));
        }
        LocateReply.Spot first = reply.spots().get(0);
        BlockPos machine = first.targets().isEmpty() ? first.pos() : first.targets().get(0).pos();
        mc.player.displayClientMessage(Component.literal("Located " + askedName + " at " + machine.toShortString()
                + (reply.total() > 1 ? " (" + reply.total() + " providers, see chat)" : ""))
                .withStyle(ChatFormatting.AQUA), true);
        // Open the machine only when there is no doubt which one it is.
        if (reply.total() == 1 && first.targets().size() == 1 && level.dimension().location().equals(first.dim())
                && level.getBlockEntity(machine) != null) {
            tryOpenMachine(mc, level, machine);
        }
    }

    private static void say(Minecraft mc, Component c) {
        mc.player.displayClientMessage(c, false);
    }

    /** Chat line plus the action bar, so it is seen without opening chat. */
    private static void sayBoth(Minecraft mc, Component c) {
        mc.player.displayClientMessage(c, false);
        mc.player.displayClientMessage(c, true);
    }

    private static void follow(Minecraft mc, ClientLevel level, BlockPos pos, @Nullable Direction face,
                               ResourceLocation dim, long durationMs, long now) {
        if (!level.dimension().location().equals(dim)) {
            say(mc, Component.literal("Locate: the provider is in " + dim + ", you are in "
                    + level.dimension().location() + ". Showing only the provider; the machine cannot be found from here.")
                    .withStyle(ChatFormatting.GOLD));
            return;
        }
        if (!level.isLoaded(pos)) {
            say(mc, Component.literal("Locate: the provider's chunk is not loaded on your client, so its target machine "
                    + "cannot be found. Showing only the provider.").withStyle(ChatFormatting.GOLD));
            return;
        }
        BlockState providerState = level.getBlockState(pos);
        Direction fixed = null;
        if (face == null && providerState.hasProperty(PatternProviderBlock.PUSH_DIRECTION)) {
            // AE2 and ExtendedAE providers share this property; ALL gives a null direction.
            fixed = providerState.getValue(PatternProviderBlock.PUSH_DIRECTION).getDirection();
        }
        List<Direction> dirs = PushTargets.select(face, fixed, d -> isMachineCandidate(level, pos.relative(d)));
        LOGGER.info("[ae2statusui] provider at {} face {} push {} -> {} target direction(s)", pos, face, fixed, dirs.size());

        boolean canHighlight = ModList.get().isLoaded(ExtendedAeCompat.MOD_ID);
        int shown = 0;
        BlockPos single = null;
        for (Direction d : dirs) {
            BlockPos target = pos.relative(d);
            if (!level.isLoaded(target)) {
                say(mc, Component.literal("Locate: the machine next to the provider is in a chunk that is not loaded "
                        + "on your client.").withStyle(ChatFormatting.GOLD));
                continue;
            }
            BlockState state = level.getBlockState(target);
            if (state.isAir()) {
                continue;
            }
            if (canHighlight) {
                ExtendedAeCompat.highlight(target, level.dimension(), now + durationMs);
            }
            sayBoth(mc, Component.literal("Pushes into: ").append(state.getBlock().getName())
                    .append(" at " + target.getX() + " " + target.getY() + " " + target.getZ())
                    .withStyle(ChatFormatting.AQUA));
            shown++;
            single = target;
        }
        if (shown == 0) {
            sayBoth(mc, Component.literal("Locate: no machine found next to the provider (it has no block entity "
                    + "neighbour that is not part of the ME network).").withStyle(ChatFormatting.GOLD));
        } else if (shown == 1 && dirs.size() == 1 && level.getBlockEntity(single) != null) {
            tryOpenMachine(mc, level, single);
        }
    }

    /**
     * Opens the machine's GUI with a normal main-hand right-click when that is safe (see MachineOpen): exactly one
     * target, within the server's reach, not sneaking, empty main hand or an empty hotbar slot selected for the click.
     * Server rule: ServerGamePacketListenerImpl.handleUseItemOn requires player.canReach(pos, 1.5), i.e. eye to
     * block centre within blockReach + 1.5 (Forge 47.4.28), plus the hit location inside the block.
     */
    private static void tryOpenMachine(Minecraft mc, ClientLevel level, BlockPos target) {
        var player = mc.player;
        if (mc.gameMode == null || player.isSpectator()) {
            return;
        }
        Vec3 centre = Vec3.atCenterOf(target);
        Vec3 eye = player.getEyePosition();
        boolean inRange = MachineOpen.inRange(eye.distanceToSqr(centre), player.getBlockReach());
        boolean[] empty = new boolean[9];
        for (int i = 0; i < 9; i++) {
            empty[i] = player.getInventory().getItem(i).isEmpty();
        }
        int selected = player.getInventory().selected;
        MachineOpen.Decision d = MachineOpen.decide(1, inRange, player.isShiftKeyDown(), empty, selected);
        switch (d.reason()) {
            case SNEAKING -> say(mc, Component.literal("Stop sneaking to open machines directly.")
                    .withStyle(ChatFormatting.GRAY));
            case NO_EMPTY_HOTBAR_SLOT -> say(mc, Component.literal("Empty a hotbar slot to open machines directly.")
                    .withStyle(ChatFormatting.GRAY));
            default -> {
            }
        }
        if (d.kind() == MachineOpen.Kind.NONE) {
            return;
        }
        // Face pointing toward the player, hit point on that face, like a real click.
        Direction face = Direction.getNearest(eye.x - centre.x, eye.y - centre.y, eye.z - centre.z);
        Vec3 hit = centre.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        BlockHitResult result = new BlockHitResult(hit, face, target, false);
        var inv = player.getInventory();
        inv.selected = d.slot();
        try {
            // useItemOn sends the carried-slot packet first (vanilla), then the use packet; MAIN_HAND only.
            LOGGER.info("[ae2statusui] opening machine at {} from slot {} (was {})", target, d.slot(), selected);
            mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, result);
        } finally {
            inv.selected = selected; // the next client tick sends the carried-slot packet back
        }
    }

    /** A neighbour that has a block entity and is not an AE2 grid block (cable, provider, interface...). */
    private static boolean isMachineCandidate(ClientLevel level, BlockPos p) {
        if (!level.isLoaded(p)) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(p);
        return be != null && !(be instanceof IInWorldGridNodeHost);
    }
}
