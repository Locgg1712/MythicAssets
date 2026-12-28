package dev.mythicassets.paper;

import dev.mythicassets.core.MythicAssetsCore;
import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.loader.MaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.api.MythicAssetsRegistryReloadEvent;
import dev.mythicassets.paper.behavior.ItemBehaviorListener;
import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.delivery.HttpPackServer;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.gui.AssetBrowserGui;
import dev.mythicassets.paper.hud.EmojiChatListener;
import dev.mythicassets.paper.hud.HudManager;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.recipe.RecipeManager;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.FurnitureManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Standalone Paper entry point for MythicAssets tying together core build/storage,
 * Paper item factory, recipes, behaviors, custom blocks, furniture, HUDs, emojis,
 * GUI browser, embedded HTTP delivery, and optional ItemsAdder soft-bridge.
 */
public final class MythicAssetsPlugin extends JavaPlugin implements MythicAssetsApi {

    private final AtomicLong lifecycleEpoch = new AtomicLong(0L);

    private NamespacedKey itemIdKey;
    private Path packsDir;
    private Path importsDir;
    private Path buildsDir;
    private BuildStore buildStore;
    private PaperItemFactory itemFactory;
    private RecipeManager recipeManager;
    private HudManager hudManager;
    private CustomBlockManager customBlockManager;
    private FurnitureManager furnitureManager;
    private AssetBrowserGui browserGui;
    private HttpPackServer httpServer;
    private PackDeliveryManager deliveryManager;
    private ItemsAdderBridge itemsAdderBridge;

    private volatile AssetRegistrySnapshot activeSnapshot = AssetRegistrySnapshot.empty();
    private volatile EmojiReplacer emojiReplacer = new EmojiReplacer(Map.of());
    private volatile String activeBuildId;
    private volatile Set<String> cachedMaterialNames = Set.of();

