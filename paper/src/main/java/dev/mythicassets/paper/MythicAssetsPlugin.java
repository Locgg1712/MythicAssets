package dev.mythicassets.paper;

import dev.mythicassets.core.MinecraftPackFormats;
import dev.mythicassets.core.MythicAssetsCore;
import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.loader.MaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.api.MythicAssetsRegistryReloadEvent;
import dev.mythicassets.paper.behavior.ItemBehaviorListener;
import dev.mythicassets.paper.boss.BossEncounterManager;
import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.companion.PetManager;
import dev.mythicassets.paper.compat.PaperRuntimeCompat;
import dev.mythicassets.paper.delivery.ExternalHostResolver;
import dev.mythicassets.paper.delivery.HttpPackServer;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.delivery.PackLockService;
import dev.mythicassets.paper.delivery.RateLimiter;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.gui.AssetBrowserGui;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hook.HookLoader;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.hud.EmojiChatListener;
import dev.mythicassets.paper.hud.ExtendedEmojiListener;
import dev.mythicassets.paper.hud.HudManager;
import dev.mythicassets.paper.item.ItemAutoUpdater;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.migration.ItemsAdderRuntimeMigrator;
import dev.mythicassets.paper.recipe.RecipeChoiceCompat;
import dev.mythicassets.paper.recipe.RecipeManager;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.ExtendedLootListener;
import dev.mythicassets.paper.world.FurnitureManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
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
 * Paper item factory, recipes, behaviors, custom effects, custom blocks, furniture, HUDs,
 * emojis, GUI browser, embedded HTTP delivery, and optional ItemsAdder soft-bridge.
 */
public final class MythicAssetsPlugin extends JavaPlugin implements MythicAssetsApi {

    private final AtomicLong lifecycleEpoch = new AtomicLong(0L);

    private NamespacedKey itemIdKey;
    private Path packsDir;
    private Path importsDir;
    private Path buildsDir;
    private BuildStore buildStore;
    private PaperItemFactory itemFactory;
    private ItemAutoUpdater itemAutoUpdater;
    private RecipeManager recipeManager;
    private HudManager hudManager;
    private EffectManager effectManager;
    private dev.mythicassets.core.perf.TickMetricsTracker metricsTracker;
    private ExtendedEmojiListener extendedEmojiListener;
    private ProtectionService protectionService;
    private MythicMobsHook mythicMobsHook;
    private BetterModelHook betterModelHook;
    private RewardLedger rewardLedger;
    private PlayerWardrobeStore wardrobeStore;
    private WardrobeManager wardrobeManager;
    private PetCollectionStore petStore;
    private MountOwnershipStore mountStore;
    private PetManager petManager;
    private MountManager mountManager;
    private dev.mythicassets.paper.model.StandaloneModelEngine standaloneModelEngine;
    private dev.mythicassets.paper.entity.EntityManager entityManager;
    private dev.mythicassets.core.stats.PlayerStatsStore playerStatsStore;
    private BossEncounterManager bossEncounterManager;
    private CustomBlockManager customBlockManager;
    private ExtendedLootListener extendedLootListener;
    private FurnitureManager furnitureManager;
    private ItemsAdderRuntimeMigrator runtimeMigrator;
    private AssetBrowserGui browserGui;
    private dev.mythicassets.paper.gui.CreatorEditorGui creatorEditorGui;
    private HttpPackServer httpServer;
    private PackDeliveryManager deliveryManager;
    private ItemsAdderBridge itemsAdderBridge;

    private volatile AssetRegistrySnapshot activeSnapshot = AssetRegistrySnapshot.empty();
    private volatile EmojiReplacer emojiReplacer = new EmojiReplacer(Map.of());
    private volatile String activeBuildId;
    private volatile Set<String> cachedMaterialNames = Set.of();

    private volatile boolean dataWriteLocked = false;
    private volatile String dataWriteLockReason = "";
    private volatile dev.mythicassets.core.i18n.MessageCatalog messageCatalog =
        new dev.mythicassets.core.i18n.MessageCatalog("vi");
    private dev.mythicassets.core.author.DraftLockStore draftLockStore;
    private volatile dev.mythicassets.core.zip.PackBuildCache packBuildCache;
    private volatile boolean buildCacheEnabled = false;
    private final Object namespaceMutationLock = new Object();
    private dev.mythicassets.paper.world.CustomCropManager customCropManager;
    private dev.mythicassets.paper.world.WorldGenManager worldGenManager;
    private org.bukkit.scheduler.BukkitTask msptSamplerTask;
    private org.bukkit.scheduler.BukkitTask cropGrowthTask;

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
        applyLanguageConfig();
        applyBuildCacheConfig();

        this.draftLockStore = new dev.mythicassets.core.author.DraftLockStore(
            root.resolve("draft-locks.json"), System::currentTimeMillis
        );
        try {
            draftLockStore.load();
        } catch (IOException ex) {
            this.draftLockStore = null;
            getLogger().warning("[DraftLockStore] Không thể nạp draft-locks.json: " + ex.getMessage());
        }

        this.buildStore = new BuildStore(buildsDir, msg -> getLogger().warning("[BuildStore] " + msg));
        this.itemFactory = new PaperItemFactory(itemIdKey, getName().toLowerCase());
        this.itemAutoUpdater = new ItemAutoUpdater(itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);
        applyItemUpdaterConfig();
        this.itemsAdderBridge = new ItemsAdderBridge();
        this.mythicMobsHook = new MythicMobsHook();
        this.betterModelHook = new BetterModelHook();

        this.rewardLedger = new RewardLedger(root.resolve("data").resolve("boss-rewards.json"));
        this.wardrobeStore = new PlayerWardrobeStore(root.resolve("data").resolve("wardrobe.json"));
        this.petStore = new PetCollectionStore(root.resolve("data").resolve("pets.json"));
        this.mountStore = new MountOwnershipStore(root.resolve("data").resolve("mounts.json"));
        this.playerStatsStore = new dev.mythicassets.core.stats.PlayerStatsStore(root.resolve("data").resolve("player-stats.json"));

