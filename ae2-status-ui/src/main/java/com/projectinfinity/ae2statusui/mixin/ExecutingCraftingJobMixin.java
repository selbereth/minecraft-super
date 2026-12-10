package com.projectinfinity.ae2statusui.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.crafting.CraftingLink;
import com.projectinfinity.ae2statusui.logic.Recipe;
import com.projectinfinity.ae2statusui.server.JobRecipes;
import com.projectinfinity.ae2statusui.server.RecipeHolder;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Server side of the crafting tree. AE2 forgets a pattern as soon as its last batch is pushed, which is exactly
 * when an item can get stuck in a machine, so we note all patterns when the job starts and save them with it.
 * Injections are optional (require = 0): if AE2 changes, the tree goes away but nothing breaks.
 */
@Mixin(targets = "appeng.crafting.execution.ExecutingCraftingJob", remap = false)
public class ExecutingCraftingJobMixin implements RecipeHolder {
    @Shadow(remap = false)
    @Final
    Map<IPatternDetails, Object> tasks;

    @Unique
    private Set<Recipe<AEKey>> ae2statusui$saved;
    @Unique
    private boolean ae2statusui$whole;

    @Inject(method = "<init>(Lappeng/api/networking/crafting/ICraftingPlan;"
            + "Lappeng/crafting/execution/ExecutingCraftingJob$CraftingDifferenceListener;"
            + "Lappeng/crafting/CraftingLink;Ljava/lang/Integer;)V", at = @At("TAIL"), remap = false, require = 0)
    private void ae2statusui$started(ICraftingPlan plan, @Coerce Object listener, CraftingLink link,
                                     Integer playerId, CallbackInfo ci) {
        ae2statusui$saved = JobRecipes.of(plan.patternTimes().keySet());
        ae2statusui$whole = true;
    }

    @Inject(method = "<init>(Lnet/minecraft/nbt/CompoundTag;"
            + "Lappeng/crafting/execution/ExecutingCraftingJob$CraftingDifferenceListener;"
            + "Lappeng/crafting/execution/CraftingCpuLogic;)V", at = @At("TAIL"), remap = false, require = 0)
    private void ae2statusui$loaded(CompoundTag tag, @Coerce Object listener, @Coerce Object logic,
                                    CallbackInfo ci) {
        ae2statusui$saved = JobRecipes.read(tag);
        ae2statusui$whole = tag.getBoolean(JobRecipes.NBT + "_whole");
        ae2statusui$recipes(); // a job saved without this mod: note its patterns before AE2 forgets finished ones
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"), remap = false, require = 0)
    private void ae2statusui$save(CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag tag = cir.getReturnValue();
        tag.put(JobRecipes.NBT, JobRecipes.write(ae2statusui$recipes()));
        tag.putBoolean(JobRecipes.NBT + "_whole", ae2statusui$whole);
    }

    @Override
    public Set<Recipe<AEKey>> ae2statusui$recipes() {
        if (ae2statusui$saved == null) {
            ae2statusui$saved = new LinkedHashSet<>();
        }
        if (!ae2statusui$whole) {
            ae2statusui$saved.addAll(JobRecipes.of(tasks.keySet()));
        }
        return ae2statusui$saved;
    }

    @Override
    public Collection<IPatternDetails> ae2statusui$pending() {
        return tasks.keySet();
    }

    @Override
    public boolean ae2statusui$complete() {
        return ae2statusui$whole;
    }
}