    @Override
    public void onEnable() {
        lifecycleEpoch.incrementAndGet();
        saveDefaultConfig();

        this.itemIdKey = new NamespacedKey(this, MythicAssetsCore.ITEM_ID_PATH);
        Path root = getDataFolder().toPath();
        this.packsDir = root.resolve("packs");
        this.importsDir = root.resolve("imports");
        this.buildsDir = root.resolve("builds");
        ensureDataDirectories();
        snapshotPaperMaterials();

        this.buildStore = new BuildStore(buildsDir);
        this.itemFactory = new PaperItemFactory(itemIdKey, getName().toLowerCase());
        this.itemsAdderBridge = new ItemsAdderBridge();

        this.recipeManager = new RecipeManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);
        this.recipeManager.setAllowCustomInVanilla(getConfig().getBoolean("crafting.allow-custom-items-in-vanilla-recipes", false));
        this.hudManager = new HudManager(this, this::getActiveSnapshot, this::getEmojiReplacer);
        this.customBlockManager = new CustomBlockManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);
        this.furnitureManager = new FurnitureManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);
        this.browserGui = new AssetBrowserGui(itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);

        boolean deliveryEnabled = getConfig().getBoolean("delivery.enabled", false);
        String bindHost = getConfig().getString("delivery.bind-host", "0.0.0.0");
        int port = getConfig().getInt("delivery.port", 8085);
        String publicUrl = getConfig().getString("delivery.public-base-url", "");
        boolean sendOnJoin = getConfig().getBoolean("delivery.send-on-join", true);
        boolean required = getConfig().getBoolean("delivery.required", false);
        String prompt = getConfig().getString("delivery.prompt", "MythicAssets Resource Pack");

        this.httpServer = new HttpPackServer(bindHost, port);
        this.deliveryManager = new PackDeliveryManager(httpServer, publicUrl, sendOnJoin, required, prompt);
        if (deliveryEnabled) {
            try {
                httpServer.start();
                getLogger().info("HTTP pack server started on port " + httpServer.getPort());
            } catch (IOException ex) {
                getLogger().warning("Failed to start HTTP pack server: " + ex.getMessage());
            }
        }

        PluginManager pm = Bukkit.getPluginManager();
        pm.registerEvents(recipeManager, this);
        pm.registerEvents(new ItemBehaviorListener(itemFactory, this::getActiveSnapshot, this::getEmojiReplacer), this);
        pm.registerEvents(customBlockManager, this);
        pm.registerEvents(furnitureManager, this);
        pm.registerEvents(hudManager, this);
        pm.registerEvents(new EmojiChatListener(this::getEmojiReplacer), this);
        pm.registerEvents(browserGui, this);
        pm.registerEvents(deliveryManager, this);

        PluginCommand maCommand = getCommand("ma");
        if (maCommand != null) {
            MaCommand handler = new MaCommand(this);
            maCommand.setExecutor(handler);
            maCommand.setTabCompleter(handler);
        }

        Bukkit.getServicesManager().register(MythicAssetsApi.class, this, this, ServicePriority.Normal);

        // Restore last good active build on startup (P03)
        buildStore.loadActive().ifPresent(this::activateBuildOnMainThread);
        hudManager.start();

        getLogger().info("MythicAssets " + getPluginMeta().getVersion()
            + " enabled (schema=" + MythicAssetsCore.SCHEMA_VERSION
            + ", key=" + itemIdKey.asString()
            + ", activeBuild=" + (activeBuildId == null ? "none" : activeBuildId)
            + ", itemsAdderBridge=" + itemsAdderBridge.isAvailable() + ")");
    }

    @Override
    public void onDisable() {
        // Invalidate epoch so in-flight async builds never apply after disable (P04)
        lifecycleEpoch.incrementAndGet();
        if (hudManager != null) {
            hudManager.stop();
        }
        if (recipeManager != null) {
            recipeManager.clearRecipes();
        }
        if (furnitureManager != null) {
            furnitureManager.cleanupAllSeats();
        }
        if (httpServer != null) {
            httpServer.stop();
        }
        Bukkit.getServicesManager().unregister(MythicAssetsApi.class, this);
    }

    public String reloadPluginConfig() {
        reloadConfig();
        boolean allowInVanilla = getConfig().getBoolean("crafting.allow-custom-items-in-vanilla-recipes", false);
        recipeManager.setAllowCustomInVanilla(allowInVanilla);

        boolean deliveryEnabled = getConfig().getBoolean("delivery.enabled", false);
        String publicUrl = getConfig().getString("delivery.public-base-url", "");
        boolean sendOnJoin = getConfig().getBoolean("delivery.send-on-join", true);
        boolean required = getConfig().getBoolean("delivery.required", false);
        String prompt = getConfig().getString("delivery.prompt", "MythicAssets Resource Pack");

        deliveryManager.updateConfig(publicUrl, sendOnJoin, required, prompt);
        String httpState;
        if (deliveryEnabled && !httpServer.isRunning()) {
            try {
                httpServer.start();
                httpState = "STARTED:" + httpServer.getPort();
            } catch (IOException ex) {
                getLogger().warning("Failed to start HTTP pack server on reload: " + ex.getMessage());
                httpState = "FAILED";
            }
        } else if (!deliveryEnabled && httpServer.isRunning()) {
            httpServer.stop();
            httpState = "STOPPED";
        } else {
            httpState = httpServer.isRunning() ? "RUNNING:" + httpServer.getPort() : "OFF";
        }

        buildStore.loadActive().ifPresent(this::activateBuildOnMainThread);
        return "allowCustomInVanilla=" + allowInVanilla + ", http=" + httpState + ", activeBuild=" + activeBuildId();
    }

    public void activateBuildOnMainThread(BuildStore.StoredBuild build) {
        String prev = this.activeBuildId;
        this.activeSnapshot = build.snapshot();
        this.emojiReplacer = new EmojiReplacer(build.snapshot().fontGlyphs());
        this.activeBuildId = build.buildId();

        recipeManager.reloadRecipes();
        hudManager.onRegistryReload(build.snapshot());

        if (httpServer.isRunning()) {
            try {
                byte[] zipBytes = Files.readAllBytes(build.zipPath());
                deliveryManager.publishAndGetUrl(build.buildId(), build.manifest().zipSha1(), zipBytes);
                if (!deliveryManager.broadcastIfReachable()) {
                    getLogger().warning("Pack URL HEAD self-check failed; skipping automatic player broadcast.");
                }
            } catch (IOException ex) {
                getLogger().warning("Failed to publish active build over HTTP: " + ex.getMessage());
            }
        }

        Bukkit.getPluginManager().callEvent(new MythicAssetsRegistryReloadEvent(prev, build.buildId(), registryVersion()));
    }

    public DeterministicPackBuilder createBuilder() {
        String targetVer = getConfig().getString("pack.target-client-version", "26.3");
        int configuredFormat = getConfig().getInt("pack.pack-format", 0);
        PackFormatConfig fmt = configuredFormat > 0
            ? PackFormatConfig.verified(targetVer, configuredFormat)
            : PackFormatConfig.UNVERIFIED;

        ZipSafetyLimits limits = new ZipSafetyLimits(
            getConfig().getInt("zip-limits.max-files", ZipSafetyLimits.DEFAULT.maxFiles()),
            getConfig().getLong("zip-limits.max-total-mb", 256L) * 1024L * 1024L,
            getConfig().getLong("zip-limits.max-single-mb", 32L) * 1024L * 1024L,
            getConfig().getDouble("zip-limits.max-compression-ratio", ZipSafetyLimits.DEFAULT.maxCompressionRatio())
        );

        MaterialCatalog catalog = name -> {
            if (name == null || name.isBlank()) {
                return false;
            }
            String norm = name.trim().toUpperCase();
            if (norm.startsWith("MINECRAFT:")) {
                norm = norm.substring("MINECRAFT:".length());
            }
            return cachedMaterialNames.contains(norm);
        };
        return new DeterministicPackBuilder(fmt, catalog, limits);
    }

    private void snapshotPaperMaterials() {
        java.util.HashSet<String> names = new java.util.HashSet<>();
        for (Material m : Material.values()) {
            names.add(m.name());
        }
        this.cachedMaterialNames = java.util.Collections.unmodifiableSet(names);
    }

    private void ensureDataDirectories() {
        for (Path dir : new Path[] {packsDir, importsDir, buildsDir}) {
            try {
                Files.createDirectories(dir);
            } catch (IOException ex) {
                getLogger().warning("Failed to create directory " + dir + ": " + ex.getMessage());
            }
        }
    }

    // --- MythicAssetsApi ---

    @Override
    public Optional<ItemDefinitionView> find(AssetId id) {
        ItemDefinition def = activeSnapshot.findItem(id);
        if (def == null) {
            return Optional.empty();
        }
        return Optional.of(new ItemDefinitionView(
            def.id(), def.material(), def.displayName(), def.itemModelKey().asString()
        ));
    }

    @Override
    public Optional<ItemStack> createItem(AssetId id, int amount) {
        return itemFactory.createItem(activeSnapshot, emojiReplacer, id, amount);
    }

    @Override
    public Optional<AssetId> identify(ItemStack stack) {
        return itemFactory.identify(stack);
    }

    @Override
    public Optional<String> findFontGlyph(AssetId id) {
        return Optional.ofNullable(activeSnapshot.fontGlyphs().get(id.asString()));
    }

    @Override
    public String replaceEmojis(String text) {
        return emojiReplacer.replace(text);
    }

    @Override
    public String registryVersion() {
        return activeBuildId == null ? "empty" : activeBuildId;
    }

    @Override
    public Optional<String> activeBuildId() {
        return Optional.ofNullable(activeBuildId);
    }

    @Override
    public Collection<AssetId> listItemIds() {
        return activeSnapshot.items().values().stream().map(ItemDefinition::id).toList();
    }

    @Override
    public Optional<AssetId> getCustomBlockAt(org.bukkit.block.Block block) {
        return customBlockManager == null ? Optional.empty() : customBlockManager.getCustomBlockId(block);
    }

    @Override
    public boolean placeCustomBlock(org.bukkit.Location location, AssetId blockId) {
        return customBlockManager != null && customBlockManager.placeCustomBlock(location, blockId);
    }

    @Override
    public boolean breakCustomBlock(org.bukkit.Location location, boolean drop) {
        return customBlockManager != null && customBlockManager.breakCustomBlock(location, drop);
    }

    @Override
    public Optional<AssetId> getFurnitureId(org.bukkit.entity.Entity entity) {
        return furnitureManager == null ? Optional.empty() : furnitureManager.getFurnitureId(entity);
    }

    @Override
    public String pixelSpace(int pixels) {
        return dev.mythicassets.core.emoji.SpaceFont.shift(pixels);
    }

    // --- Internal accessors ---

    public NamespacedKey getItemIdKey() {
        return itemIdKey;
    }

    public Path getPacksDir() {
        return packsDir;
    }

    public Path getImportsDir() {
        return importsDir;
    }

    public BuildStore getBuildStore() {
        return buildStore;
    }

    public PaperItemFactory getItemFactory() {
        return itemFactory;
    }

    public CustomBlockManager getCustomBlockManager() {
        return customBlockManager;
    }

    public FurnitureManager getFurnitureManager() {
        return furnitureManager;
    }

    public AssetRegistrySnapshot getActiveSnapshot() {
        return activeSnapshot;
    }

    public EmojiReplacer getEmojiReplacer() {
        return emojiReplacer;
    }

    public HudManager getHudManager() {
        return hudManager;
    }

    public AssetBrowserGui getBrowserGui() {
        return browserGui;
    }

    public HttpPackServer getHttpServer() {
        return httpServer;
    }

    public PackDeliveryManager getDeliveryManager() {
        return deliveryManager;
    }

    public ItemsAdderBridge getItemsAdderBridge() {
        return itemsAdderBridge;
    }

    public long getLifecycleEpoch() {
        return lifecycleEpoch.get();
    }

    public boolean isEpochActive(long expected) {
        return isEnabled() && lifecycleEpoch.get() == expected;
    }
}
