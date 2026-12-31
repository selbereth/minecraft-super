package com.projectinfinity.ae2statusui.compat;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.integrations.jei.IngredientConverters;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.projectinfinity.ae2statusui.Ae2StatusUi;
import com.projectinfinity.ae2statusui.client.RequesterScreen;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.forge.ForgeTypes;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Optional JEI bridge. JEI discovers this class itself, so it is never loaded when JEI is absent.
 * Callers must check ModList.isLoaded("jei") before touching it.
 */
@JeiPlugin
public class JeiCompat implements IModPlugin {
    @Nullable
    private static IJeiRuntime runtime;

    @Override
    public ResourceLocation getPluginUid() {
        return new ResourceLocation(Ae2StatusUi.MOD_ID, "jei");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    /** The Requesters screen: JEI shows its lists beside the panel and ingredients can be dragged onto it. */
    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGuiScreenHandler(RequesterScreen.class,
                screen -> new Panel(screen.panelArea(), screen.width, screen.height));
        registration.addGhostIngredientHandler(RequesterScreen.class, new IGhostIngredientHandler<>() {
            @Nullable
            private RequesterScreen dragTarget;

            /** JEI would tint the whole panel, even on mouse-over; the screen tints its hint line instead. */
            @Override
            public boolean shouldHighlightTargets() {
                return false;
            }

            @Override
            public <I> List<Target<I>> getTargetsTyped(RequesterScreen screen, ITypedIngredient<I> ingredient,
                                                       boolean doStart) {
                if (toKey(ingredient.getType(), ingredient.getIngredient()) == null) {
                    return List.of();
                }
                if (doStart) {
                    dragTarget = screen;
                    screen.jeiDragging(true);
                }
                Rect2i area = screen.panelArea();
                return List.of(new Target<I>() {
                    @Override
                    public Rect2i getArea() {
                        return area;
                    }

                    @Override
                    public void accept(I dropped) {
                        AEKey key = toKey(ingredient.getType(), dropped);
                        if (key != null) {
                            screen.dropped(key);
                        }
                    }
                });
            }

            @Override
            public void onComplete() {
                if (dragTarget != null) {
                    dragTarget.jeiDragging(false);
                    dragTarget = null;
                }
            }
        });
    }

    /** AE2's converters cover items and fluids, and addons register chemicals and more. */
    @Nullable
    private static <I> AEKey toKey(IIngredientType<I> type, I ingredient) {
        var converter = IngredientConverters.getConverter(type);
        GenericStack stack = converter != null ? converter.getStackFromIngredient(ingredient) : null;
        return stack != null ? stack.what() : null;
    }

    private record Panel(Rect2i area, int screenWidth, int screenHeight) implements IGuiProperties {
        @Override
        public Class<? extends Screen> getScreenClass() {
            return RequesterScreen.class;
        }

        @Override
        public int getGuiLeft() {
            return area.getX();
        }

        @Override
        public int getGuiTop() {
            return area.getY();
        }

        @Override
        public int getGuiXSize() {
            return area.getWidth();
        }

        @Override
        public int getGuiYSize() {
            return area.getHeight();
        }

        @Override
        public int getScreenWidth() {
            return screenWidth;
        }

        @Override
        public int getScreenHeight() {
            return screenHeight;
        }
    }

    /** Opens JEI's recipe screen for recipes that output this key. Returns false if not possible. */
    public static boolean showRecipes(AEKey key) {
        IJeiRuntime rt = runtime;
        if (rt == null) {
            return false;
        }
        var focusFactory = rt.getJeiHelpers().getFocusFactory();
        if (key instanceof AEItemKey item) {
            rt.getRecipesGui().show(focusFactory.createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK,
                    item.toStack()));
            return true;
        }
        if (key instanceof AEFluidKey fluid) {
            rt.getRecipesGui().show(focusFactory.createFocus(RecipeIngredientRole.OUTPUT, ForgeTypes.FLUID_STACK,
                    fluid.toStack(1000)));
            return true;
        }
        return false;
    }
}
