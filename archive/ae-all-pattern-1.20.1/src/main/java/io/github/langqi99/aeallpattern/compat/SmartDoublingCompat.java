package io.github.langqi99.aeallpattern.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AEProcessingPattern;
import io.github.langqi99.aeallpattern.AeAllPattern;
import java.lang.reflect.Method;
import java.util.List;

/**
 * ExtendedAE Plus marks provider patterns for Smart Doubling in a TAIL inject on
 * PatternProviderLogic.updatePatterns. Our HEAD inject cancels that method, so the TAIL never
 * runs and Smart Doubling silently stays off. This applies the same marking ourselves, through
 * reflection so ExtendedAE Plus stays optional.
 */
public final class SmartDoublingCompat {
    private static final Class<?> HOLDER;
    private static final Class<?> AWARE;
    private static final Method GET_DOUBLING;
    private static final Method GET_LIMIT;
    private static final Method SET_ALLOW;
    private static final Method SET_MULTIPLIER_LIMIT;
    private static final Method COMPUTED_MUL;
    private static boolean failureLogged;

    static {
        Class<?> holder = null;
        Class<?> aware = null;
        Method getDoubling = null;
        Method getLimit = null;
        Method setAllow = null;
        Method setMultiplierLimit = null;
        Method computedMul = null;
        try {
            holder = Class.forName("com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder");
            aware = Class.forName("com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern");
            Class<?> scaler = Class.forName("com.extendedae_plus.util.smartDoubling.PatternScaler");
            getDoubling = holder.getMethod("eap$getSmartDoubling");
            getLimit = holder.getMethod("eap$getProviderSmartDoublingLimit");
            setAllow = aware.getMethod("eap$setAllowScaling", boolean.class);
            setMultiplierLimit = aware.getMethod("eap$setMultiplierLimit", int.class);
            computedMul = scaler.getMethod("getComputedMul", AEProcessingPattern.class, int.class);
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError absent) {
            holder = null;
        }
        HOLDER = holder;
        AWARE = aware;
        GET_DOUBLING = getDoubling;
        GET_LIMIT = getLimit;
        SET_ALLOW = setAllow;
        SET_MULTIPLIER_LIMIT = setMultiplierLimit;
        COMPUTED_MUL = computedMul;
    }

    private SmartDoublingCompat() {
    }

    /** Same marking as ExtendedAE Plus's PatternProviderLogicDoublingMixin. */
    public static void apply(Object providerLogic, List<IPatternDetails> patterns) {
        if (HOLDER == null || !HOLDER.isInstance(providerLogic)) {
            return;
        }
        try {
            boolean allow = (Boolean) GET_DOUBLING.invoke(providerLogic);
            int limit = (Integer) GET_LIMIT.invoke(providerLogic);
            for (IPatternDetails details : patterns) {
                if (details instanceof AEProcessingPattern proc && AWARE.isInstance(proc)) {
                    SET_ALLOW.invoke(proc, allow);
                    SET_MULTIPLIER_LIMIT.invoke(proc, (Integer) COMPUTED_MUL.invoke(null, proc, limit));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (!failureLogged) {
                failureLogged = true;
                AeAllPattern.LOGGER.warn("Could not apply ExtendedAE Plus Smart Doubling to provider patterns", error);
            }
        }
    }
}
