package com.projectinfinity.tabletcurio;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.ForgeRegistries;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * Opens ProjectE's transmutation screen the way the Transmutation Table block does: with no hand.
 * That container never checks what the player holds, so it stays open while the tablet sits in a Curios slot.
 * ProjectE is reached through the registries only, so this mod does not compile against it.
 * (Forge patches MenuType to implement IForgeMenuType, which adds create(id, inventory, buf).)
 */
final class OpenTablet {
    private static final ResourceLocation TABLET = new ResourceLocation("projecte", "transmutation_tablet");
    // ProjectE registers the transmutation menu under the table block's name.
    private static final ResourceLocation MENU = new ResourceLocation("projecte", "transmutation_table");

    private OpenTablet() {
    }

    static void open(ServerPlayer player) {
        if (player.isSpectator()) {
            return;
        }
        Item tablet = ForgeRegistries.ITEMS.getValue(TABLET);
        MenuType<?> menu = ForgeRegistries.MENU_TYPES.getValue(MENU);
        if (tablet == null || menu == null) {
            return;
        }
        boolean equipped = CuriosApi.getCuriosInventory(player).resolve()
                .flatMap(curios -> curios.findFirstCurio(tablet))
                .isPresent();
        if (!equipped) {
            return;
        }
        NetworkHooks.openScreen(player, new SimpleMenuProvider((windowId, inventory, p) -> {
            // Same data the client is sent below: "false" = no hand, i.e. ProjectE's table constructor.
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            buf.writeBoolean(false);
            return (AbstractContainerMenu) menu.create(windowId, inventory, buf);
        }, Component.translatable("transmutation.projecte.transmute")), buf -> buf.writeBoolean(false));
    }
}
