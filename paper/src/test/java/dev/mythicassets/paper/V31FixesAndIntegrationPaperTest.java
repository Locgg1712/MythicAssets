package dev.mythicassets.paper;

import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.compat.DataMigrationDryRunner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.i18n.MessageCatalog;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.core.stats.PlayerStatsStore;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.PackBuildCache;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.companion.PetManager;
import dev.mythicassets.paper.delivery.HttpPackServer;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.delivery.PackLockService;
import dev.mythicassets.paper.delivery.RateLimiter;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.ItemAutoUpdater;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import io.papermc.paper.plugin.configuration.PluginMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Paper integration regression tests for v3.1.0: A02/I01 write-lock enforcement,
 * A03 unified schema, A06 safe catalog CLI, I02 draft lock drift, I03 VI/EN + diag/status,
 * and I05 honest MSPT reporting.
 */
@Tag("contract")
class V31FixesAndIntegrationPaperTest {

    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    );

    private static String sha256File(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(Files.readAllBytes(path)));
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = MythicAssetsPlugin.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static CommandSender mockSender(boolean admin, List<String> out) {
        CommandSender s = mock(CommandSender.class);
        when(s.hasPermission(anyString())).thenReturn(admin);
        when(s.getName()).thenReturn(admin ? "admin" : "player");
        doAnswer(inv -> { out.add(inv.getArgument(0)); return null; }).when(s).sendMessage(anyString());
        return s;
    }

    private static MythicAssetsPlugin mockPluginWithStores(Path root) throws Exception {
        Path data = root.resolve("data");
        Files.createDirectories(data);
        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        RewardLedger rewardLedger = new RewardLedger(data.resolve("boss-rewards.json"));
        PlayerWardrobeStore wardrobeStore = new PlayerWardrobeStore(data.resolve("wardrobe.json"));
        PetCollectionStore petStore = new PetCollectionStore(data.resolve("pets.json"));
        MountOwnershipStore mountStore = new MountOwnershipStore(data.resolve("mounts.json"));
        PlayerStatsStore statsStore = new PlayerStatsStore(data.resolve("player-stats.json"));

        setField(plugin, "rewardLedger", rewardLedger);
        setField(plugin, "wardrobeStore", wardrobeStore);
        setField(plugin, "petStore", petStore);
        setField(plugin, "mountStore", mountStore);
        setField(plugin, "playerStatsStore", statsStore);
        setField(plugin, "messageCatalog", new MessageCatalog("vi"));

        when(plugin.getLogger()).thenReturn(Logger.getLogger("MythicAssetsTest"));
        when(plugin.getDataFolder()).thenReturn(root.toFile());
        when(plugin.getPlayerStatsStore()).thenReturn(statsStore);
        when(plugin.getWardrobeStore()).thenReturn(wardrobeStore);
        when(plugin.getPetStore()).thenReturn(petStore);
        when(plugin.getMessageCatalog()).thenCallRealMethod();
        when(plugin.evaluateDataCompatibility(any(Path.class))).thenCallRealMethod();
        when(plugin.isDataWriteLocked()).thenCallRealMethod();
        when(plugin.getDataWriteLockReason()).thenCallRealMethod();
        when(plugin.getPlayerStat(any(UUID.class), anyString())).thenCallRealMethod();
        when(plugin.incrementPlayerStat(any(UUID.class), anyString(), anyDouble())).thenCallRealMethod();
        doCallRealMethod().when(plugin).setPlayerStat(any(UUID.class), anyString(), anyDouble());
        when(plugin.hasCapability(anyString())).thenCallRealMethod();
        return plugin;
    }

    @Test
    void a02AndI01WriteLockBlocksAllFiveStoresForFutureAndCorruptMeta(@TempDir Path tmp) throws Exception {
        for (String metaJson : List.of("{\"formatVersion\":4}", "{broken")) {
            Path root = tmp.resolve(metaJson.startsWith("{\"f") ? "v4" : "corrupt");
            Path data = root.resolve("data");
            Files.createDirectories(data);

            List<Path> tracked = List.of(
                data.resolve(DataMigrationDryRunner.META_FILE),
                data.resolve("wardrobe.json"),
                data.resolve("pets.json"),
                data.resolve("mounts.json"),
                data.resolve("player-stats.json"),
                data.resolve("boss-rewards.json")
            );
            Files.writeString(tracked.get(0), metaJson, StandardCharsets.UTF_8);
            Files.writeString(tracked.get(1), "{}", StandardCharsets.UTF_8);
            Files.writeString(tracked.get(2), "{}", StandardCharsets.UTF_8);
            Files.writeString(tracked.get(3), "{}", StandardCharsets.UTF_8);
            Files.writeString(tracked.get(4), "{}", StandardCharsets.UTF_8);
            Files.writeString(tracked.get(5), "[]", StandardCharsets.UTF_8);

            List<String> beforeHashes = new ArrayList<>();
            for (Path p : tracked) {
                beforeHashes.add(sha256File(p));
            }

            MythicAssetsPlugin plugin = mockPluginWithStores(root);
            var check = plugin.evaluateDataCompatibility(data);
            assertFalse(check.canWrite());
            assertTrue(plugin.isDataWriteLocked());
            assertFalse(plugin.hasCapability("data_write"));

            PlayerWardrobeStore ws = plugin.getWardrobeStore();
            PetCollectionStore ps = plugin.getPetStore();
            PlayerStatsStore ss = plugin.getPlayerStatsStore();
            Field msField = MythicAssetsPlugin.class.getDeclaredField("mountStore");
            msField.setAccessible(true);
            MountOwnershipStore ms = (MountOwnershipStore) msField.get(plugin);
            Field rlField = MythicAssetsPlugin.class.getDeclaredField("rewardLedger");
            rlField.setAccessible(true);
            RewardLedger rl = (RewardLedger) rlField.get(plugin);

            assertTrue(ws.isWriteLocked());
            assertTrue(ps.isWriteLocked());
            assertTrue(ms.isWriteLocked());
            assertTrue(ss.isWriteLocked());
            assertTrue(rl.isWriteLocked());

            UUID uid = UUID.randomUUID();
            plugin.setPlayerStat(uid, "boss_kills", 9.0);
            assertEquals(0.0, plugin.incrementPlayerStat(uid, "boss_kills", 1.0));

            WardrobeManager wm = new WardrobeManager(
                plugin, null, null, null, ws, AssetRegistrySnapshot::empty, () -> new EmojiReplacer(Map.of())
            );
            wm.setStatsStore(ss);
            assertFalse(wm.unlockEmote(uid, "d:wave", "boss"));
            assertFalse(wm.unlockCosmetic(uid, "d:hat", "boss"));
            Player player = mock(Player.class);
            when(player.getUniqueId()).thenReturn(uid);
            when(player.getName()).thenReturn("tester");
            assertFalse(wm.equipCosmetic(player, AssetId.parse("d:hat")).ok());
            assertFalse(wm.unequipSlot(player, dev.mythicassets.core.model.CosmeticDefinition.CosmeticSlot.HEAD).ok());

            PetManager pm = new PetManager(plugin, null, null, ps, AssetRegistrySnapshot::empty);
            pm.setStatsStore(ss);
            assertFalse(pm.unlockPet(uid, "d:fox"));

            MountManager mm = new MountManager(plugin, null, null, ms, AssetRegistrySnapshot::empty);
            assertFalse(mm.unlockMount(uid, "d:horse"));

            // CLI /ma stats set|add|reset must refuse writes cleanly
            MaCommand cmd = new MaCommand(plugin);
            Command bukkitCmd = mock(Command.class);
            List<String> out = new ArrayList<>();
            CommandSender admin = mockSender(true, out);
            try (MockedStatic<Bukkit> mocked = mockStatic(Bukkit.class)) {
                mocked.when(() -> Bukkit.getPlayerExact("tester")).thenReturn(player);
                assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"stats", "tester", "set", "boss_kills", "5"}));
                assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"stats", "tester", "add", "boss_kills", "1"}));
                assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"stats", "tester", "reset"}));
            }
            assertTrue(out.stream().allMatch(s -> s.contains("bị khóa") || s.contains("locked")));

            for (int i = 0; i < tracked.size(); i++) {
                assertEquals(beforeHashes.get(i), sha256File(tracked.get(i)),
                    "Store file modified while write-locked: " + tracked.get(i).getFileName());
            }
        }

        // Positive control: valid v3 metadata unlocks writes and persists stats cleanly
        Path validRoot = tmp.resolve("valid_v3");
        Path validData = validRoot.resolve("data");
        Files.createDirectories(validData);
        Files.writeString(validData.resolve(DataMigrationDryRunner.META_FILE), "{\"formatVersion\":3}", StandardCharsets.UTF_8);
        MythicAssetsPlugin validPlugin = mockPluginWithStores(validRoot);
        var okCheck = validPlugin.evaluateDataCompatibility(validData);
        assertTrue(okCheck.canWrite());
        assertFalse(validPlugin.isDataWriteLocked());
        assertTrue(validPlugin.hasCapability("data_write"));

        UUID uid = UUID.randomUUID();
        assertEquals(2.0, validPlugin.incrementPlayerStat(uid, "boss_kills", 2.0));
        PlayerStatsStore reloaded = new PlayerStatsStore(validData.resolve("player-stats.json"));
        reloaded.load();
        assertEquals(2.0, reloaded.getStat(uid, "boss_kills"));
    }

    @Test
    void a03AddonUsesApiSchemaVersionToBuildPack(@TempDir Path tmp) throws IOException {
        MythicAssetsApi api = mock(MythicAssetsApi.class);
        when(api.schemaVersion()).thenCallRealMethod();
        int schema = api.schemaVersion();
        assertEquals(1, schema);

        Path packs = tmp.resolve("packs");
        Files.createDirectories(packs.resolve("addon/textures/item"));
        Files.write(packs.resolve("addon/textures/item/gem.png"), PNG);
        Files.writeString(packs.resolve("addon/pack.yml"), """
            schema: %d
            namespace: addon
            items:
              gem:
                material: DIAMOND
                texture: item/gem
            """.formatted(schema));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var res = builder.build(packs, tmp.resolve("imports"), "addon-b1");
        assertTrue(res.success(), () -> res.validation().formatReport());
    }

    @Test
    void a06CatalogCliHandlesTruncatedJsonEmptyUnknownTransitiveCycleAndPermissions(@TempDir Path tmp) throws IOException {
        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(tmp.toFile());
        when(plugin.getMessageCatalog()).thenReturn(new MessageCatalog("vi"));
        when(plugin.hasCapability("standalone_models")).thenReturn(true);

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);
        Path catalog = tmp.resolve("catalog.json");

        // 1. Truncated JSON: non-OP denied BEFORE reading file
        Files.writeString(catalog, "[{", StandardCharsets.UTF_8);
        List<String> userOut = new ArrayList<>();
        assertTrue(cmd.onCommand(mockSender(false, userOut), bukkitCmd, "ma", new String[]{"catalog", "check"}));
        assertTrue(userOut.get(0).contains("quyền"));

        // 2. Admin sees clean error, no exception
        List<String> truncOut = new ArrayList<>();
        assertTrue(cmd.onCommand(mockSender(true, truncOut), bukkitCmd, "ma", new String[]{"catalog", "check"}));
        assertTrue(truncOut.get(0).contains("catalog.json"));

        // 3. Empty catalog never reports safe
        Files.writeString(catalog, "[]", StandardCharsets.UTF_8);
        List<String> emptyOut = new ArrayList<>();
        assertTrue(cmd.onCommand(mockSender(true, emptyOut), bukkitCmd, "ma", new String[]{"catalog", "impact", "unknown"}));
        assertTrue(emptyOut.get(0).contains("CATALOG_EMPTY_OR_UNKNOWN"));
        assertFalse(emptyOut.get(0).toLowerCase().contains("gỡ gói unknown an toàn"));

        // 4. Chain A -> B -> C + cycle X <-> Y
        Files.writeString(catalog, """
            [
              {"id":"C","version":"1.0.0","dependencies":[],"namespaces":["c"]},
              {"id":"B","version":"1.0.0","dependencies":["C"],"namespaces":["b"]},
              {"id":"A","version":"1.0.0","dependencies":["B"],"namespaces":["a"]},
              {"id":"X","version":"1.0.0","dependencies":["Y"],"namespaces":["x"]},
              {"id":"Y","version":"1.0.0","dependencies":["X"],"namespaces":["y"]}
            ]
            """, StandardCharsets.UTF_8);
        List<String> chainOut = new ArrayList<>();
        CommandSender admin = mockSender(true, chainOut);
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "impact", "C"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "impact", "A"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "impact", "ghost"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "impact", "X"}));

        assertTrue(chainOut.get(0).contains("BLOCKED_DEPENDENTS")
            && chainOut.get(0).contains("direct=[B]")
            && chainOut.get(0).contains("transitive=[A]"));
        assertTrue(chainOut.get(1).contains("SAFE"));
        assertTrue(chainOut.get(2).contains("NOT_FOUND"));
        assertTrue(chainOut.get(3).contains("CYCLE_DETECTED"));
    }

    @Test
    void i02I03I05BilingualDiagStatusDraftDriftAndMspt(@TempDir Path tmp) throws Exception {
        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        PluginMeta meta = mock(PluginMeta.class);
        when(meta.getVersion()).thenReturn("3.1.0");
        when(plugin.getPluginMeta()).thenReturn(meta);
        when(plugin.getDataFolder()).thenReturn(tmp.toFile());
        when(plugin.getActiveSnapshot()).thenReturn(AssetRegistrySnapshot.empty());
        when(plugin.apiVersion()).thenReturn("3.1");
        when(plugin.schemaVersion()).thenReturn(1);
        when(plugin.dataFormatVersion()).thenReturn(3);
        when(plugin.activeBuildId()).thenReturn(Optional.of("b-31"));
        when(plugin.isDataWriteLocked()).thenReturn(true);
        when(plugin.getDataWriteLockReason()).thenReturn("format v4 > v3");
        when(plugin.isBuildCacheEnabled()).thenReturn(true);
        when(plugin.getPackBuildCache()).thenReturn(new PackBuildCache(4, 1024L * 1024L));

        TickMetricsTracker tracker = new TickMetricsTracker();
        when(plugin.getMetricsTracker()).thenReturn(tracker);

        PackDeliveryManager delivery = new PackDeliveryManager(null, "https://host/pack.zip?token=SECRET123", false, false, "pack");
        PackLockService lockSvc = mock(PackLockService.class);
        when(lockSvc.lockedCount()).thenReturn(0);
        // Use real PackDeliveryManager active URL redaction check via diag
        when(plugin.getDeliveryManager()).thenReturn(delivery);
        HttpPackServer http = new HttpPackServer("127.0.0.1", 0, new RateLimiter(true, 10));
        when(plugin.getHttpServer()).thenReturn(http);
        ItemAutoUpdater updater = mock(ItemAutoUpdater.class);
        when(plugin.getItemAutoUpdater()).thenReturn(updater);
        ProtectionService prot = mock(ProtectionService.class);
        when(prot.activeHookNames()).thenReturn(List.of());
        when(plugin.getProtectionService()).thenReturn(prot);
        when(plugin.getMythicMobsHook()).thenReturn(mock(dev.mythicassets.paper.hook.MythicMobsHook.class));
        when(plugin.getBetterModelHook()).thenReturn(mock(dev.mythicassets.paper.hook.BetterModelHook.class));
        when(plugin.getItemsAdderBridge()).thenReturn(mock(dev.mythicassets.paper.bridge.ItemsAdderBridge.class));
        when(plugin.resolvePackFormatConfig()).thenReturn(PackFormatConfig.UNVERIFIED);

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);

        // VI -> EN -> VI language switching
        when(plugin.getMessageCatalog()).thenReturn(new MessageCatalog("vi"));
        List<String> viOut = new ArrayList<>();
        cmd.onCommand(mockSender(false, viOut), bukkitCmd, "ma", new String[]{"diag"});
        assertTrue(viOut.get(0).contains("Bạn không có quyền"));

        when(plugin.getMessageCatalog()).thenReturn(new MessageCatalog("en"));
        List<String> enOut = new ArrayList<>();
        cmd.onCommand(mockSender(false, enOut), bukkitCmd, "ma", new String[]{"diag"});
        assertTrue(enOut.get(0).contains("Missing permission"));

        // /ma diag shows V3.1 fields & redacts token
        List<String> diagOut = new ArrayList<>();
        cmd.onCommand(mockSender(true, diagOut), bukkitCmd, "ma", new String[]{"diag", "bundle"});
        String report = String.join("\n", diagOut);
        assertTrue(report.contains("schema=1"));
        assertTrue(report.contains("format v4 > v3"));
        assertTrue(report.contains("lang=en"));
        assertTrue(report.contains("unavailable"));
        assertFalse(report.contains("SECRET123"));

        // /ma status includes V3.1 fields
        List<String> statusOut = new ArrayList<>();
        cmd.onCommand(mockSender(true, statusOut), bukkitCmd, "ma", new String[]{"status"});
        String status = statusOut.get(0);
        assertTrue(status.contains("Data Write Lock: LOCKED"));
        assertTrue(status.contains("Language: en"));
        assertTrue(status.contains("Build Cache: entries=0/4"));
        assertTrue(status.contains("MSPT Source: unavailable"));

        // /ma perf shows unavailable before samples, real avg/p95/p99 after samples
        List<String> perfBefore = new ArrayList<>();
        cmd.onCommand(mockSender(true, perfBefore), bukkitCmd, "ma", new String[]{"perf"});
        assertTrue(perfBefore.get(0).contains("chưa có dữ liệu"));

        tracker.setServerMsptSource("paper.getTickTimes");
        tracker.recordServerMsptNanos(10_000_000L);
        tracker.recordServerMsptNanos(30_000_000L);
        List<String> perfAfter = new ArrayList<>();
        cmd.onCommand(mockSender(true, perfAfter), bukkitCmd, "ma", new String[]{"perf"});
        assertTrue(perfAfter.get(0).contains("paper.getTickTimes"));
        assertFalse(perfAfter.get(0).contains("chưa có dữ liệu"));

        // /ma perf avg-only mode never fabricates p95/p99
        tracker.reset();
        tracker.setServerMsptSource("paper.getAverageTickTime");
        tracker.recordServerAvgOnlyMs(14.25);
        List<String> perfAvgOnly = new ArrayList<>();
        cmd.onCommand(mockSender(true, perfAvgOnly), bukkitCmd, "ma", new String[]{"perf"});
        assertTrue(perfAvgOnly.get(0).contains("avg=14.25ms avg-only"));
        assertFalse(perfAvgOnly.get(0).contains("serverMspt(avg=14.25ms p95="));

        // I02: DraftLockStore detects external YAML edit on /ma author activate
        Path fixture = Path.of("..", "fixtures", "packs", "shadowmancer_full").toAbsolutePath().normalize();
        if (!Files.isDirectory(fixture)) {
            fixture = Path.of("fixtures", "packs", "shadowmancer_full").toAbsolutePath().normalize();
        }
        Path packs = tmp.resolve("packs");
        Path drafts = tmp.resolve("drafts");
        Path backups = tmp.resolve("backups");
        Path imports = tmp.resolve("imports");
        dev.mythicassets.core.author.ThemePaletteSwapper.recolorPack(fixture, packs.resolve("shadow"), Map.of("#010101", "#010101"), false);
        DraftLockStore lockStore = new DraftLockStore(tmp.resolve("draft-locks.json"), System::currentTimeMillis);
        when(plugin.getPacksDir()).thenReturn(packs);
        when(plugin.getDraftsDir()).thenReturn(drafts);
        when(plugin.getBackupsDir()).thenReturn(backups);
        when(plugin.getImportsDir()).thenReturn(imports);
        when(plugin.getDraftLockStore()).thenReturn(lockStore);
        when(plugin.getNamespaceMutationLock()).thenReturn(new Object());

        List<String> authorOut = new ArrayList<>();
        CommandSender admin = mockSender(true, authorOut);
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"author", "recolor", "shadow", "ice1", "ice"}));
        Path draftYaml = drafts.resolve("ice1/pack.yml");
        assertTrue(Files.isRegularFile(draftYaml));
        // External edit triggers conflict check
        Files.writeString(draftYaml, Files.readString(draftYaml) + "\n# external edit\n", StandardCharsets.UTF_8);
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"author", "activate", "ice1", "shadow"}));
        assertTrue(authorOut.get(authorOut.size() - 1).contains("external-edit"));
        // --force bypasses drift warning and validates candidate tree cleanly
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"author", "activate", "ice1", "shadow", "--force"}));
        assertTrue(authorOut.get(authorOut.size() - 1).contains("kích hoạt") || authorOut.get(authorOut.size() - 1).contains("Đã"));

        // Tab completion exposes --clean and --confirm
        assertTrue(cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"build", "--"}).contains("--clean"));
        assertTrue(cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"import", "itemsadder", "--"}).contains("--confirm"));
    }

    @Test
    void v311FutureStoreInsideCurrentMetaAndFractionalFormatStayLocked(@TempDir Path tmp) throws Exception {
        for (String meta : List.of(
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":{\"formatVersion\":4}}}",
            "{\"formatVersion\":3.5}"
        )) {
            Path root = tmp.resolve(meta.contains("stores") ? "nested_v4" : "frac_v35");
            Path data = root.resolve("data");
            Files.createDirectories(data);
            Files.writeString(data.resolve(DataMigrationDryRunner.META_FILE), meta, StandardCharsets.UTF_8);
            Path statsFile = data.resolve("player-stats.json");
            Files.writeString(statsFile, "{}", StandardCharsets.UTF_8);

            MythicAssetsPlugin plugin = mockPluginWithStores(root);
            var check = plugin.evaluateDataCompatibility(data);
            assertFalse(check.canWrite());
            assertTrue(plugin.isDataWriteLocked());
            plugin.incrementPlayerStat(new UUID(0, 1), "boss_kills", 1.0);
            assertEquals("{}", Files.readString(statsFile));
        }
    }

    @Test
    void v311RestoredStatsSurviveUnlockAndCorruptStoreKeepsLock(@TempDir Path tmp) throws Exception {
        Path root = tmp.resolve("restore_unlock");
        Path data = root.resolve("data");
        Files.createDirectories(data);
        Path metaFile = data.resolve(DataMigrationDryRunner.META_FILE);
        Path statsFile = data.resolve("player-stats.json");
        UUID uid = new UUID(0, 1);

        // Start locked on v4
        Files.writeString(metaFile, "{\"formatVersion\":4}", StandardCharsets.UTF_8);
        Files.writeString(statsFile, "{}", StandardCharsets.UTF_8);
        MythicAssetsPlugin plugin = mockPluginWithStores(root);
        assertFalse(plugin.evaluateDataCompatibility(data).canWrite());
        assertTrue(plugin.isDataWriteLocked());

        // Restore player-stats.json with boss_kills=41 and revert metadata to v3
        Files.writeString(statsFile, "{\"" + uid + "\":{\"boss_kills\":41}}", StandardCharsets.UTF_8);
        Files.writeString(metaFile, "{\"formatVersion\":3}", StandardCharsets.UTF_8);
        assertTrue(plugin.evaluateDataCompatibility(data).canWrite());
        assertFalse(plugin.isDataWriteLocked());
        assertEquals(42.0, plugin.incrementPlayerStat(uid, "boss_kills", 1.0));

        // Verify persisted on disk
        PlayerStatsStore reloaded = new PlayerStatsStore(statsFile);
        reloaded.load();
        assertEquals(42.0, reloaded.getStat(uid, "boss_kills"));

        // Corrupt store keeps lock even when format-meta.json is valid v3
        Path corruptRoot = tmp.resolve("corrupt_unlock");
        Path corruptData = corruptRoot.resolve("data");
        Files.createDirectories(corruptData);
        Files.writeString(corruptData.resolve(DataMigrationDryRunner.META_FILE), "{\"formatVersion\":3}", StandardCharsets.UTF_8);
        Files.writeString(corruptData.resolve("player-stats.json"), "{bad", StandardCharsets.UTF_8);
        MythicAssetsPlugin corruptPlugin = mockPluginWithStores(corruptRoot);
        var corruptCheck = corruptPlugin.evaluateDataCompatibility(corruptData);
        assertFalse(corruptCheck.canWrite());
        assertTrue(corruptPlugin.isDataWriteLocked());
        assertEquals("{bad", Files.readString(corruptData.resolve("player-stats.json")));
    }

    @Test
    void v311CatalogAndStatusEdgeBranches(@TempDir Path tmp) throws IOException {
        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(tmp.toFile());
        when(plugin.getMessageCatalog()).thenReturn(new MessageCatalog("en"));
        when(plugin.hasCapability("standalone_models")).thenReturn(false);
        when(plugin.hasCapability("bettermodel")).thenReturn(false);

        Path catalog = tmp.resolve("catalog.json");
        Files.writeString(catalog, """
            [
              {"id":"rev","version":"1.0.0","dependencies":[],"namespaces":["r"],"revoked":true},
              {"id":"needs_bm","version":"1.0.0","dependencies":[],"namespaces":["bm"],"requiredRenderers":["bettermodel"]}
            ]
            """, StandardCharsets.UTF_8);

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);
        List<String> out = new ArrayList<>();
        CommandSender admin = mockSender(true, out);

        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "list"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "check"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "impact"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "bogus"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog"}));

        assertTrue(out.get(0).contains("[REVOKED]"));
        assertTrue(out.get(1).contains("bettermodel"));
        assertTrue(out.get(2).contains("Cú pháp"));
        assertTrue(out.get(3).contains("Cú pháp"));
        assertTrue(out.get(4).contains("Pack catalog"));
    }
}

