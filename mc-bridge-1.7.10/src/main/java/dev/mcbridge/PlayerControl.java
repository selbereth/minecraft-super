package dev.mcbridge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import cpw.mods.fml.common.FMLCommonHandler;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * The control_player tool without go_to: looking, held keys, single clicks, hotbar, drop, inventory and
 * other key bindings.
 */
final class PlayerControl {
    private static final int MAX_TICKS = 600;

    private PlayerControl() {}

    /**
     * Checks the arguments and makes the action. Called on the game thread by {@link ActionRunner#run}; must
     * change nothing (that is for {@link Action#start}).
     *
     * <p>Arguments, all optional, at least one given (the schema is in mcbridge-mcp/tools.json):
     * <ul>
     * <li>keys: list of forward, back, left, right, jump, sneak, sprint, attack, use; held until the end.
     *     Held attack and use also get one press when they start, so that mining begins.</li>
     * <li>click: "attack" or "use", one press.</li>
     * <li>ticks: 1-600, default 20 with keys and 2 without.</li>
     * <li>yaw, pitch (degrees, pitch clamped to -90..90) or look_at {x,y,z} (from the eyes; wins).</li>
     * <li>slot: hotbar 0-8, applied first.</li>
     * <li>drop: "one" or "stack" of the held item.</li>
     * <li>open_inventory: true presses the inventory binding.</li>
     * <li>press_binding: the description of any key binding, such as "key.inventory", or a mod's; an
     *     unknown name is refused with the list of names. Also fire FML's key input event for mods.</li>
     * </ul>
     *
     * <p>The action: needsWorld; limit 600; ends "finished" after its ticks, or "a screen opened". start
     * refuses if a screen is open (the runner has already closed the pause menu).
     *
     * <p>progress() returns: x, y (feet), z, yaw, pitch, health, food, hotbar_slot, held {id, damage, count,
     * name} or null, looking_at {x,y,z,id} or looking_at_entity {type,name} when aimed at something, screen
     * (class name, when one is open). With no world: an empty object.
     */
    static Action create(JsonObject args) {
        String[] known = {"keys", "click", "ticks", "yaw", "pitch", "look_at", "slot", "drop", "open_inventory",
                "press_binding"};
        boolean any = false;
        for (String name : known) any |= Args.has(args, name);
        if (!any) {
            throw new IllegalArgumentException("nothing to do: give at least one of " + String.join(", ", known));
        }
        GameSettings settings = Minecraft.getMinecraft().gameSettings;
        Act a = new Act();

        for (JsonElement e : Args.array(args, "keys")) {
            if (!(e instanceof JsonPrimitive)) throw new IllegalArgumentException("keys must be a list of names");
            KeyBinding key = movementKey(settings, e.getAsString());
            if (!a.keys.contains(key)) a.keys.add(key);
        }
        if (Args.has(args, "click")) {
            String click = Args.string(args, "click");
            if (click.equals("attack")) a.click = settings.keyBindAttack;
            else if (click.equals("use")) a.click = settings.keyBindUseItem;
            else throw new IllegalArgumentException("click must be attack or use");
        }
        a.ticks = Args.integer(args, "ticks", 1, MAX_TICKS, a.keys.isEmpty() ? 2 : 20);
        if (Args.has(args, "yaw")) a.yaw = (float) Args.number(args, "yaw");
        if (Args.has(args, "pitch")) a.pitch = clampPitch(Args.number(args, "pitch"));
        if (Args.has(args, "look_at")) {
            JsonObject at = Args.object(args, "look_at");
            a.lookAt = new double[] {Args.number(at, "x"), Args.number(at, "y"), Args.number(at, "z")};
        }
        if (Args.has(args, "slot")) a.slot = Args.integer(args, "slot", 0, 8);
        if (Args.has(args, "drop")) {
            String drop = Args.string(args, "drop");
            if (!drop.equals("one") && !drop.equals("stack")) {
                throw new IllegalArgumentException("drop must be one or stack");
            }
            a.dropStack = drop.equals("stack");
        }
        a.openInventory = Args.bool(args, "open_inventory", false);
        if (Args.has(args, "press_binding")) a.binding = binding(Args.string(args, "press_binding"));
        return a;
    }

