package com.projectinfinity.ae2statusui.mixin;

import appeng.core.sync.packets.CraftingStatusPacket;
import appeng.menu.me.crafting.CraftingStatus;
import com.projectinfinity.ae2statusui.client.Session;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes AE2's crafting status packets (never cancels them). AE2 only hands the packet to a
 * CraftingCPUScreen instance, which our screen is not, so we copy the status into our Session.
 * The original AE2 screen, when it is the one on screen, still receives the packet as usual.
 */
@Mixin(CraftingStatusPacket.class)
public class CraftingStatusPacketMixin {
    @Shadow(remap = false)
    @Final
    private int containerId;

    @Shadow(remap = false)
    @Final
    private CraftingStatus status;

    @Inject(method = "clientPacketData", at = @At("HEAD"), remap = false)
    private void ae2statusui$observe(Player player, CallbackInfo ci) {
        // Same container check as AE2's own handler.
        if (containerId != -1 && (player.containerMenu == null || player.containerMenu.containerId != containerId)) {
            return;
        }
        Session session = Session.current();
        // Match on the container id of the menu our session belongs to (not on object identity).
        if (session != null && (containerId == -1 || session.menu.containerId == containerId)) {
            session.accept(status);
        }
    }
}
