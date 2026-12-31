package com.projectinfinity.tabletcurio;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The Hands-slot tag is plain data (data/curios/tags/items/hands.json). The key press goes to the server,
 * which opens the tablet if one is equipped in a Curios slot.
 */
@Mod(TabletCurio.MOD_ID)
public class TabletCurio {
    public static final String MOD_ID = "tabletcurio";
    private static final String PROTOCOL = "1";

    // Both sides accept any remote version, including none, so nobody is refused for having or lacking this mod.
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MOD_ID, "main"), () -> PROTOCOL, remote -> true, remote -> true);

    public TabletCurio() {
        CHANNEL.registerMessage(0, OpenTabletPacket.class, (msg, buf) -> {
        }, buf -> new OpenTabletPacket(), (msg, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player != null) {
                    OpenTablet.open(player);
                }
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    /** Client to server: "open the tablet I have equipped". Carries no data. */
    public record OpenTabletPacket() {
    }
}