    private static KeyBinding movementKey(GameSettings s, String name) {
        return switch (name) {
            case "forward" -> s.keyBindForward;
            case "back" -> s.keyBindBack;
            case "left" -> s.keyBindLeft;
            case "right" -> s.keyBindRight;
            case "jump" -> s.keyBindJump;
            case "sneak" -> s.keyBindSneak;
            case "sprint" -> s.keyBindSprint;
            case "attack" -> s.keyBindAttack;
            case "use" -> s.keyBindUseItem;
            default -> throw new IllegalArgumentException("unknown key: " + name
                    + " (use forward, back, left, right, jump, sneak, sprint, attack or use)");
        };
    }

    private static KeyBinding binding(String name) {
        TreeSet<String> names = new TreeSet<>();
        for (Object o : KeyBinding.keybindArray) {
            KeyBinding key = (KeyBinding) o;
            if (key.getKeyDescription().equals(name)) return key;
            names.add(key.getKeyDescription());
        }
        throw new IllegalArgumentException("unknown key binding: " + name + ". Bindings: " + String.join(", ", names));
    }

    private static float clampPitch(double pitch) {
        return (float) Math.max(-90, Math.min(90, pitch));
    }

    private static final class Act implements Action {
        final List<KeyBinding> keys = new ArrayList<>();
        KeyBinding click;
        KeyBinding binding;
        int ticks;
        Float yaw;
        Float pitch;
        double[] lookAt;
        Integer slot;
        Boolean dropStack;
        boolean openInventory;

        private final HeldKeys held = new HeldKeys();
        private int done;

        @Override
        public String name() {
            return "control_player";
        }

        /** One more than the most ticks, so that the full time ends "finished". */
        @Override
        public int limit() {
            return ticks + 1;
        }

        @Override
        public void start() {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen != null) {
                throw new IllegalArgumentException("a screen is open (" + mc.currentScreen.getClass().getName()
                        + "); close it with use_screen first");
            }
            EntityClientPlayerMP player = mc.thePlayer;
            if (slot != null) player.inventory.currentItem = slot;
            turn(player);
        }

        private void turn(EntityClientPlayerMP player) {
            Float toYaw = yaw;
            Float toPitch = pitch;
            if (lookAt != null) {
                // Where the crosshair ray starts.
                Vec3 eyes = player.getPosition(1.0F);
                double dx = lookAt[0] - eyes.xCoord;
                double dy = lookAt[1] - eyes.yCoord;
                double dz = lookAt[2] - eyes.zCoord;
                double flat = Math.sqrt(dx * dx + dz * dz);
                // Straight up or down has no heading: keep the one it has.
                toYaw = flat < 1.0E-4 ? null : (float) Math.toDegrees(Math.atan2(dz, dx)) - 90;
                toPitch = clampPitch(-Math.toDegrees(Math.atan2(dy, flat)));
            }
            // The shortest way round, and no interpolation from the old angle.
            if (toYaw != null) {
                player.rotationYaw += MathHelper.wrapAngleTo180_float(toYaw - player.rotationYaw);
                player.prevRotationYaw = player.rotationYaw;
            }
            if (toPitch != null) {
                player.rotationPitch = toPitch;
                player.prevRotationPitch = toPitch;
            }
        }

