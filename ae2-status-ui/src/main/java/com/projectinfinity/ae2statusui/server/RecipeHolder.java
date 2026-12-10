package com.projectinfinity.ae2statusui.server;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.Recipe;
import java.util.Collection;
import java.util.Set;

/** Added by mixin to AE2's (and Advanced AE's) running crafting job. */
public interface RecipeHolder {
    /** Every pattern known for this job, including ones already fully pushed. */
    Set<Recipe<AEKey>> ae2statusui$recipes();

    /** False for jobs that started before this mod was on the server: finished patterns may be missing. */
    boolean ae2statusui$complete();

    /** Patterns with crafts still to be sent to a machine (AE2 drops one once its last batch is pushed). */
    Collection<IPatternDetails> ae2statusui$pending();
}
