package com.projectinfinity.ae2statusui.server;

import appeng.api.stacks.AEKey;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.menu.me.crafting.CraftingCPUMenu;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.Recipe;
import com.projectinfinity.ae2statusui.logic.RecipeWalk;
import com.projectinfinity.ae2statusui.mixin.CraftingCpuLogicAccessor;
import com.projectinfinity.ae2statusui.mixin.CraftingCpuMenuAccessor;
import com.projectinfinity.ae2statusui.net.TreeReply;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** Answers a tree request for the CPU the player is looking at, and nothing else. */
public final class ServerTree {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean warned;

    private ServerTree() {
    }

    @Nullable
    public static TreeReply answer(ServerPlayer player, int containerId, AEKey root) {
        if (!(player.containerMenu instanceof CraftingCPUMenu menu) || menu.containerId != containerId) {
            return null; // the screen was closed meanwhile
        }
        if (root == null) {
            return null; // a key type this server does not know; the reply could not even name it
        }
        try {
            Object job = jobOf(menu);
            if (job instanceof RecipeHolder holder) {
                List<Recipe<AEKey>> under = RecipeWalk.under(root, holder.ae2statusui$recipes());
                TreeReply.State state = holder.ae2statusui$complete() ? TreeReply.State.OK : TreeReply.State.PARTIAL;
                return new TreeReply(containerId, root, state, under);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!warned) {
                warned = true;
                LOGGER.warn("[ae2statusui] could not read the crafting job; the tree is unavailable", e);
            }
        }
        return new TreeReply(containerId, root, TreeReply.State.UNAVAILABLE, List.of());
    }

    @Nullable
    private static Object jobOf(CraftingCPUMenu menu) throws ReflectiveOperationException {
        // Advanced AE adds its own CPU field to this menu. Read by reflection: the mod is optional.
        // Check it first: switching to a quantum CPU sets it but leaves AE2's own cpu field on the old CPU.
        Object advanced = read(menu, CraftingCPUMenu.class, "advancedAE$advCpu");
        if (advanced != null) {
            Object logic = advanced.getClass().getField("craftingLogic").get(advanced);
            return read(logic, logic.getClass(), "job");
        }
        CraftingCPUCluster cpu = ((CraftingCpuMenuAccessor) menu).ae2statusui$cpu();
        if (cpu != null) {
            return ((CraftingCpuLogicAccessor) (Object) cpu.craftingLogic).ae2statusui$job();
        }
        return null;
    }

    @Nullable
    private static Object read(Object target, Class<?> owner, String name) throws IllegalAccessException {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }
}
