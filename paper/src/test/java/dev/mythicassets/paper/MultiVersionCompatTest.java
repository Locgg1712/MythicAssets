package dev.mythicassets.paper;

import dev.mythicassets.core.MinecraftPackFormats;
import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.paper.compat.PaperRuntimeCompat;
import dev.mythicassets.paper.compat.PaperRuntimeCompat.SupportTier;
import dev.mythicassets.paper.recipe.RecipeChoiceCompat;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MultiVersionCompatTest {

    @Test
    void classifiesPaperVersionsAcrossSupportedAndUnsupportedRanges() {
        assertEquals(SupportTier.UNSUPPORTED_OLD, PaperRuntimeCompat.classifyVersion("1.20.6"));
        assertEquals(SupportTier.UNSUPPORTED_OLD, PaperRuntimeCompat.classifyVersion("1.21.3"));
        assertEquals(SupportTier.LEGACY_1_21_4_PLUS, PaperRuntimeCompat.classifyVersion("1.21.4"));
        assertEquals(SupportTier.LEGACY_1_21_4_PLUS, PaperRuntimeCompat.classifyVersion("1.21.11"));
        assertEquals(SupportTier.MODERN_26X, PaperRuntimeCompat.classifyVersion("26.1.2"));
        assertEquals(SupportTier.MODERN_26X, PaperRuntimeCompat.classifyVersion("26.2"));
        assertEquals(SupportTier.MODERN_26X, PaperRuntimeCompat.classifyVersion("26.3"));
        assertEquals(SupportTier.MODERN_26X, PaperRuntimeCompat.classifyVersion("26.4.1"));
        assertEquals(SupportTier.MODERN_26X, PaperRuntimeCompat.classifyVersion("26.5"));
        assertEquals(SupportTier.UNKNOWN, PaperRuntimeCompat.classifyVersion(""));
    }

    @Test
    void checksServerCoverageAgainstPackFormatRange() {
        PackFormatConfig universal = MinecraftPackFormats.rangeUniversal();
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("1.21.4", universal));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.1.2", universal));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.2", universal));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.3", universal));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.4.1", universal));

        PackFormatConfig modern26x = MinecraftPackFormats.range26x();
        assertFalse(PaperRuntimeCompat.isServerCoveredByPack("1.21.4", modern26x));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.1.2", modern26x));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.2", modern26x));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.3", modern26x));
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.4.1", modern26x));

        // Unknown future drops should not trigger false mismatch warnings
        assertTrue(PaperRuntimeCompat.isServerCoveredByPack("26.99", modern26x));
    }

    @Test
    @SuppressWarnings({"deprecation", "removal"})
    void recipeChoiceCompatMatchesRuntimeApiAvailabilityAndConstructsChoice() throws NoSuchMethodException {
        boolean hasPredicateChoice;
        try {
            RecipeChoice.class.getMethod("predicateChoice", Predicate.class, ItemStack.class);
            hasPredicateChoice = true;
        } catch (NoSuchMethodException ex) {
            hasPredicateChoice = false;
        }

        assertEquals(hasPredicateChoice, RecipeChoiceCompat.isPredicateChoiceSupported());
        assertEquals(hasPredicateChoice ? "predicateChoice" : "ExactChoice", RecipeChoiceCompat.activeModeName());
        assertNotNull(RecipeChoice.ExactChoice.class.getConstructor(ItemStack.class));

        ItemStack sample = mock(ItemStack.class);
        when(sample.clone()).thenReturn(sample);
        when(sample.getType()).thenReturn(Material.BLAZE_ROD);
        when(sample.isEmpty()).thenReturn(false);

        AtomicBoolean fallbackCalled = new AtomicBoolean(false);
        RecipeChoice sentinel = mock(RecipeChoice.class);
        RecipeChoice choice = RecipeChoiceCompat.customItemChoice(item -> true, sample, s -> {
            fallbackCalled.set(true);
            return sentinel;
        });

        assertNotNull(choice);
        if (hasPredicateChoice) {
            assertFalse(fallbackCalled.get(), "Expected native predicateChoice on Paper 26.2+");
        } else {
            assertTrue(fallbackCalled.get(), "Expected ExactChoice fallback path on Paper 1.21.4-26.1.2");
            assertSame(sentinel, choice);
        }
    }
}
