package dev.mythicassets.paper.recipe;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;

import java.lang.reflect.Method;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Compatibility bridge for custom-item {@link RecipeChoice} matching across Paper versions.
 * Uses Paper 26.2+'s {@code RecipeChoice#predicateChoice(Predicate, ItemStack)} when available,
 * and falls back to {@code RecipeChoice.ExactChoice} on Paper 1.21.4–26.1.2.
 */
public final class RecipeChoiceCompat {

    private static final Method PREDICATE_CHOICE_METHOD = findPredicateChoiceMethod();

    private RecipeChoiceCompat() {
    }

    private static Method findPredicateChoiceMethod() {
        try {
            return RecipeChoice.class.getMethod("predicateChoice", Predicate.class, ItemStack.class);
        } catch (NoSuchMethodException ex) {
            return null;
        }
    }

    public static boolean isPredicateChoiceSupported() {
        return PREDICATE_CHOICE_METHOD != null;
    }

    public static String activeModeName() {
        return isPredicateChoiceSupported() ? "predicateChoice" : "ExactChoice";
    }

    public static RecipeChoice customItemChoice(AssetId expectedId, ItemStack sample, PaperItemFactory itemFactory) {
        Predicate<ItemStack> predicate = item -> item != null && expectedId.equals(itemFactory.identify(item).orElse(null));
        return customItemChoice(predicate, sample);
    }

    @SuppressWarnings({"deprecation", "removal"})
    static RecipeChoice customItemChoice(Predicate<ItemStack> predicate, ItemStack sample) {
        return customItemChoice(predicate, sample, RecipeChoice.ExactChoice::new);
    }

    public static RecipeChoice customItemChoice(
        Predicate<ItemStack> predicate,
        ItemStack sample,
        Function<ItemStack, RecipeChoice> fallbackFactory
    ) {
        if (PREDICATE_CHOICE_METHOD != null) {
            try {
                Object choice = PREDICATE_CHOICE_METHOD.invoke(null, predicate, sample);
                if (choice instanceof RecipeChoice recipeChoice) {
                    return recipeChoice;
                }
            } catch (ReflectiveOperationException ignored) {
                // Fall back to ExactChoice below.
            }
        }
        return fallbackFactory.apply(sample);
    }
}
