package com.projectinfinity.tabletcurio;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

public final class ClientEvents {
    // Ctrl+X by default. In this pack it shares that combination only with PneumaticCraft's boots kick.
    public static final KeyMapping OPEN_KEY = new KeyMapping("key.tabletcurio.open", KeyConflictContext.IN_GAME,
            KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, "key.categories.inventory");

    private ClientEvents() {
    }

    @Mod.EventBusSubscriber(modid = TabletCurio.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        @SubscribeEvent
        public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_KEY);
        }
    }

    @Mod.EventBusSubscriber(modid = TabletCurio.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ForgeBus {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            while (OPEN_KEY.consumeClick()) {
                ClientPacketListener connection = mc.getConnection();
                // A server without this mod has no channel to receive the request.
                if (mc.player != null && mc.screen == null && connection != null
                        && TabletCurio.CHANNEL.isRemotePresent(connection.getConnection())) {
                    TabletCurio.CHANNEL.sendToServer(new TabletCurio.OpenTabletPacket());
                }
            }
        }
    }
}
