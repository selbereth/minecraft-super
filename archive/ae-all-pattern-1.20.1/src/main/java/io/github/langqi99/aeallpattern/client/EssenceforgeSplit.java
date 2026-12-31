package io.github.langqi99.aeallpattern.client;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.GenericStack;
import io.github.langqi99.aeallpattern.AeAllPattern;
import io.github.langqi99.aeallpattern.aggregate.AggregateMetadataView;
import io.github.langqi99.aeallpattern.aggregate.AggregatePatternKind;
import io.github.langqi99.aeallpattern.aggregate.AggregateRecipe;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.event.TickEvent;

/**
 * Project Infinity client-side tweak for the Essenceforge (Masterful Machinery).
 *
 * <p>AE2 only treats a pattern's first output as craftable, so the stock scan (one child per
 * tier recipe with every essence of the tier as outputs) makes only one essence per tier
 * craftable. This rewrites the scanned list before it is uploaded: every tier recipe becomes one
 * child per essence, with ether as the only input. The seeds are left out because they stay
 * parked in the machine. One child crafts {@link #BATCH} machine runs.
 *
 * <p>The server stores client-supplied processing children as they are, so nothing changes on
 * the server. Stock clients of other players re-scan at server start and would put back the
 * unsplit list; {@link #onClientTick} notices that and splits it again while this client is online.
 */
public final class EssenceforgeSplit {
    public static final ResourceLocation CONTROLLER = new ResourceLocation("mm", "essenceforge_controller");
    private static final ResourceLocation ETHER = new ResourceLocation("industrialforegoing", "ether_gas");
    /** Machine runs per pattern craft. The SFM program expects these ether amounts per craft. */
    public static final int BATCH = 16;
    private static final int CHECK_INTERVAL_TICKS = 200;
    private static final int RETRY_COOLDOWN_TICKS = 1200;
    private static int ticks;
    private static int cooldown;

    private EssenceforgeSplit() {
    }

    /** Ether per run of the six Tier 4 seed-set recipes (essenceforge_recipes_tier4.js), index = set - 1. */
    private static final List<Long> TIER4_ETHER = List.of(750L, 3375L, 5775L, 8775L, 4950L, 3850L);
    /** Essences per seed set, index = set - 1. */
    private static final int[] SET_SIZE = {10, 27, 33, 39, 18, 11};
    private static final java.util.regex.Pattern TIER4_ID =
            java.util.regex.Pattern.compile("essenceforge_tier4_tier([1-6])_seeds");
    /** Lists the seed sets to publish, e.g. "sets=1,2,3". Missing file: sets 1-3. */
    private static final java.nio.file.Path CONFIG =
            net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("aeallpattern-essenceforge.txt");

    /** Seed sets switched on in {@link #CONFIG}. Read on every use so edits apply without a restart. */
    static Set<Integer> enabledSets() {
        Set<Integer> sets = new java.util.TreeSet<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(CONFIG)) {
                line = line.trim();
                if (!line.startsWith("sets=")) {
                    continue;
                }
                for (String part : line.substring(5).split(",")) {
                    part = part.trim();
                    if (part.matches("[1-6]")) {
                        sets.add(Integer.parseInt(part));
                    }
                }
            }
        } catch (java.io.IOException e) {
            return Set.of(1, 2, 3);
        }
        return sets;
    }

    private static int expectedChildren() {
        int total = 0;
        for (int set : enabledSets()) {
            total += SET_SIZE[set - 1];
        }
        return total;
    }
    private static int scanned;
    private static int kept;

    /**
     * Turns one scanned JEI recipe into ether-only children, one per output, or none when the
     * recipe is not a Tier 4 seed-set recipe (older-tier recipes share the controller in JEI, and
     * the extremium recipe has no ether). {@code outputs} is the full list, not cut at 27.
     */
    public static List<AggregateRecipe> children(
            ResourceLocation recipeId, List<GenericStack> inputs, List<GenericStack> outputs, Set<String> seen) {
        scanned++;
        GenericStack ether = null;
        for (GenericStack input : inputs) {
            if (input != null && input.what() instanceof AEFluidKey fluid
                    && ETHER.equals(BuiltInRegistries.FLUID.getKey(fluid.getFluid()))) {
                ether = input;
                break;
            }
        }
        if (ether == null) {
            return List.of();
        }
        int set = TIER4_ETHER.indexOf(ether.amount()) + 1;
        if (recipeId != null) {
            java.util.regex.Matcher matcher = TIER4_ID.matcher(recipeId.getPath());
            if (!matcher.matches() || Integer.parseInt(matcher.group(1)) != set) {
                return List.of();
            }
        }
        if (set == 0 || !enabledSets().contains(set)) {
            return List.of();
        }
        kept++;
        ResourceLocation id = recipeId != null ? recipeId
                : new ResourceLocation("aeallpattern", "essenceforge_t4_" + ether.amount());
        GenericStack batchEther = new GenericStack(ether.what(), ether.amount() * BATCH);
        List<AggregateRecipe> result = new ArrayList<>();
        for (GenericStack output : outputs) {
            String key = "ef|" + output.what().getId();
            if (!seen.add(key)) {
                continue;
            }
            result.add(new AggregateRecipe(
                    key,
                    id,
                    AggregatePatternKind.PROCESSING,
                    List.of(batchEther),
                    List.of(new GenericStack(output.what(), output.amount() * BATCH)),
                    20 * BATCH));
        }
        return result;
    }

    public static void logResult(List<AggregateRecipe> uploaded) {
        AeAllPattern.LOGGER.info("Essenceforge split: {} scanned recipes, {} Tier 4 seed sets kept (sets {}) -> {} ether-only children",
                scanned, kept, enabledSets(), uploaded.size());
        scanned = 0;
        kept = 0;
    }

    /** Re-splits the Essenceforge catalog when a stock client has replaced it with the unsplit list. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null) {
            ticks = 0;
            return;
        }
        if (cooldown > 0) {
            cooldown--;
        }
        if (++ticks % CHECK_INTERVAL_TICKS != 0 || cooldown > 0 || ClientJeiAggregateScanner.isBusy()) {
            return;
        }
        for (AggregateMetadataView.Entry entry : AggregateMetadataView.entries()) {
            if (CONTROLLER.equals(entry.catalystId()) && entry.batchCount() == 1
                    && entry.recipeCount() > 0 && entry.recipeCount() != expectedChildren()) {
                if (ClientJeiAggregateScanner.startRefresh(entry)) {
                    AeAllPattern.LOGGER.info("Essenceforge catalog {} has {} children; splitting it again",
                            entry.libraryId(), entry.recipeCount());
                    cooldown = RETRY_COOLDOWN_TICKS;
                }
                return;
            }
        }
    }
}
