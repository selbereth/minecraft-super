package dev.mcbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.entity.EntityList;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

/** Reads of the player and what is around them. Call on the game thread only. */
final class GameReader {
    private static final int NBT_CAP = 2000;
    private static final String[] FACING = {"south", "west", "north", "east"};
    private static final String[] ARMOR = {"boots", "leggings", "chestplate", "helmet"};

    private GameReader() {}

    private static EntityClientPlayerMP requirePlayer() {
        EntityClientPlayerMP player = Minecraft.getMinecraft().thePlayer;
        if (player == null || Minecraft.getMinecraft().theWorld == null) {
            throw new IllegalArgumentException("no world is loaded");
        }
        return player;
    }

    static JsonObject player() {
        EntityClientPlayerMP player = requirePlayer();
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.theWorld;
        // On the client posY is at eye height; the feet are at the bottom of the bounding box.
        double feet = player.boundingBox.minY;

        JsonObject o = new JsonObject();
        o.addProperty("x", player.posX);
        o.addProperty("y", feet);
        o.addProperty("z", player.posZ);
        o.addProperty("dimension", player.dimension);
        o.addProperty("yaw", MathHelper.wrapAngleTo180_float(player.rotationYaw));
        o.addProperty("pitch", player.rotationPitch);
        o.add("facing", new JsonPrimitive(FACING[MathHelper.floor_double(player.rotationYaw / 90.0 + 0.5) & 3]));
        o.addProperty("health", player.getHealth());
        o.addProperty("max_health", player.getMaxHealth());
        o.addProperty("food", player.getFoodStats().getFoodLevel());
        o.add("standing_on", block(world, MathHelper.floor_double(player.posX),
                MathHelper.floor_double(feet - 0.01), MathHelper.floor_double(player.posZ)));

        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            o.add("looking_at", block(world, hit.blockX, hit.blockY, hit.blockZ));
        } else if (hit != null && hit.entityHit != null) {
            JsonObject entity = new JsonObject();
            entity.addProperty("type", EntityList.getEntityString(hit.entityHit));
            entity.addProperty("name", hit.entityHit.getCommandSenderName());
            o.add("looking_at_entity", entity);
        }
        return o;
    }

    private static JsonObject block(World world, int x, int y, int z) {
        Block block = world.getBlock(x, y, z);
        JsonObject o = new JsonObject();
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        o.addProperty("id", Block.blockRegistry.getNameForObject(block));
        o.addProperty("metadata", world.getBlockMetadata(x, y, z));
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null) {
            o.addProperty("block_entity", tile.getClass().getName());
            try {
                NBTTagCompound tag = new NBTTagCompound();
                tile.writeToNBT(tag);
                o.addProperty("block_entity_data", cap(tag.toString()));
            } catch (RuntimeException e) {
                // Some mods' block entities can only be saved on the server.
                o.addProperty("block_entity_data_error", e.getClass().getSimpleName());
            }
        }
        return o;
    }

    static JsonObject inventory(boolean heldOnly) {
        EntityClientPlayerMP player = requirePlayer();
        JsonObject o = new JsonObject();
        o.addProperty("selected_slot", player.inventory.currentItem);
        ItemStack held = player.inventory.getCurrentItem();
        o.add("held", held == null ? null : item(held));
        if (heldOnly) return o;

        JsonArray armor = new JsonArray();
        for (int i = 0; i < player.inventory.armorInventory.length; i++) {
            ItemStack stack = player.inventory.armorInventory[i];
            if (stack == null) continue;
            JsonObject slot = item(stack);
            slot.addProperty("slot", ARMOR[i]);
            armor.add(slot);
        }
        o.add("armor", armor);
        JsonArray main = new JsonArray();
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null) continue;
            JsonObject slot = item(stack);
            slot.addProperty("slot", i);
            main.add(slot);
        }
        o.add("inventory", main);
        return o;
    }

    private static JsonObject item(ItemStack stack) {
        JsonObject o = new JsonObject();
        o.addProperty("id", Item.itemRegistry.getNameForObject(stack.getItem()));
        o.addProperty("damage", stack.getItemDamage());
        o.addProperty("count", stack.stackSize);
        try {
            o.addProperty("name", stack.getDisplayName());
        } catch (RuntimeException e) {
            o.addProperty("name_error", e.getClass().getSimpleName()); // a mod's own naming code failed
        }
        if (stack.hasTagCompound()) o.addProperty("nbt", cap(stack.getTagCompound().toString()));
        return o;
    }

    private static String cap(String text) {
        return text.length() <= NBT_CAP ? text : text.substring(0, NBT_CAP) + "...(cut)";
    }
}
