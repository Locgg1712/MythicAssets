package dev.mythicassets.paper.recipe;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Registers custom recipes from {@link AssetRegistrySnapshot}, cleans them up on reload/rollback,
 * and enforces PDC ingredient matching so vanilla items cannot spoof custom recipe ingredients.
 */
public final class RecipeManager implements Listener {

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<dev.mythicassets.core.emoji.EmojiReplacer> emojiSupplier;

    private final List<NamespacedKey> registeredKeys = new ArrayList<>();
    private final Map<NamespacedKey, RecipeDefinition> activeRecipes = new HashMap<>();
    private final List<RecipeDefinition> anvilRepairRecipes = new ArrayList<>();
    private final List<RecipeDefinition> brewingRecipes = new ArrayList<>();
    private volatile boolean allowCustomInVanilla = false;

    public RecipeManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<dev.mythicassets.core.emoji.EmojiReplacer> emojiSupplier
    ) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    public void setAllowCustomInVanilla(boolean allowCustomInVanilla) {
        this.allowCustomInVanilla = allowCustomInVanilla;
    }

    public boolean isAllowCustomInVanilla() {
        return allowCustomInVanilla;
    }

    public void reloadRecipes() {
        clearRecipes();
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.recipes().isEmpty()) {
            return;
        }
        int loaded = 0;
        for (RecipeDefinition def : snapshot.recipes().values()) {
            if (def.type() == RecipeDefinition.RecipeType.ANVIL_REPAIR) {
                anvilRepairRecipes.add(def);
                loaded++;
                continue;
            }
            if (def.type() == RecipeDefinition.RecipeType.BREWING) {
                brewingRecipes.add(def);
                loaded++;
                continue;
            }
            ItemStack result = resolveItemStack(def.result(), def.resultAmount(), snapshot);
            if (result == null) {
                continue;
            }
            NamespacedKey key = new NamespacedKey(
                plugin,
                ("recipe_" + def.id().namespace() + "_" + def.id().path().replace('/', '_')).toLowerCase(Locale.ROOT)
            );
            Recipe recipe = buildBukkitRecipe(key, def, result, snapshot);
            if (recipe != null) {
                Bukkit.removeRecipe(key);
                Bukkit.addRecipe(recipe);
                registeredKeys.add(key);
                activeRecipes.put(key, def);
                loaded++;
            }
        }
        plugin.getLogger().info("Registered " + loaded + " custom recipe(s).");
    }

    public void clearRecipes() {
        for (NamespacedKey key : registeredKeys) {
            Bukkit.removeRecipe(key);
        }
        registeredKeys.clear();
        activeRecipes.clear();
        anvilRepairRecipes.clear();
        brewingRecipes.clear();
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        ItemStack[] matrix = inv.getMatrix();
        Recipe recipe = event.getRecipe();
        RecipeDefinition def = (recipe instanceof org.bukkit.Keyed keyed) ? activeRecipes.get(keyed.getKey()) : null;
        if (def == null) {
            if (shouldBlockVanillaCraft(false, allowCustomInVanilla, matrix, this::identifyId)) {
                inv.setResult(null);
            }
            return;
        }
        if (!matchesCustomIngredients(def, matrix, this::identifyId)) {
            inv.setResult(null);
        }
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (anvilRepairRecipes.isEmpty()) {
            return;
        }
        AnvilInventory inv = event.getInventory();
        ItemStack first = inv.getItem(0);
        ItemStack second = inv.getItem(1);
        if (first == null || second == null || first.isEmpty() || second.isEmpty()) {
            return;
        }
        for (RecipeDefinition def : anvilRepairRecipes) {
            if (!matchesSpec(first, def.base()) || !matchesSpec(second, def.addition())) {
                continue;
            }
            ItemStack repaired = first.clone();
            ItemMeta meta = repaired.getItemMeta();
            if (meta instanceof Damageable dmg && dmg.hasDamage()) {
                int max = dmg.hasMaxDamage() ? dmg.getMaxDamage() : 100;
                int restore = Math.max(1, (int) Math.round(max * 0.35)) * Math.max(1, second.getAmount());
                dmg.setDamage(Math.max(0, dmg.getDamage() - restore));
                repaired.setItemMeta(meta);
                event.setResult(repaired);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        if (brewingRecipes.isEmpty()) {
            return;
        }
        BrewerInventory inv = event.getContents();
        ItemStack ingredient = inv.getIngredient();
        if (ingredient == null || ingredient.isEmpty()) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        for (RecipeDefinition def : brewingRecipes) {
            if (!matchesSpec(ingredient, def.addition())) {
                continue;
            }
            ItemStack result = resolveItemStack(def.result(), def.resultAmount(), snapshot);
            if (result == null) {
                continue;
            }
            List<ItemStack> results = event.getResults();
            for (int slot = 0; slot < Math.min(3, results.size()); slot++) {
                ItemStack bottle = inv.getItem(slot);
                if (bottle != null && !bottle.isEmpty() && matchesSpec(bottle, def.base())) {
                    results.set(slot, result.clone());
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFurnaceBurn(FurnaceBurnEvent event) {
        ItemStack fuel = event.getFuel();
        Optional<AssetId> idOpt = itemFactory.identify(fuel);
        if (idOpt.isEmpty()) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        dev.mythicassets.core.model.ItemDefinition def = snapshot.findItem(idOpt.get());
        if (def != null && def.components() != null && def.components().fuelBurnTicks() != null
            && def.components().fuelBurnTicks() > 0) {
            event.setBurnTime(def.components().fuelBurnTicks());
            event.setBurning(true);
        }
    }

    private boolean matchesSpec(ItemStack stack, String spec) {
        if (stack == null || spec == null || spec.isBlank()) {
            return false;
        }
        if (isCustomRef(spec)) {
            return itemFactory.identify(stack)
                .map(id -> id.asString().equalsIgnoreCase(spec.trim()))
                .orElse(false);
        }
        String norm = spec.trim().toUpperCase(Locale.ROOT);
        if (norm.startsWith("MINECRAFT:")) {
            norm = norm.substring("MINECRAFT:".length());
        }
        return stack.getType() != null && stack.getType().name().equalsIgnoreCase(norm);
    }

    private Optional<AssetId> identifyId(ItemStack stack) {
        return itemFactory.identify(stack);
    }

    public static boolean shouldBlockVanillaCraft(
        boolean isCustomRecipe,
        boolean allowInVanilla,
        ItemStack[] matrix,
        java.util.function.Function<ItemStack, Optional<AssetId>> identifier
    ) {
        if (isCustomRecipe || allowInVanilla || matrix == null) {
            return false;
        }
        for (ItemStack slot : matrix) {
            if (slot != null && !slot.isEmpty() && identifier.apply(slot).isPresent()) {
                return true;
            }
        }
        return false;
    }

    public static boolean matchesCustomIngredients(
        RecipeDefinition def,
        ItemStack[] matrix,
        java.util.function.Function<ItemStack, Optional<AssetId>> identifier
    ) {
        if (def.type() == RecipeDefinition.RecipeType.SHAPED) {
            List<String> expectedCustom = new ArrayList<>();
            for (String row : def.pattern()) {
                for (int i = 0; i < row.length(); i++) {
                    String spec = def.key().get(row.charAt(i));
                    if (spec != null && isCustomRef(spec)) {
                        expectedCustom.add(spec);
                    }
                }
            }
            return containsAllCustomIds(expectedCustom, matrix, identifier);
        }
        if (def.type() == RecipeDefinition.RecipeType.SHAPELESS) {
            List<String> expectedCustom = def.ingredients().stream().filter(RecipeManager::isCustomRef).toList();
            return containsAllCustomIds(expectedCustom, matrix, identifier);
        }
        return true;
    }

    private static boolean containsAllCustomIds(
        List<String> expectedCustom,
        ItemStack[] matrix,
        java.util.function.Function<ItemStack, Optional<AssetId>> identifier
    ) {
        if (expectedCustom.isEmpty()) {
            return true;
        }
        List<String> found = new ArrayList<>();
        for (ItemStack slot : matrix) {
            if (slot != null && !slot.isEmpty()) {
                identifier.apply(slot).ifPresent(id -> found.add(id.asString()));
            }
        }
        for (String req : expectedCustom) {
            if (!found.remove(req)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isCustomRef(String spec) {
        return spec.contains(":") && !spec.toLowerCase(Locale.ROOT).startsWith("minecraft:");
    }

    private Recipe buildBukkitRecipe(NamespacedKey key, RecipeDefinition def, ItemStack result, AssetRegistrySnapshot snapshot) {
        return switch (def.type()) {
            case SHAPED -> {
                ShapedRecipe shaped = new ShapedRecipe(key, result);
                shaped.shape(def.pattern().toArray(String[]::new));
                for (Map.Entry<Character, String> e : def.key().entrySet()) {
                    RecipeChoice choice = resolveChoice(e.getValue(), snapshot);
                    if (choice == null) {
                        yield null;
                    }
                    shaped.setIngredient(e.getKey(), choice);
                }
                yield shaped;
            }
            case SHAPELESS -> {
                ShapelessRecipe shapeless = new ShapelessRecipe(key, result);
                for (String ing : def.ingredients()) {
                    RecipeChoice choice = resolveChoice(ing, snapshot);
                    if (choice == null) {
                        yield null;
                    }
                    shapeless.addIngredient(choice);
                }
                yield shapeless;
            }
            case FURNACE -> {
                RecipeChoice in = resolveFirstChoice(def, snapshot);
                yield in == null ? null : createCooking(new FurnaceRecipe(key, result, in, def.experience(), def.cookingTime()));
            }
            case BLASTING -> {
                RecipeChoice in = resolveFirstChoice(def, snapshot);
                yield in == null ? null : createCooking(new BlastingRecipe(key, result, in, def.experience(), def.cookingTime()));
            }
            case SMOKING -> {
                RecipeChoice in = resolveFirstChoice(def, snapshot);
                yield in == null ? null : createCooking(new SmokingRecipe(key, result, in, def.experience(), def.cookingTime()));
            }
            case CAMPFIRE -> {
                RecipeChoice in = resolveFirstChoice(def, snapshot);
                yield in == null ? null : createCooking(new CampfireRecipe(key, result, in, def.experience(), def.cookingTime()));
            }
            case STONECUTTING -> {
                RecipeChoice in = resolveFirstChoice(def, snapshot);
                yield in == null ? null : new StonecuttingRecipe(key, result, in);
            }
            case SMITHING -> {
                RecipeChoice t = resolveChoice(def.template(), snapshot);
                RecipeChoice b = resolveChoice(def.base(), snapshot);
                RecipeChoice a = resolveChoice(def.addition(), snapshot);
                yield (t == null || b == null || a == null) ? null : new SmithingTransformRecipe(key, result, t, b, a);
            }
            case ANVIL_REPAIR, BREWING -> null;
        };
    }

    private static Recipe createCooking(CookingRecipe<?> recipe) {
        return recipe;
    }

    private RecipeChoice resolveFirstChoice(RecipeDefinition def, AssetRegistrySnapshot snapshot) {
        if (def.ingredients().isEmpty()) {
            return null;
        }
        return resolveChoice(def.ingredients().get(0), snapshot);
    }

    private RecipeChoice resolveChoice(String spec, AssetRegistrySnapshot snapshot) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        ItemStack stack = resolveItemStack(spec, 1, snapshot);
        if (stack == null) {
            return null;
        }
        if (isCustomRef(spec)) {
            AssetId expectedId;
            try {
                expectedId = AssetId.parse(spec);
            } catch (IllegalArgumentException ex) {
                return null;
            }
            return RecipeChoiceCompat.customItemChoice(expectedId, stack, itemFactory);
        }
        return new RecipeChoice.MaterialChoice(stack.getType());
    }

    private ItemStack resolveItemStack(String spec, int amount, AssetRegistrySnapshot snapshot) {
        if (isCustomRef(spec)) {
            try {
                return itemFactory.createItem(snapshot, emojiSupplier.get(), AssetId.parse(spec), amount).orElse(null);
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        Material mat = Material.matchMaterial(spec);
        return (mat == null || !mat.isItem()) ? null : new ItemStack(mat, amount);
    }
}