        // V3-02 / I01: Check format compatibility and load/validate all 5 stores BEFORE unlocking writes
        var bootCompat = evaluateDataCompatibility(root.resolve("data"));
        if (!bootCompat.canWrite()) {
            try {
                rewardLedger.load();
            } catch (IOException ex) {
                getLogger().warning("[RewardLedger] Không thể nạp boss-rewards.json: " + ex.getMessage());
            }
            try {
                wardrobeStore.load();
            } catch (IOException ex) {
                getLogger().warning("[WardrobeStore] Không thể nạp wardrobe.json: " + ex.getMessage());
            }
            try {
                petStore.load();
            } catch (IOException ex) {
                getLogger().warning("[PetStore] Không thể nạp pets.json: " + ex.getMessage());
            }
            try {
                mountStore.load();
            } catch (IOException ex) {
                getLogger().warning("[MountStore] Không thể nạp mounts.json: " + ex.getMessage());
            }
            try {
                playerStatsStore.load();
            } catch (IOException ex) {
                getLogger().warning("[PlayerStatsStore] Không thể nạp player-stats.json: " + ex.getMessage());
            }
        }

        this.recipeManager = new RecipeManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);
        this.recipeManager.setAllowCustomInVanilla(getConfig().getBoolean("crafting.allow-custom-items-in-vanilla-recipes", false));
        this.hudManager = new HudManager(this, this::getActiveSnapshot, this::getEmojiReplacer);
        this.hudManager.setStatsStore(playerStatsStore);
        this.metricsTracker = new dev.mythicassets.core.perf.TickMetricsTracker();
        this.effectManager = new EffectManager(this, this::getEmojiReplacer);
        this.effectManager.setMetricsTracker(metricsTracker);
        this.standaloneModelEngine = new dev.mythicassets.paper.model.StandaloneModelEngine(this);
        this.betterModelHook.setFallbackBackend(standaloneModelEngine.asFallbackBackend());
        this.wardrobeManager = new WardrobeManager(
            this, itemFactory, effectManager, betterModelHook, wardrobeStore,
            this::getActiveSnapshot, this::getEmojiReplacer
        );
        this.wardrobeManager.setStatsStore(playerStatsStore);
        this.petManager = new PetManager(this, effectManager, betterModelHook, petStore, this::getActiveSnapshot);
        this.petManager.setStatsStore(playerStatsStore);
        this.wardrobeManager.setEmotePlayListener(petManager::onOwnerEmote);
        this.entityManager = new dev.mythicassets.paper.entity.EntityManager(
            this, itemFactory, betterModelHook, this::getActiveSnapshot
        );
        this.mountManager = new MountManager(this, effectManager, betterModelHook, mountStore, this::getActiveSnapshot);
        this.wardrobeManager.setIsMountedCheck(mountManager::isRidingOrPassenger);
        this.mountManager.setOnMountStart(p -> wardrobeManager.stopEmote(p, "lên thú cưỡi"));
        this.extendedEmojiListener = new ExtendedEmojiListener(this::getEmojiReplacer);
        applyEmojiConfig();
        this.protectionService = loadProtectionService();
        this.customBlockManager = new CustomBlockManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer, protectionService);
        this.customCropManager = new dev.mythicassets.paper.world.CustomCropManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer, protectionService);
        this.worldGenManager = new dev.mythicassets.paper.world.WorldGenManager(this::getActiveSnapshot, customBlockManager);
        this.extendedLootListener = new ExtendedLootListener(this, itemFactory, customBlockManager, mythicMobsHook, this::getActiveSnapshot, this::getEmojiReplacer);
        applyBlockToolConfig();
        applyCropAndWorldGenConfig();
        this.bossEncounterManager = new BossEncounterManager(
            this, itemFactory, customBlockManager, effectManager, betterModelHook, mythicMobsHook,
            rewardLedger, this::getActiveSnapshot, this::getEmojiReplacer,
            grant -> {
                if (isDataWriteLocked()) {
                    getLogger().warning("[BossReward] Bỏ qua cấp thưởng vì dữ liệu đang bị khóa ghi: " + dataWriteLockReason);
                    return;
                }
                for (String emoteId : grant.unlockedEmotes()) {
                    wardrobeManager.unlockEmote(grant.playerId(), emoteId, "boss:" + grant.boss().id());
                }
                for (String cosId : grant.unlockedCosmetics()) {
                    wardrobeManager.unlockCosmetic(grant.playerId(), cosId, "boss:" + grant.boss().id());
                }
                incrementPlayerStat(grant.playerId(), "boss_kills", 1.0);
                Player p = Bukkit.getPlayer(grant.playerId());
                if (p != null) {
                    p.sendMessage("[MythicAssets] Đã mở khóa phần thưởng từ " + grant.boss().displayName()
                        + " (emotes=" + grant.unlockedEmotes() + ", cosmetics=" + grant.unlockedCosmetics() + ").");
                }
            }
        );
        applyBossAndWardrobeConfig();
        this.furnitureManager = new FurnitureManager(this, itemFactory, this::getActiveSnapshot, this::getEmojiReplacer, protectionService);
        this.runtimeMigrator = new ItemsAdderRuntimeMigrator(itemFactory, itemsAdderBridge, customBlockManager, furnitureManager, this::getEmojiReplacer);
        this.browserGui = new AssetBrowserGui(itemFactory, this::getActiveSnapshot, this::getEmojiReplacer);
        this.creatorEditorGui = new dev.mythicassets.paper.gui.CreatorEditorGui(this::getDraftLockStore);

        boolean deliveryEnabled = getConfig().getBoolean("delivery.enabled", false);
        String bindHost = getConfig().getString("delivery.bind-host", "0.0.0.0");
        int port = getConfig().getInt("delivery.port", 8085);
        String publicUrl = getConfig().getString("delivery.public-base-url", "");
        boolean sendOnJoin = getConfig().getBoolean("delivery.send-on-join", true);
        boolean required = getConfig().getBoolean("delivery.required", false);
        String prompt = getConfig().getString("delivery.prompt", "MythicAssets Resource Pack");

        boolean rateLimitEnabled = getConfig().getBoolean("delivery.rate-limit.enabled", true);
        int rateLimitRps = getConfig().getInt("delivery.rate-limit.requests-per-second", 10);

        this.httpServer = new HttpPackServer(bindHost, port, new RateLimiter(rateLimitEnabled, rateLimitRps));
        this.deliveryManager = new PackDeliveryManager(httpServer, publicUrl, sendOnJoin, required, prompt);
        this.hudManager.setPackDeclinedCheck(deliveryManager::isPackUnavailableFor);
        applyDeliveryHardeningConfig();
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
        pm.registerEvents(itemAutoUpdater, this);
        pm.registerEvents(effectManager, this);
        pm.registerEvents(standaloneModelEngine, this);
        pm.registerEvents(wardrobeManager, this);
        pm.registerEvents(petManager, this);
        pm.registerEvents(mountManager, this);
        pm.registerEvents(entityManager, this);
        pm.registerEvents(bossEncounterManager, this);
        pm.registerEvents(new ItemBehaviorListener(itemFactory, this::getActiveSnapshot, this::getEmojiReplacer, effectManager), this);
        pm.registerEvents(customBlockManager, this);
        pm.registerEvents(customCropManager, this);
        pm.registerEvents(worldGenManager, this);
        pm.registerEvents(extendedLootListener, this);
        pm.registerEvents(furnitureManager, this);
        pm.registerEvents(hudManager, this);
        pm.registerEvents(new EmojiChatListener(this::getEmojiReplacer), this);
        pm.registerEvents(extendedEmojiListener, this);
        pm.registerEvents(browserGui, this);
        pm.registerEvents(creatorEditorGui, this);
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
        startMsptSampler();
        worldGenManager.attachToLoadedWorlds();
        restartCropGrowthTicker();

        String serverMc = PaperRuntimeCompat.detectServerMinecraftVersion();
        PaperRuntimeCompat.SupportTier supportTier = PaperRuntimeCompat.classifyVersion(serverMc);
        PackFormatConfig packFmt = resolvePackFormatConfig();
        if (supportTier == PaperRuntimeCompat.SupportTier.UNSUPPORTED_OLD) {
            getLogger().warning("Server Minecraft " + serverMc
                + " is older than the supported range (Paper 1.21.4+ / 26.x). Some features may not work.");
        }
        if (!PaperRuntimeCompat.isServerCoveredByPack(serverMc, packFmt)) {
            getLogger().warning("Configured pack format range (" + packFmt.minFormat() + ".." + packFmt.maxFormat()
                + ") does not cover running server version " + serverMc
                + ". Consider widening pack.min-client-version / pack.max-client-version in config.yml.");
        }

        getLogger().info("MythicAssets " + getPluginMeta().getVersion()
            + " enabled (schema=" + MythicAssetsCore.SCHEMA_VERSION
            + ", mc=" + serverMc
            + ", packFormats=" + packFmt.minFormat() + ".." + packFmt.maxFormat() + " (" + packFmt.eraLabel() + ")"
            + ", recipeChoice=" + RecipeChoiceCompat.activeModeName()
            + ", protectionHooks=" + protectionService.activeHookNames()
            + ", mythicMobsHook=" + mythicMobsHook.isAvailable()
            + ", betterModelHook=" + betterModelHook.isAvailable()
            + ", delivery=" + deliveryManager.getDeliveryModeLabel()
            + ", key=" + itemIdKey.asString()
            + ", activeBuild=" + (activeBuildId == null ? "none" : activeBuildId)
            + ", dataWriteLocked=" + dataWriteLocked
            + ", language=" + messageCatalog.language()
            + ", buildCache=" + (buildCacheEnabled ? "enabled" : "disabled")
            + ", msptSource=" + metricsTracker.serverMsptSource()
            + ", itemsAdderBridge=" + itemsAdderBridge.isAvailable() + ")");
    }

    @Override
    public void onDisable() {
        // Invalidate epoch so in-flight async builds never apply after disable (P04)
        lifecycleEpoch.incrementAndGet();
        if (creatorEditorGui != null) {
            creatorEditorGui.shutdown();
        }
        if (msptSamplerTask != null) {
            msptSamplerTask.cancel();
            msptSamplerTask = null;
        }
        if (cropGrowthTask != null) {
            cropGrowthTask.cancel();
            cropGrowthTask = null;
        }
        if (worldGenManager != null) {
            worldGenManager.detachFromLoadedWorlds();
        }
        if (bossEncounterManager != null) {
            bossEncounterManager.cancelAll();
        }
        if (entityManager != null) {
            entityManager.shutdown();
        }
        if (standaloneModelEngine != null) {
            standaloneModelEngine.shutdown();
        }
        if (mountManager != null) {
            mountManager.shutdown();
        }
        if (petManager != null) {
            petManager.shutdown();
        }
        if (wardrobeManager != null) {
            wardrobeManager.shutdown();
        }
        if (hudManager != null) {
            hudManager.stop();
        }
        if (effectManager != null) {
            effectManager.cancelAll();
        }
        if (recipeManager != null) {
            recipeManager.clearRecipes();
        }
        if (furnitureManager != null) {
            furnitureManager.flushAndCloseAllStorages();
            furnitureManager.cleanupAllSeats();
        }
        if (protectionService != null) {
            protectionService.shutdown();
        }
        if (deliveryManager != null) {
            deliveryManager.shutdown();
        }
        if (httpServer != null) {
            httpServer.stop();
        }
        Bukkit.getServicesManager().unregister(MythicAssetsApi.class, this);
    }

    public String reloadPluginConfig() {
        reloadConfig();
        applyLanguageConfig();
        applyBuildCacheConfig();
        evaluateDataCompatibility(getDataFolder().toPath().resolve("data"));
        boolean allowInVanilla = getConfig().getBoolean("crafting.allow-custom-items-in-vanilla-recipes", false);
        recipeManager.setAllowCustomInVanilla(allowInVanilla);
        applyItemUpdaterConfig();
        applyEmojiConfig();
        applyBlockToolConfig();
        applyCropAndWorldGenConfig();
        restartCropGrowthTicker();
        applyBossAndWardrobeConfig();
        reloadProtectionService();

        boolean deliveryEnabled = getConfig().getBoolean("delivery.enabled", false);
        String publicUrl = getConfig().getString("delivery.public-base-url", "");
        boolean sendOnJoin = getConfig().getBoolean("delivery.send-on-join", true);
        boolean required = getConfig().getBoolean("delivery.required", false);
        String prompt = getConfig().getString("delivery.prompt", "MythicAssets Resource Pack");

        deliveryManager.updateConfig(publicUrl, sendOnJoin, required, prompt);
        applyDeliveryHardeningConfig();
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
        return "allowCustomInVanilla=" + allowInVanilla
            + ", autoUpdate=" + itemAutoUpdater.isEnabled()
            + ", protectionHooks=" + protectionService.activeHookNames()
            + ", delivery=" + deliveryManager.getDeliveryModeLabel()
            + ", http=" + httpState
            + ", dataWriteLocked=" + dataWriteLocked
            + ", language=" + messageCatalog.language()
            + ", buildCache=" + (buildCacheEnabled ? "enabled" : "disabled")
            + ", activeBuild=" + activeBuildId();
    }

    private void setAllStoresWriteLocked(boolean locked, String reason) {
        this.dataWriteLocked = locked;
        this.dataWriteLockReason = reason == null ? "" : reason;
        if (rewardLedger != null) {
            rewardLedger.setWriteLocked(locked, this.dataWriteLockReason);
        }
        if (wardrobeStore != null) {
            wardrobeStore.setWriteLocked(locked, this.dataWriteLockReason);
        }
        if (petStore != null) {
            petStore.setWriteLocked(locked, this.dataWriteLockReason);
        }
        if (mountStore != null) {
            mountStore.setWriteLocked(locked, this.dataWriteLockReason);
        }
        if (playerStatsStore != null) {
            playerStatsStore.setWriteLocked(locked, this.dataWriteLockReason);
        }
    }

    public dev.mythicassets.core.compat.DataMigrationDryRunner.BootCompatibilityCheck evaluateDataCompatibility(Path dataDir) {
        var check = dev.mythicassets.core.compat.DataMigrationDryRunner.inspectReadOnly(dataDir);
        if (!check.canWrite()) {
            setAllStoresWriteLocked(true, check.reason());
            if (getLogger() != null) {
                getLogger().severe("[DataCompat] Khóa ghi dữ liệu để bảo vệ kho người chơi: " + check.reason());
            }
            return check;
        }
        // Keep all stores locked until every store file is validated AND reloaded from disk (P0 #1)
        setAllStoresWriteLocked(true, "Đang kiểm tra và nạp lại kho dữ liệu...");
        java.util.List<String> storeErrors = dev.mythicassets.core.compat.DataMigrationDryRunner.validateStoresReadOnly(dataDir);
        if (!storeErrors.isEmpty()) {
            String reason = "Không thể mở khóa ghi vì kho dữ liệu không đọc được: " + String.join("; ", storeErrors);
            setAllStoresWriteLocked(true, reason);
            if (getLogger() != null) {
                getLogger().severe("[DataCompat] " + reason);
            }
            return new dev.mythicassets.core.compat.DataMigrationDryRunner.BootCompatibilityCheck(
                false, false, true, false, check.detectedVersion(), reason
            );
        }
        try {
            if (rewardLedger != null) {
                rewardLedger.load();
            }
            if (wardrobeStore != null) {
                wardrobeStore.load();
            }
            if (petStore != null) {
                petStore.load();
            }
            if (mountStore != null) {
                mountStore.load();
            }
            if (playerStatsStore != null) {
                playerStatsStore.load();
            }
        } catch (Exception ex) {
            String reason = "Lỗi nạp lại kho dữ liệu trước khi mở khóa: " + ex.getMessage();
            setAllStoresWriteLocked(true, reason);
            if (getLogger() != null) {
                getLogger().severe("[DataCompat] " + reason);
            }
            return new dev.mythicassets.core.compat.DataMigrationDryRunner.BootCompatibilityCheck(
                false, false, true, false, check.detectedVersion(), reason
            );
        }
        setAllStoresWriteLocked(false, "");
        return check;
    }

    private void applyLanguageConfig() {
        String lang = getConfig().getString("messages.language", "vi");
        this.messageCatalog = new dev.mythicassets.core.i18n.MessageCatalog(lang);
    }

    private void applyBuildCacheConfig() {
        boolean enabled = getConfig().getBoolean("build.cache.enabled", false);
        int maxEntries = Math.max(1, getConfig().getInt("build.cache.max-entries", 8));
        long maxBytes = Math.max(1L, getConfig().getLong("build.cache.max-mb", 64L)) * 1024L * 1024L;
        this.buildCacheEnabled = enabled;
        this.packBuildCache = enabled ? new dev.mythicassets.core.zip.PackBuildCache(maxEntries, maxBytes) : null;
    }

    private void startMsptSampler() {
        if (metricsTracker == null) {
            return;
        }
        if (msptSamplerTask != null) {
            msptSamplerTask.cancel();
            msptSamplerTask = null;
        }
        org.bukkit.Server server = Bukkit.getServer();
        if (server == null) {
            metricsTracker.setServerMsptSource("unavailable");
            return;
        }
        java.lang.reflect.Method tickTimesMethod = null;
        java.lang.reflect.Method avgTickMethod = null;
        try {
            tickTimesMethod = server.getClass().getMethod("getTickTimes");
        } catch (NoSuchMethodException ignored) {
        }
        if (tickTimesMethod == null) {
            try {
                avgTickMethod = server.getClass().getMethod("getAverageTickTime");
            } catch (NoSuchMethodException ignored) {
            }
        }
        if (tickTimesMethod != null) {
            final java.lang.reflect.Method m = tickTimesMethod;
            metricsTracker.setServerMsptSource("paper.getTickTimes");
            this.msptSamplerTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
                try {
                    Object raw = m.invoke(server);
                    if (raw instanceof long[] arr && arr.length > 0) {
                        int recorded = 0;
                        for (int i = arr.length - 1; i >= 0 && recorded < 20; i--) {
                            if (arr[i] > 0L) {
                                metricsTracker.recordServerMsptNanos(arr[i]);
                                recorded++;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }, 20L, 20L);
        } else if (avgTickMethod != null) {
            final java.lang.reflect.Method m = avgTickMethod;
            metricsTracker.setServerMsptSource("paper.getAverageTickTime");
            this.msptSamplerTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
                try {
                    Object raw = m.invoke(server);
                    if (raw instanceof Number n && n.doubleValue() > 0.0) {
                        metricsTracker.recordServerAvgOnlyMs(n.doubleValue());
                    }
                } catch (Throwable ignored) {
                }
            }, 20L, 20L);
        } else {
            metricsTracker.setServerMsptSource("unavailable");
        }
    }

    private void applyItemUpdaterConfig() {
        if (itemAutoUpdater == null) {
            return;
        }
        boolean enabled = getConfig().getBoolean("items.auto-update.enabled", true);
        String modeRaw = getConfig().getString("items.auto-update.enchantment-mode", "MERGE");
        ItemAutoUpdater.EnchantmentMode mode = "REPLACE".equalsIgnoreCase(modeRaw)
            ? ItemAutoUpdater.EnchantmentMode.REPLACE
            : ItemAutoUpdater.EnchantmentMode.MERGE;
        itemAutoUpdater.reloadConfig(enabled, mode);
    }

    private void applyDeliveryHardeningConfig() {
        boolean rateLimitEnabled = getConfig().getBoolean("delivery.rate-limit.enabled", true);
        int rateLimitRps = getConfig().getInt("delivery.rate-limit.requests-per-second", 10);
        long maxCacheMb = Math.max(0L, getConfig().getLong("delivery.max-cache-mb", 128L));
        if (httpServer != null) {
            if (httpServer.getRateLimiter() != null) {
                httpServer.getRateLimiter().reconfigure(rateLimitEnabled, rateLimitRps);
            }
            httpServer.setMaxCacheBytes(maxCacheMb * 1024L * 1024L);
        }

        boolean extEnabled = getConfig().getBoolean("delivery.external-host.enabled", false);
        String extUrl = getConfig().getString("delivery.external-host.url", "");
        ExternalHostResolver extResolver = new ExternalHostResolver(extEnabled, extUrl);

        boolean kickDecline = getConfig().getBoolean("delivery.kick-on-decline", false);
        String kickDeclineMsg = getConfig().getString("delivery.kick-decline-message", PackDeliveryManager.DEFAULT_KICK_DECLINE_MSG);
        boolean kickFail = getConfig().getBoolean("delivery.kick-on-fail", false);
        String kickFailMsg = getConfig().getString("delivery.kick-fail-message", PackDeliveryManager.DEFAULT_KICK_FAIL_MSG);

        boolean lockEnabled = getConfig().getBoolean("delivery.pack-lock.enabled", false);
        long lockTimeoutSeconds = getConfig().getLong("delivery.pack-lock.timeout-seconds", 30L);
        boolean lockHideHud = getConfig().getBoolean("delivery.pack-lock.hide-hud", true);

        PackLockService lockService = deliveryManager.getPackLockService();
        lockService.reload(lockEnabled, lockTimeoutSeconds, lockHideHud);
        lockService.setOnLockCallback(uuid -> {
            if (!lockHideHud || hudManager == null) {
                return;
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                hudManager.hideAllBossBars(player);
            }
        });
        if (hudManager != null) {
            hudManager.setHudSuppressedCheck(lockService::shouldHideHud);
        }
        deliveryManager.updateHardeningConfig(extResolver, kickDecline, kickDeclineMsg, kickFail, kickFailMsg, lockService);

        boolean proxyManaged = getConfig().getBoolean("delivery.proxy-mode", false);
        long proxyDedupSeconds = getConfig().getLong("delivery.proxy-dedup-seconds", 0L);
        deliveryManager.updateProxyConfig(proxyManaged, proxyDedupSeconds);
    }

    private ProtectionService loadProtectionService() {
        boolean enabled = getConfig().getBoolean("protection.enabled", true);
        boolean wg = getConfig().getBoolean("protection.worldguard", true);
        boolean gp = getConfig().getBoolean("protection.griefprevention", true);
        boolean towny = getConfig().getBoolean("protection.towny", true);
        boolean fallback = getConfig().getBoolean("protection.bukkit-fake-event-fallback", true);
        String denyMsg = getConfig().getString("protection.deny-message", ProtectionService.DEFAULT_DENY_MESSAGE);
        return HookLoader.load(this, enabled, wg, gp, towny, fallback, denyMsg);
    }

    private void reloadProtectionService() {
        if (protectionService == null) {
            return;
        }
        boolean enabled = getConfig().getBoolean("protection.enabled", true);
        boolean wg = getConfig().getBoolean("protection.worldguard", true);
        boolean gp = getConfig().getBoolean("protection.griefprevention", true);
        boolean towny = getConfig().getBoolean("protection.towny", true);
        boolean fallback = getConfig().getBoolean("protection.bukkit-fake-event-fallback", true);
        String denyMsg = getConfig().getString("protection.deny-message", ProtectionService.DEFAULT_DENY_MESSAGE);
        protectionService.reload(enabled, HookLoader.discoverHooks(getLogger(), enabled, wg, gp, towny, fallback), denyMsg);
    }

    private void applyEmojiConfig() {
        if (extendedEmojiListener == null) {
            return;
        }
        extendedEmojiListener.reconfigure(
            getConfig().getBoolean("emoji.sign", true),
            getConfig().getBoolean("emoji.anvil", true),
            getConfig().getBoolean("emoji.book", true),
            getConfig().getBoolean("emoji.inventory-title", true),
            getConfig().getBoolean("emoji.scoreboard", true)
        );
    }

    private void applyBlockToolConfig() {
        if (customBlockManager == null) {
            return;
        }
        double fortuneBonus = getConfig().getDouble("blocks.fortune-bonus-per-level", BlockLootCalculator.DEFAULT_FORTUNE_BONUS_PER_LEVEL);
        customBlockManager.reloadConfig(
            getConfig().getBoolean("blocks.cancel-break-wrong-tool", true),
            getConfig().getString("blocks.wrong-tool-message", CustomBlockManager.DEFAULT_WRONG_TOOL_MESSAGE),
            fortuneBonus
        );
        customBlockManager.setMaxDisplaysPerChunk(getConfig().getInt("blocks.max-displays-per-chunk", 0));
        if (extendedLootListener != null) {
            extendedLootListener.setFortuneBonusPerLevel(fortuneBonus);
        }
    }

    private void applyCropAndWorldGenConfig() {
        double fortuneBonus = getConfig().getDouble("blocks.fortune-bonus-per-level", BlockLootCalculator.DEFAULT_FORTUNE_BONUS_PER_LEVEL);
        if (customCropManager != null) {
            customCropManager.reloadConfig(
                getConfig().getBoolean("crops.enabled", true),
                getConfig().getInt("crops.max-checks-per-tick", 64),
                fortuneBonus
            );
        }
        if (worldGenManager != null) {
            worldGenManager.reloadConfig(
                getConfig().getBoolean("worldgen.enabled", true),
                getConfig().getInt("worldgen.max-placements-per-chunk", 64)
            );
        }
    }

    private void restartCropGrowthTicker() {
        if (cropGrowthTask != null) {
            cropGrowthTask.cancel();
            cropGrowthTask = null;
        }
        if (customCropManager == null || !customCropManager.isEnabled() || Bukkit.getServer() == null) {
            return;
        }
        long interval = Math.max(20L, getConfig().getLong("crops.tick-interval-ticks", 200L));
        cropGrowthTask = Bukkit.getScheduler().runTaskTimer(
            this,
            () -> {
                if (customCropManager != null && customCropManager.isEnabled()) {
                    customCropManager.tickLoadedChunks(Bukkit.getWorlds());
                }
            },
            interval,
            interval
        );
    }

    public long getMigrationChunkBudgetMs() {
        return Math.max(1L, getConfig().getLong("migration.chunk-budget-ms", 15L));
    }

    public Map<String, String> getMigrationAliases() {
        org.bukkit.configuration.ConfigurationSection sec = getConfig().getConfigurationSection("migration.aliases");
        if (sec == null) {
            return Map.of();
        }
        Map<String, String> aliases = new java.util.LinkedHashMap<>();
        for (String key : sec.getKeys(false)) {
            String value = sec.getString(key);
            if (value != null && !value.isBlank()) {
                aliases.put(key, value);
            }
        }
        return java.util.Collections.unmodifiableMap(aliases);
    }

    private void applyBossAndWardrobeConfig() {
        if (bossEncounterManager != null) {
            bossEncounterManager.setDefaultCooldownSeconds(getConfig().getLong("bosses.default-ritual-cooldown-seconds", 10L));
        }
        java.util.List<String> arenaWorlds = getConfig().getStringList("wardrobe.arena-worlds");
        if (wardrobeManager != null) {
            wardrobeManager.setArenaWorlds(arenaWorlds);
            wardrobeManager.setEmoteRateLimitPerMinute(getConfig().getInt("emotes.max-per-minute", 12));
            wardrobeManager.setLobbyEmoteVolume((float) getConfig().getDouble("emotes.lobby-volume", 0.7));
        }
        if (petManager != null) {
            petManager.setArenaWorlds(arenaWorlds);
            petManager.setMaxVisiblePetsPerLobby(getConfig().getInt("pets.max-visible-per-lobby", 20));
        }
        if (mountManager != null) {
            mountManager.setArenaWorlds(arenaWorlds);
        }
    }

    public void activateBuildOnMainThread(BuildStore.StoredBuild build) {
        String prev = this.activeBuildId;
        this.activeSnapshot = build.snapshot();
        this.emojiReplacer = new EmojiReplacer(build.snapshot().fontGlyphs());
        this.activeBuildId = build.buildId();

        recipeManager.reloadRecipes();
        hudManager.onRegistryReload(build.snapshot());
        if (standaloneModelEngine != null) {
            standaloneModelEngine.reloadFromPacks(packsDir, build.snapshot());
        }
        if (furnitureManager != null) {
            furnitureManager.refreshLoadedFurniture();
        }
        if (extendedEmojiListener != null) {
            org.bukkit.scoreboard.ScoreboardManager sbMgr = Bukkit.getScoreboardManager();
            if (sbMgr != null) {
                extendedEmojiListener.replaceScoreboardObjectives(sbMgr.getMainScoreboard());
            }
            for (Player player : Bukkit.getOnlinePlayers()) {
                extendedEmojiListener.replaceScoreboardObjectives(player.getScoreboard());
            }
        }

        if (httpServer.isRunning() || deliveryManager.isExternalHostActive()) {
            long gen = getLifecycleEpoch();
            String expectedBuildId = build.buildId();
            deliveryManager.publishAndBroadcastAsync(
                expectedBuildId,
                build.manifest().zipSha1(),
                build.zipPath(),
                task -> Bukkit.getScheduler().runTaskAsynchronously(this, task),
                task -> Bukkit.getScheduler().runTask(this, task),
                () -> isEpochActive(gen) && expectedBuildId.equals(this.activeBuildId),
                msg -> getLogger().warning(msg)
            );
        }

        Bukkit.getPluginManager().callEvent(new MythicAssetsRegistryReloadEvent(prev, build.buildId(), registryVersion()));
    }

    public PackFormatConfig resolvePackFormatConfig() {
        String minVer = getConfig().getString("pack.min-client-version", MinecraftPackFormats.DEFAULT_MIN_CLIENT_VERSION);
        String maxVer = getConfig().getString("pack.max-client-version", MinecraftPackFormats.DEFAULT_MAX_CLIENT_VERSION);
        int minFmt = getConfig().getInt("pack.min-format", 0);
        int maxFmt = getConfig().getInt("pack.max-format", 0);
        int legacyFmt = getConfig().getInt("pack.pack-format", 0);
        if (!getConfig().isSet("pack.min-client-version") && legacyFmt > 0) {
            String legacyTarget = getConfig().getString("pack.target-client-version", "");
            if (legacyTarget != null && !legacyTarget.isBlank()) {
                maxVer = legacyTarget;
            }
        }
        String description = getConfig().getString("pack.description", PackFormatConfig.DEFAULT_DESCRIPTION);
        return MinecraftPackFormats.resolveConfig(
            minVer, maxVer, minFmt, maxFmt, legacyFmt,
            PaperRuntimeCompat.detectServerMinecraftVersion(),
            description
        );
    }

    public DeterministicPackBuilder createBuilder() {
        PackFormatConfig fmt = resolvePackFormatConfig();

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

    @Override
    public Collection<AssetId> listEffectIds() {
        return activeSnapshot.effects().values().stream().map(dev.mythicassets.core.model.EffectDefinition::id).toList();
    }

    @Override
    public Collection<AssetId> listBossIds() {
        return activeSnapshot.bosses().values().stream().map(dev.mythicassets.core.model.BossDefinition::id).toList();
    }

    @Override
    public Collection<AssetId> listEmoteIds() {
        return activeSnapshot.emotes().values().stream().map(dev.mythicassets.core.model.EmoteDefinition::id).toList();
    }

    @Override
    public Collection<AssetId> listCosmeticIds() {
        return activeSnapshot.cosmetics().values().stream().map(dev.mythicassets.core.model.CosmeticDefinition::id).toList();
    }

    @Override
    public boolean hasUnlockedEmote(java.util.UUID playerId, AssetId emoteId) {
        return wardrobeStore != null && emoteId != null && wardrobeStore.hasEmote(playerId, emoteId.asString());
    }

    @Override
    public boolean hasUnlockedCosmetic(java.util.UUID playerId, AssetId cosmeticId) {
        return wardrobeStore != null && cosmeticId != null && wardrobeStore.hasCosmetic(playerId, cosmeticId.asString());
    }

    @Override
    public boolean isBetterModelAvailable() {
        return betterModelHook != null && betterModelHook.isAvailable();
    }

    @Override
    public boolean isMythicMobsAvailable() {
        return mythicMobsHook != null && mythicMobsHook.isAvailable();
    }

    @Override
    public Collection<AssetId> listPetIds() {
        return activeSnapshot.pets().values().stream().map(dev.mythicassets.core.model.PetDefinition::id).toList();
    }

    @Override
    public Collection<AssetId> listMountIds() {
        return activeSnapshot.mounts().values().stream().map(dev.mythicassets.core.model.MountDefinition::id).toList();
    }

    @Override
    public boolean hasUnlockedPet(java.util.UUID playerId, AssetId petId) {
        return petStore != null && petId != null && petStore.hasPet(playerId, petId.asString());
    }

    @Override
    public boolean hasUnlockedMount(java.util.UUID playerId, AssetId mountId) {
        return mountStore != null && mountId != null && mountStore.hasMount(playerId, mountId.asString());
    }

    @Override
    public boolean isHidingOtherEmotes(java.util.UUID playerId) {
        return wardrobeStore != null && playerId != null && wardrobeStore.getProfile(playerId).hideOtherEmotes();
    }

    @Override
    public double getTickP95Ms() {
        return metricsTracker == null ? 0.0 : metricsTracker.snapshot().p95Ms();
    }

    @Override
    public Collection<AssetId> listModelIds() {
        return activeSnapshot.models().values().stream().map(dev.mythicassets.core.model.BbModelDefinition::id).toList();
    }

    @Override
    public boolean isStandaloneModelEngineAvailable() {
        return standaloneModelEngine != null && !standaloneModelEngine.listLoadedModelIds().isEmpty();
    }

    @Override
    public double getPlayerStat(java.util.UUID playerId, String key) {
        return playerStatsStore == null ? 0.0 : playerStatsStore.getStat(playerId, key);
    }

    @Override
    public void setPlayerStat(java.util.UUID playerId, String key, double value) {
        if (isDataWriteLocked() || playerStatsStore == null || playerStatsStore.isWriteLocked()) {
            if (getLogger() != null) {
                getLogger().warning("[PlayerStatsStore] Từ chối ghi stat vì dữ liệu đang bị khóa ghi: " + dataWriteLockReason);
            }
            return;
        }
        playerStatsStore.setStat(playerId, key, value);
        try {
            playerStatsStore.save();
        } catch (IOException ex) {
            getLogger().warning("[PlayerStatsStore] Không thể lưu player-stats.json: " + ex.getMessage());
        }
    }

    @Override
    public double incrementPlayerStat(java.util.UUID playerId, String key, double delta) {
        if (isDataWriteLocked() || playerStatsStore == null || playerStatsStore.isWriteLocked()) {
            if (getLogger() != null) {
                getLogger().warning("[PlayerStatsStore] Từ chối tăng stat vì dữ liệu đang bị khóa ghi: " + dataWriteLockReason);
            }
            return getPlayerStat(playerId, key);
        }
        double next = playerStatsStore.incrementStat(playerId, key, delta);
        try {
            playerStatsStore.save();
        } catch (IOException ex) {
            getLogger().warning("[PlayerStatsStore] Không thể lưu player-stats.json: " + ex.getMessage());
        }
        return next;
    }

    @Override
    public Collection<AssetId> listEntityIds() {
        return activeSnapshot.entities().values().stream().map(dev.mythicassets.core.model.EntityDefinition::id).toList();
    }

    @Override
    public boolean isPlayerDisguised(java.util.UUID playerId) {
        return entityManager != null && entityManager.isDisguised(playerId);
    }

    @Override
    public Optional<String> getRendererOwner(java.util.UUID entityId) {
        return betterModelHook == null ? Optional.empty() : betterModelHook.getRendererOwner(entityId).map(Enum::name);
    }

    @Override
    public int getActiveGroupPoseCount() {
        return wardrobeManager == null ? 0 : wardrobeManager.activeGroupPoseCount();
    }

    @Override
    public Collection<AssetId> listCropIds() {
        return activeSnapshot.crops().values().stream().map(dev.mythicassets.core.model.CropDefinition::id).toList();
    }

    @Override
    public Collection<AssetId> listWorldGenIds() {
        return activeSnapshot.worldgen().values().stream().map(dev.mythicassets.core.model.WorldGenPopulatorDefinition::id).toList();
    }

    @Override
    public Collection<AssetId> listTtfFontIds() {
        return activeSnapshot.ttfFonts().values().stream().map(dev.mythicassets.core.model.TtfFontDefinition::id).toList();
    }

    @Override
    public Optional<AssetId> getCropAt(org.bukkit.block.Block block) {
        return customCropManager == null ? Optional.empty() : customCropManager.getCropAt(block);
    }

    @Override
    public boolean plantCustomCrop(org.bukkit.Location location, AssetId cropId) {
        return customCropManager != null && customCropManager.plantCrop(location, cropId);
    }

    // --- Internal accessors ---

    public NamespacedKey getItemIdKey() {
        return itemIdKey;
    }

    public Path getPacksDir() {
        return packsDir;
    }

    public Path getDraftsDir() {
        return getDataFolder().toPath().resolve("drafts");
    }

    public Path getBackupsDir() {
        return getDataFolder().toPath().resolve("backups");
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

    public ItemAutoUpdater getItemAutoUpdater() {
        return itemAutoUpdater;
    }

    public ProtectionService getProtectionService() {
        return protectionService;
    }

    public MythicMobsHook getMythicMobsHook() {
        return mythicMobsHook;
    }

    public BetterModelHook getBetterModelHook() {
        return betterModelHook;
    }

    public BossEncounterManager getBossEncounterManager() {
        return bossEncounterManager;
    }

    public WardrobeManager getWardrobeManager() {
        return wardrobeManager;
    }

    public PlayerWardrobeStore getWardrobeStore() {
        return wardrobeStore;
    }

    public PetCollectionStore getPetStore() {
        return petStore;
    }

    public PetManager getPetManager() {
        return petManager;
    }

    public MountManager getMountManager() {
        return mountManager;
    }

    public dev.mythicassets.paper.model.StandaloneModelEngine getStandaloneModelEngine() {
        return standaloneModelEngine;
    }

    public dev.mythicassets.paper.entity.EntityManager getEntityManager() {
        return entityManager;
    }

    public dev.mythicassets.core.stats.PlayerStatsStore getPlayerStatsStore() {
        return playerStatsStore;
    }

    public CustomBlockManager getCustomBlockManager() {
        return customBlockManager;
    }

    public dev.mythicassets.paper.world.CustomCropManager getCustomCropManager() {
        return customCropManager;
    }

    public dev.mythicassets.paper.world.WorldGenManager getWorldGenManager() {
        return worldGenManager;
    }

    public ExtendedLootListener getExtendedLootListener() {
        return extendedLootListener;
    }

    public FurnitureManager getFurnitureManager() {
        return furnitureManager;
    }

    public ItemsAdderRuntimeMigrator getRuntimeMigrator() {
        return runtimeMigrator;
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

    public EffectManager getEffectManager() {
        return effectManager;
    }

    public dev.mythicassets.core.perf.TickMetricsTracker getMetricsTracker() {
        return metricsTracker;
    }

    public ExtendedEmojiListener getExtendedEmojiListener() {
        return extendedEmojiListener;
    }

    public AssetBrowserGui getBrowserGui() {
        return browserGui;
    }

    public dev.mythicassets.paper.gui.CreatorEditorGui getCreatorEditorGui() {
        return creatorEditorGui;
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

    @Override
    public boolean isDataWriteLocked() {
        return dataWriteLocked;
    }

    public String getDataWriteLockReason() {
        return dataWriteLockReason;
    }

    public dev.mythicassets.core.i18n.MessageCatalog getMessageCatalog() {
        return messageCatalog;
    }

    public dev.mythicassets.core.author.DraftLockStore getDraftLockStore() {
        return draftLockStore;
    }

    public dev.mythicassets.core.zip.PackBuildCache getPackBuildCache() {
        return packBuildCache;
    }

    public boolean isBuildCacheEnabled() {
        return buildCacheEnabled;
    }

    public Object getNamespaceMutationLock() {
        return namespaceMutationLock;
    }

    public long getLifecycleEpoch() {
        return lifecycleEpoch.get();
    }

    public boolean isEpochActive(long expected) {
        return isEnabled() && lifecycleEpoch.get() == expected;
    }

    @Override
    public boolean hasCapability(String capability) {
        if (capability == null || capability.isBlank()) {
            return false;
        }
        return switch (capability.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "standalone_models" -> standaloneModelEngine != null;
            case "bettermodel" -> betterModelHook != null && betterModelHook.isAvailable();
            case "mythicmobs" -> mythicMobsHook != null && mythicMobsHook.isAvailable();
            case "data_write" -> !isDataWriteLocked();
            case "i18n" -> messageCatalog != null;
            case "pack_catalog" -> true;
            default -> MythicAssetsApi.super.hasCapability(capability);
        };
    }

    @Override
    public String getLanguage() {
        return messageCatalog != null ? messageCatalog.language() : MythicAssetsApi.super.getLanguage();
    }

    @Override
    public boolean hasActiveBuild() {
        return activeBuildId().isPresent();
    }
}