        @Override
        public String tick() {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen != null) return "a screen opened";
            if (done >= ticks) return "finished";
            done++;
            held.reassert();
            if (done == 1) {
                begin(mc);
            } else if (done == 2 && binding != null && !keys.contains(binding)) {
                held.release(binding);
            }
            return null;
        }

        /** In the first tick, just before the game reads input. */
        private void begin(Minecraft mc) {
            if (dropStack != null) {
                // The server must know the slot before it is told to drop from it.
                mc.playerController.syncCurrentPlayItem();
                mc.thePlayer.dropOneItem(dropStack);
            }
            for (KeyBinding key : keys) {
                held.hold(key);
                if (key == mc.gameSettings.keyBindAttack || key == mc.gameSettings.keyBindUseItem) {
                    HeldKeys.press(key);
                }
            }
            if (click != null && !keys.contains(click)) HeldKeys.press(click);
            if (openInventory) HeldKeys.press(mc.gameSettings.keyBindInventory);
            if (binding != null) pressBinding(mc);
        }

        private void pressBinding(Minecraft mc) {
            held.hold(binding);
            GameSettings s = mc.gameSettings;
            // The game only looks at these two while it reads a real keyboard event.
            if (binding == s.keyBindTogglePerspective) {
                s.thirdPersonView = (s.thirdPersonView + 1) % 3;
                return;
            }
            if (binding == s.keyBindSmoothCamera) {
                s.smoothCamera = !s.smoothCamera;
                return;
            }
            HeldKeys.press(binding);
            // Mods that listen for input events look at their bindings when one arrives.
            if (binding.getKeyCode() < 0) FMLCommonHandler.instance().fireMouseInput();
            else FMLCommonHandler.instance().fireKeyInput();
        }

        @Override
        public void reassert() {
            held.reassert();
        }

        @Override
        public void stop(String reason) {
            held.releaseAll();
        }

        @Override
        public JsonObject progress() {
            JsonObject o = new JsonObject();
            Minecraft mc = Minecraft.getMinecraft();
            EntityClientPlayerMP player = mc.thePlayer;
            if (mc.theWorld == null || player == null) return o;
            o.addProperty("x", round(player.posX));
            o.addProperty("y", round(player.boundingBox.minY));
            o.addProperty("z", round(player.posZ));
            o.addProperty("yaw", round(MathHelper.wrapAngleTo180_float(player.rotationYaw)));
            o.addProperty("pitch", round(player.rotationPitch));
            o.addProperty("health", player.getHealth());
            o.addProperty("food", player.getFoodStats().getFoodLevel());
            o.addProperty("hotbar_slot", player.inventory.currentItem);
            o.add("held", held(player.inventory.getCurrentItem()));
            aim(mc, o);
            if (mc.currentScreen != null) o.addProperty("screen", mc.currentScreen.getClass().getName());
            return o;
        }

        private static JsonElement held(ItemStack stack) {
            if (stack == null || stack.getItem() == null) return com.google.gson.JsonNull.INSTANCE;
            JsonObject o = new JsonObject();
            o.addProperty("id", String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem())));
            o.addProperty("damage", stack.getItemDamage());
            o.addProperty("count", stack.stackSize);
            o.addProperty("name", stack.getDisplayName());
            return o;
        }

        private static void aim(Minecraft mc, JsonObject o) {
            MovingObjectPosition hit = mc.objectMouseOver;
            if (hit == null) return;
            if (hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
                JsonObject block = new JsonObject();
                block.addProperty("x", hit.blockX);
                block.addProperty("y", hit.blockY);
                block.addProperty("z", hit.blockZ);
                block.addProperty("id", String.valueOf(Block.blockRegistry.getNameForObject(
                        mc.theWorld.getBlock(hit.blockX, hit.blockY, hit.blockZ))));
                o.add("looking_at", block);
            } else if (hit.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY && hit.entityHit != null) {
                Entity entity = hit.entityHit;
                String type = EntityList.getEntityString(entity);
                JsonObject e = new JsonObject();
                e.addProperty("type", type != null ? type : entity.getClass().getSimpleName());
                e.addProperty("name", entity.getCommandSenderName());
                o.add("looking_at_entity", e);
            }
        }

        private static double round(double d) {
            return Math.round(d * 100) / 100.0;
        }
    }
}
