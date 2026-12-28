package dev.mythicassets.paper;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BehaviorSpec;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.paper.behavior.ItemBehaviorListener;
import dev.mythicassets.paper.recipe.RecipeManager;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItemBehaviorAndRecipeTest {

    @Test
    void enforcesCooldownWindowPerPlayerItemAndTrigger() {
        ItemBehaviorListener listener = new ItemBehaviorListener(null, () -> null, () -> null);
        UUID player = UUID.randomUUID();
        AssetId item = AssetId.parse("shadowmancer:orb");

        assertTrue(listener.tryAcquireCooldown(player, item, BehaviorSpec.Trigger.RIGHT_CLICK, 1000L, 5000L));
        assertFalse(listener.tryAcquireCooldown(player, item, BehaviorSpec.Trigger.RIGHT_CLICK, 1000L, 5500L));
        assertTrue(listener.tryAcquireCooldown(player, item, BehaviorSpec.Trigger.LEFT_CLICK, 1000L, 5500L));
        assertTrue(listener.tryAcquireCooldown(player, item, BehaviorSpec.Trigger.RIGHT_CLICK, 1000L, 6000L));
    }

    @Test
    void rejectsVanillaItemsSpoofingCustomRecipeIngredients() {
        RecipeDefinition recipe = new RecipeDefinition(
            AssetId.parse("shadowmancer:staff_craft"),
            RecipeDefinition.RecipeType.SHAPED,
            "shadowmancer:staff",
            1,
            List.of(" O ", " S ", " S "),
            Map.of('O', "shadowmancer:orb", 'S', "STICK"),
            List.of(), null, null, null, 0f, 200, "test"
        );

        ItemStack fakeOrb = mock(ItemStack.class);
        when(fakeOrb.isEmpty()).thenReturn(false);

        ItemStack realOrb = mock(ItemStack.class);
        when(realOrb.isEmpty()).thenReturn(false);

        ItemStack stick = mock(ItemStack.class);
        when(stick.isEmpty()).thenReturn(false);

        // Vanilla item without PDC fails verification
        assertFalse(RecipeManager.matchesCustomIngredients(
            recipe,
            new ItemStack[] {fakeOrb, stick},
            stack -> stack == realOrb ? Optional.of(AssetId.parse("shadowmancer:orb")) : Optional.empty()
        ));

        // Real custom item with matching PDC passes verification
        assertTrue(RecipeManager.matchesCustomIngredients(
            recipe,
            new ItemStack[] {realOrb, stick},
            stack -> stack == realOrb ? Optional.of(AssetId.parse("shadowmancer:orb")) : Optional.empty()
        ));
    }

    @Test
    void blocksCustomItemsInVanillaRecipesUnlessAllowed() {
        ItemStack customItem = mock(ItemStack.class);
        when(customItem.isEmpty()).thenReturn(false);

        ItemStack vanillaItem = mock(ItemStack.class);
        when(vanillaItem.isEmpty()).thenReturn(false);

        java.util.function.Function<ItemStack, Optional<AssetId>> identifier =
            stack -> stack == customItem ? Optional.of(AssetId.parse("shadowmancer:orb")) : Optional.empty();

        // Custom item in vanilla recipe with allowInVanilla=false -> blocked
        assertTrue(RecipeManager.shouldBlockVanillaCraft(false, false, new ItemStack[] {customItem, vanillaItem}, identifier));
        // Custom item in vanilla recipe with allowInVanilla=true -> allowed
        assertFalse(RecipeManager.shouldBlockVanillaCraft(false, true, new ItemStack[] {customItem, vanillaItem}, identifier));
        // Pure vanilla items in vanilla recipe -> allowed
        assertFalse(RecipeManager.shouldBlockVanillaCraft(false, false, new ItemStack[] {vanillaItem}, identifier));
        // Custom item in custom recipe -> not blocked by vanilla guard
        assertFalse(RecipeManager.shouldBlockVanillaCraft(true, false, new ItemStack[] {customItem}, identifier));
    }
}
