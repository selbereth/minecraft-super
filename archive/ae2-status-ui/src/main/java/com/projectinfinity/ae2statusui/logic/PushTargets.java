package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

/** Works out which neighbouring blocks of a pattern provider it pushes crafting inputs into. */
public final class PushTargets {
    private PushTargets() {
    }

    /**
     * @param partFace  the part's side when the provider is a cable part, else null
     * @param fixedDir  the block provider's fixed push direction, or null for "ALL"
     * @param eligible  for ALL: whether the neighbour on that side is a candidate machine (has a block entity
     *                  and is not an AE2 grid block such as a cable, provider or interface)
     * @return directions from the provider position to the target blocks
     */
    public static List<Direction> select(@Nullable Direction partFace, @Nullable Direction fixedDir,
                                         Predicate<Direction> eligible) {
        List<Direction> out = new ArrayList<>();
        if (partFace != null) {
            out.add(partFace); // a part pushes only out of its own face
        } else if (fixedDir != null) {
            out.add(fixedDir);
        } else {
            for (Direction d : Direction.values()) {
                if (eligible.test(d)) {
                    out.add(d);
                }
            }
        }
        return out;
    }
}
