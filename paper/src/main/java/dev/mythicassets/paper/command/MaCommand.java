package dev.mythicassets.paper.command;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.migration.MigrationReport;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.HudDefinition;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.ValidationResult;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.validator.PackConflictScanner;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.paper.MythicAssetsPlugin;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.item.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Full {@code /ma} command suite covering validation, conflict scanning, async single-flight
 * builds, build diffs, atomic apply/rollback (with preview), safe give, inspect, GUI browser,
 * emojis, HUDs, sounds, repair, status diagnostics, and ItemsAdder static + runtime migration.
 */
public final class MaCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
        "validate", "conflicts", "build", "diff", "apply", "rollback", "reload", "list", "give", "inspect",
        "rename", "item", "furniture", "gui", "editor", "studio", "emoji", "hud", "effect", "boss", "emote", "wardrobe",
        "pet", "mount", "model", "entity", "stats", "author", "perf", "diag", "catalog", "playsound", "repair", "status", "import", "migrate"
    );

    private static final List<String> LIST_CATEGORIES = List.of(
        "items", "blocks", "furniture", "fonts", "ttf_fonts", "crops", "worldgen", "huds", "effects", "bosses", "emotes", "cosmetics",
        "pets", "mounts", "models", "entities", "sounds", "recipes", "loots", "builds"
    );

    private final MythicAssetsPlugin plugin;

    public MaCommand(MythicAssetsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("MythicAssets v" + plugin.getPluginMeta().getVersion()
                + " | Lệnh: /ma <" + String.join("|", SUBCOMMANDS) + ">");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "validate" -> handleValidate(sender);
            case "conflicts" -> handleConflicts(sender);
            case "build" -> handleBuild(sender, args);
            case "diff" -> handleDiff(sender, args);
            case "apply" -> handleApply(sender, args);
            case "rollback" -> handleRollback(sender);
            case "reload" -> handleReload(sender);
            case "list" -> handleList(sender, args);
            case "give" -> handleGive(sender, args);
            case "inspect" -> handleInspect(sender);
            case "rename" -> handleRename(sender, args);
            case "item" -> handleItem(sender, args);
            case "furniture" -> handleFurniture(sender, args);
            case "gui" -> handleGui(sender, args);
            case "editor" -> handleEditor(sender, args);
            case "studio" -> handleStudio(sender, args);
            case "emoji" -> handleEmoji(sender, args);
            case "hud" -> handleHud(sender, args);
            case "effect" -> handleEffect(sender, args);
            case "boss" -> handleBoss(sender, args);
            case "emote" -> handleEmote(sender, args);
            case "wardrobe" -> handleWardrobe(sender, args);
            case "pet" -> handlePet(sender, args);
            case "mount" -> handleMount(sender, args);
            case "model" -> handleModel(sender, args);
            case "entity" -> handleEntity(sender, args);
            case "stats" -> handleStats(sender, args);
            case "author" -> handleAuthor(sender, args);
            case "perf" -> handlePerf(sender, args);
            case "diag" -> handleDiag(sender, args);
            case "catalog" -> handleCatalog(sender, args);
            case "playsound" -> handlePlaySound(sender, args);
            case "repair" -> handleRepair(sender, args);
            case "status" -> handleStatus(sender);
            case "import" -> handleImport(sender, args);
            case "migrate" -> handleMigrate(sender, args);
            default -> {
                sender.sendMessage("Lệnh con không hợp lệ: " + sub);
                yield true;
            }
        };
    }

    private boolean handleValidate(CommandSender sender) {
        if (!checkPerm(sender, "mythicassets.validate")) {
            return true;
        }
        sender.sendMessage("Đang kiểm tra packs...");
        long gen = plugin.getLifecycleEpoch();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            ValidationResult result = plugin.createBuilder().validate(plugin.getPacksDir(), plugin.getImportsDir());
            if (!plugin.isEpochActive(gen)) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (result.isValid()) {
                    sender.sendMessage("[MythicAssets] Hợp lệ — 0 lỗi (" + result.warnings().size() + " cảnh báo).");
                } else {
                    sender.sendMessage("[MythicAssets] Phát hiện " + result.errors().size() + " lỗi:\n" + result.formatReport());
                }
            });
        });
        return true;
    }

    private boolean handleConflicts(CommandSender sender) {
        if (!checkPerm(sender, "mythicassets.validate")) {
            return true;
        }
        sender.sendMessage("[MythicAssets] Đang quét xung đột pack...");
        long gen = plugin.getLifecycleEpoch();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            ValidationResult result = plugin.createBuilder().validate(plugin.getPacksDir(), plugin.getImportsDir());
            if (!plugin.isEpochActive(gen)) {
                return;
            }
            PackConflictScanner.ConflictReport report = PackConflictScanner.categorize(result);
            String summary = report.formatSummary();
            Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(summary));
        });
        return true;
    }

    private boolean handleBuild(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.build")) {
            return true;
        }
        boolean clean = false;
        for (int i = 1; i < args.length; i++) {
            if ("--clean".equalsIgnoreCase(args[i])) {
                clean = true;
            }
        }
        BuildStore store = plugin.getBuildStore();
        if (!store.tryLockBuild()) {
            sender.sendMessage("[MythicAssets] Đang có một tiến trình build khác chạy. Vui lòng đợi.");
            return true;
        }
        String buildId = store.nextBuildId();
        boolean useCache = !clean && plugin.isBuildCacheEnabled() && plugin.getPackBuildCache() != null;
        sender.sendMessage("[MythicAssets] Bắt đầu build " + buildId + (useCache ? " (cache)..." : " (clean)..."));
        long gen = plugin.getLifecycleEpoch();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                DeterministicPackBuilder builder = plugin.createBuilder();
                DeterministicPackBuilder.BuildResult result = useCache
                    ? builder.build(plugin.getPacksDir(), plugin.getImportsDir(), buildId, plugin.getPackBuildCache())
                    : builder.build(plugin.getPacksDir(), plugin.getImportsDir(), buildId);
                if (!plugin.isEpochActive(gen)) {
                    return;
                }
                if (!result.success()) {
                    String report = result.validation().formatReport();
                    Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(
                        "[MythicAssets] Build bị hủy. Phiên bản đang chạy được giữ nguyên.\n" + report
                    ));
                    return;
                }
                BuildStore.StoredBuild saved = store.saveStaged(buildId, result);
                if (!plugin.isEpochActive(gen)) {
                    return;
                }
                Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(
                    "[MythicAssets] Build thành công: " + saved.buildId()
                        + " (" + saved.manifest().entryCount() + " file, "
                        + saved.manifest().zipSizeBytes() + " bytes, SHA-256: "
                        + saved.manifest().zipSha256().substring(0, 12) + "...). "
                        + "Dùng /ma apply " + saved.buildId() + " để kích hoạt."
                ));
            } catch (Exception ex) {
                if (plugin.isEpochActive(gen)) {
                    Bukkit.getScheduler().runTask(plugin, () ->
                        sender.sendMessage("[MythicAssets] Build thất bại: " + ex.getMessage())
                    );
                }
            } finally {
                store.unlockBuild();
            }
        });
        return true;
    }

    private boolean handleDiff(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Cú pháp: /ma diff <buildB> hoặc /ma diff <buildA> <buildB>");
            return true;
        }
        BuildStore store = plugin.getBuildStore();
        String expectedActiveId = plugin.activeBuildId().orElse(null);
        boolean explicitPair = args.length >= 3;
        String argA = explicitPair ? args[1] : expectedActiveId;
        String argB = explicitPair ? args[2] : args[1];
        long gen = plugin.getLifecycleEpoch();
        sender.sendMessage("[MythicAssets] Đang tính diff...");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                BuildStore.StoredBuild from;
                if (explicitPair) {
                    from = store.loadBuild(argA).orElseThrow(() ->
                        new IllegalArgumentException("Không tìm thấy hoặc build bị hỏng: " + argA));
                } else {
                    from = argA == null ? null : store.loadBuild(argA).orElse(null);
                }
                BuildStore.StoredBuild to = store.loadBuild(argB).orElseThrow(() ->
                    new IllegalArgumentException("Không tìm thấy hoặc build bị hỏng: " + argB));
                String summary = BuildDiffCalculator.diff(from, to).formatSummary();
                if (!plugin.isEpochActive(gen)) {
                    return;
                }
                Bukkit.getScheduler().runTask(plugin, () -> {
                    String currentActiveId = plugin.activeBuildId().orElse(null);
                    String driftNote = (!explicitPair && !java.util.Objects.equals(expectedActiveId, currentActiveId))
                        ? "\n[Lưu ý] Build đang hoạt động đã thay đổi trong khi tính diff ("
                            + expectedActiveId + " -> " + currentActiveId + ")."
                        : "";
                    sender.sendMessage(summary + driftNote);
                });
            } catch (Exception ex) {
                if (plugin.isEpochActive(gen)) {
                    Bukkit.getScheduler().runTask(plugin, () ->
                        sender.sendMessage("[MythicAssets] Không thể tính diff: " + ex.getMessage()));
                }
            }
        });
        return true;
    }

    private boolean handleApply(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Cú pháp: /ma apply <buildId> [--preview]");
            return true;
        }
        String buildId = args[1];
        boolean preview = false;
        for (int i = 2; i < args.length; i++) {
            if ("--preview".equalsIgnoreCase(args[i])) {
                preview = true;
            }
        }
        BuildStore store = plugin.getBuildStore();
        if (preview) {
            String expectedActiveId = plugin.activeBuildId().orElse(null);
            long gen = plugin.getLifecycleEpoch();
            sender.sendMessage("[MythicAssets] Đang tạo preview cho " + buildId + "...");
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    BuildStore.StoredBuild active = expectedActiveId == null
                        ? null : store.loadBuild(expectedActiveId).orElse(null);
                    BuildStore.StoredBuild candidate = store.loadBuild(buildId).orElseThrow(() ->
                        new IllegalArgumentException("Không tìm thấy hoặc build bị hỏng: " + buildId));
                    String summary = BuildDiffCalculator.diff(active, candidate).formatSummary();
                    if (!plugin.isEpochActive(gen)) {
                        return;
                    }
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        String currentActiveId = plugin.activeBuildId().orElse(null);
                        String driftNote = !java.util.Objects.equals(expectedActiveId, currentActiveId)
                            ? "\n[Cảnh báo] Build đang chạy đã đổi (" + expectedActiveId + " -> " + currentActiveId
                                + "). Chạy lại --preview trước khi apply."
                            : "";
                        sender.sendMessage("[MythicAssets] Preview (chưa kích hoạt):\n" + summary + driftNote);
                    });
                } catch (Exception ex) {
                    if (plugin.isEpochActive(gen)) {
                        Bukkit.getScheduler().runTask(plugin, () ->
                            sender.sendMessage("[MythicAssets] Không thể preview build: " + ex.getMessage()));
                    }
                }
            });
            return true;
        }
        try {
            BuildStore.StoredBuild applied = store.apply(buildId);
            plugin.activateBuildOnMainThread(applied);
            sender.sendMessage("[MythicAssets] Đã kích hoạt build " + applied.buildId()
                + " (items=" + applied.snapshot().items().size()
                + ", fonts=" + applied.snapshot().fontImages().size()
                + ", recipes=" + applied.snapshot().recipes().size() + ").");
        } catch (Exception ex) {
            sender.sendMessage("[MythicAssets] Không thể áp dụng build: " + ex.getMessage());
        }
        return true;
    }

    private boolean handleRollback(CommandSender sender) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        try {
            Optional<BuildStore.StoredBuild> prev = plugin.getBuildStore().rollback();
            if (prev.isEmpty()) {
                sender.sendMessage("[MythicAssets] Không có build hợp lệ nào trước đó để rollback.");
                return true;
            }
            plugin.activateBuildOnMainThread(prev.get());
            sender.sendMessage("[MythicAssets] Đã rollback về build " + prev.get().buildId() + ".");
        } catch (Exception ex) {
            sender.sendMessage("[MythicAssets] Rollback thất bại: " + ex.getMessage());
        }
        return true;
    }

    private boolean handleGive(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.give")) {
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage("Cú pháp: /ma give <player> <id> [amount]");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("[MythicAssets] Không tìm thấy người chơi online: " + args[1]);
            return true;
        }
        AssetId id;
        try {
            id = AssetId.parse(args[2]);
        } catch (IllegalArgumentException ex) {
            sender.sendMessage("[MythicAssets] ID không hợp lệ: " + args[2]);
            return true;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (NumberFormatException ex) {
                sender.sendMessage("[MythicAssets] Số lượng không hợp lệ: " + args[3]);
                return true;
            }
        }
        PaperItemFactory.GiveResult res = plugin.getItemFactory().giveItemSafely(
            target, plugin.getActiveSnapshot(), plugin.getEmojiReplacer(), id, amount
        );
        sender.sendMessage("[MythicAssets] " + res.message());
        return true;
    }

    private boolean handleReload(CommandSender sender) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        try {
            String summary = plugin.reloadPluginConfig();
            sender.sendMessage("[MythicAssets] Đã nạp lại cấu hình (" + summary + ").");
        } catch (Exception ex) {
            sender.sendMessage("[MythicAssets] Nạp lại thất bại: " + ex.getMessage());
        }
        return true;
    }

    private boolean handleList(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.inspect")) {
            return true;
        }
        String category = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "items";
        AssetRegistrySnapshot snap = plugin.getActiveSnapshot();
        List<String> entries = switch (category) {
            case "items" -> new ArrayList<>(snap.items().keySet());
            case "blocks" -> new ArrayList<>(snap.blocks().keySet());
            case "furniture" -> new ArrayList<>(snap.furniture().keySet());
            case "fonts" -> new ArrayList<>(snap.fontImages().keySet());
            case "ttf_fonts" -> new ArrayList<>(snap.ttfFonts().keySet());
            case "crops" -> new ArrayList<>(snap.crops().keySet());
            case "worldgen" -> new ArrayList<>(snap.worldgen().keySet());
            case "huds" -> new ArrayList<>(snap.huds().keySet());
            case "effects" -> new ArrayList<>(snap.effects().keySet());
            case "bosses" -> new ArrayList<>(snap.bosses().keySet());
            case "emotes" -> new ArrayList<>(snap.emotes().keySet());
            case "cosmetics" -> new ArrayList<>(snap.cosmetics().keySet());
            case "pets" -> new ArrayList<>(snap.pets().keySet());
            case "mounts" -> new ArrayList<>(snap.mounts().keySet());
            case "models" -> new ArrayList<>(snap.models().keySet());
            case "entities" -> new ArrayList<>(snap.entities().keySet());
            case "sounds" -> new ArrayList<>(snap.sounds().keySet());
            case "recipes" -> new ArrayList<>(snap.recipes().keySet());
            case "loots" -> new ArrayList<>(snap.loots().keySet());
            case "builds" -> plugin.getBuildStore().listBuildIds();
            default -> null;
        };
        if (entries == null) {
            sender.sendMessage("Cú pháp: /ma list <" + String.join("|", LIST_CATEGORIES) + ">");
            return true;
        }
        if (entries.isEmpty()) {
            sender.sendMessage("[MythicAssets] " + category + ": (trống)");
            return true;
        }
        int limit = Math.min(30, entries.size());
        String body = String.join(", ", entries.subList(0, limit));
        String suffix = entries.size() > limit ? " ... (+" + (entries.size() - limit) + ")" : "";
        sender.sendMessage("[MythicAssets] " + category + " (" + entries.size() + "): " + body + suffix);
        return true;
    }

    private boolean handleInspect(CommandSender sender) {
        if (!checkPerm(sender, "mythicassets.inspect")) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        Optional<AssetId> idOpt = plugin.getItemFactory().identify(hand);
        if (idOpt.isPresent()) {
            AssetId id = idOpt.get();
            ItemMeta meta = hand.getItemMeta();
            String modelStr = (meta != null && meta.hasItemModel() && meta.getItemModel() != null)
                ? meta.getItemModel().asString() : "none";
            String durStr = (meta instanceof Damageable dmg && dmg.hasMaxDamage())
                ? (dmg.getMaxDamage() - dmg.getDamage()) + "/" + dmg.getMaxDamage() : "vanilla";
            ItemDefinition activeDef = plugin.getActiveSnapshot().findItem(id);
            sender.sendMessage("[MythicAssets] Item ID=" + id.asString()
                + " | model=" + modelStr
                + " | dur=" + durStr
                + " | registry=" + (activeDef != null ? "active" : "missing")
                + " | build=" + plugin.activeBuildId().orElse("none"));
            return true;
        }

        // Ray-trace furniture entity or custom block when main hand is not a MythicAssets item
        org.bukkit.entity.Entity targetEntity = player.getTargetEntity(5);
        if (targetEntity != null && plugin.getFurnitureManager() != null) {
            Optional<AssetId> furnOpt = plugin.getFurnitureManager().getFurnitureId(targetEntity);
            if (furnOpt.isPresent()) {
                sender.sendMessage("[MythicAssets] Furniture ID=" + furnOpt.get().asString()
                    + " | build=" + plugin.activeBuildId().orElse("none"));
                return true;
            }
        }
        org.bukkit.block.Block targetBlock = player.getTargetBlockExact(5);
        if (targetBlock != null && plugin.getCustomBlockManager() != null) {
            Optional<AssetId> blkOpt = plugin.getCustomBlockManager().getCustomBlockId(targetBlock);
            if (blkOpt.isPresent()) {
                sender.sendMessage("[MythicAssets] Block ID=" + blkOpt.get().asString()
                    + " | base=" + targetBlock.getType()
                    + " | build=" + plugin.activeBuildId().orElse("none"));
                return true;
            }
        }

        sender.sendMessage("[MythicAssets] Vật phẩm trên tay không phải item MythicAssets (" + hand.getType() + ").");
        return true;
    }

    private boolean handleRename(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.rename")) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Cú pháp: /ma rename <tên mới>");
            return true;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        String newName = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        boolean ok = plugin.getItemFactory().renameItem(hand, newName, plugin.getEmojiReplacer());
        sender.sendMessage(ok
            ? "[MythicAssets] Đã đổi tên vật phẩm trên tay."
            : "[MythicAssets] Vui lòng cầm một vật phẩm hợp lệ trên tay.");
        return true;
    }

    private boolean handleItem(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        if (args.length < 3 || !"auto-update".equalsIgnoreCase(args[1])) {
            sender.sendMessage("Cú pháp: /ma item auto-update <true|false>");
            return true;
        }
        String raw = args[2].toLowerCase(Locale.ROOT);
        if (!"true".equals(raw) && !"false".equals(raw)) {
            sender.sendMessage("Giá trị không hợp lệ: " + args[2] + " (dùng true hoặc false)");
            return true;
        }
        boolean enabled = Boolean.parseBoolean(raw);
        ItemStack hand = player.getInventory().getItemInMainHand();
        boolean ok = plugin.getItemFactory().setItemAutoUpdateOverride(hand, enabled);
        sender.sendMessage(ok
            ? "[MythicAssets] Đã đặt auto-update=" + enabled + " cho vật phẩm trên tay."
            : "[MythicAssets] Vui lòng cầm một item MythicAssets hợp lệ trên tay.");
        return true;
    }

    private boolean handleFurniture(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.inspect")) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        if (args.length < 2 || !"hitbox".equalsIgnoreCase(args[1])) {
            sender.sendMessage("Cú pháp: /ma furniture hitbox [radius]");
            return true;
        }
        double radius = args.length >= 3 ? Math.max(1.0, Math.min(64.0, parseFloat(args[2], 10.0f))) : 10.0;
        List<String> lines = plugin.getFurnitureManager().inspectNearbyHitboxes(player, radius);
        if (lines.isEmpty()) {
            sender.sendMessage("[MythicAssets] Không tìm thấy hitbox nội thất nào trong bán kính " + radius + " block.");
            return true;
        }
        sender.sendMessage("[MythicAssets] Furniture hitboxes (" + lines.size() + "):\n  " + String.join("\n  ", lines));
        return true;
    }

    private boolean handleGui(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.gui")) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        String nsFilter = args.length >= 2 ? args[1] : null;
        plugin.getBrowserGui().openBrowser(player, nsFilter, 0);
        return true;
    }

    private boolean handleEmoji(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.emoji")) {
            return true;
        }
        String filter = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        Map<String, String> glyphs = plugin.getActiveSnapshot().fontGlyphs();
        if (glyphs.isEmpty()) {
            sender.sendMessage("[MythicAssets] Chưa có font image / emoji nào được nạp.");
            return true;
        }
        int shown = 0;
        for (Map.Entry<String, String> e : glyphs.entrySet()) {
            if (!filter.isEmpty() && !e.getKey().toLowerCase(Locale.ROOT).contains(filter)) {
                continue;
            }
            sender.sendMessage(TextFormatter.format(":" + e.getKey() + ": -> " + e.getValue(), null));
            shown++;
            if (shown >= 25) {
                sender.sendMessage("... (hiển thị 25/" + glyphs.size() + ")");
                break;
            }
        }
        return true;
    }

    private boolean handleHud(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.hud")) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            Map<String, HudDefinition> huds = plugin.getActiveSnapshot().huds();
            sender.sendMessage("[MythicAssets] HUDs (" + huds.size() + "): " + String.join(", ", huds.keySet()));
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage("Cú pháp: /ma hud <list|show|hide> [id]");
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        String hudId = args[2];
        if (!plugin.getActiveSnapshot().huds().containsKey(hudId)) {
            sender.sendMessage("[MythicAssets] Không tìm thấy HUD: " + hudId);
            return true;
        }
        if ("show".equals(action)) {
            plugin.getHudManager().showHud(player, hudId);
            sender.sendMessage("[MythicAssets] Đã bật HUD " + hudId);
        } else if ("hide".equals(action)) {
            plugin.getHudManager().hideHud(player, hudId);
            sender.sendMessage("[MythicAssets] Đã tắt HUD " + hudId);
        }
        return true;
    }

    private boolean handleEffect(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.effect")) {
            return true;
        }
        var effectManager = plugin.getEffectManager();
        var effects = plugin.getActiveSnapshot().effects();
        if (args.length < 2 || "list".equalsIgnoreCase(args[1])) {
            sender.sendMessage("[MythicAssets] Effects (" + effects.size() + "): "
                + (effects.isEmpty() ? "(trống)" : String.join(", ", effects.keySet())));
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        if (effectManager == null) {
            sender.sendMessage("[MythicAssets] EffectManager chưa sẵn sàng.");
            return true;
        }
        switch (action) {
            case "quality" -> {
                if (args.length < 3) {
                    sender.sendMessage("[MythicAssets] Chất lượng hiệu ứng hiện tại: "
                        + effectManager.getQuality(player.getUniqueId()) + " | Cú pháp: /ma effect quality <normal|reduced>");
                    return true;
                }
                String modeRaw = args[2].trim().toUpperCase(Locale.ROOT);
                dev.mythicassets.paper.effect.EffectManager.QualityMode mode;
                try {
                    mode = dev.mythicassets.paper.effect.EffectManager.QualityMode.valueOf(modeRaw);
                } catch (IllegalArgumentException ex) {
                    sender.sendMessage("[MythicAssets] Chế độ không hợp lệ: " + args[2] + " (dùng normal hoặc reduced).");
                    return true;
                }
                effectManager.setQuality(player.getUniqueId(), mode);
                sender.sendMessage("[MythicAssets] Đã đặt chế độ hiệu ứng: " + mode + ".");
            }
            case "stop" -> {
                effectManager.cancelEffects(player.getUniqueId());
                sender.sendMessage("[MythicAssets] Đã dừng mọi hiệu ứng đang chạy của bạn.");
            }
            case "preview" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma effect preview <id> [normal|reduced]");
                    return true;
                }
                String effId = args[2].trim().toLowerCase(Locale.ROOT);
                var def = effects.get(effId);
                if (def == null) {
                    sender.sendMessage("[MythicAssets] Không tìm thấy effect: " + effId);
                    return true;
                }
                boolean forceReduced = args.length >= 4 && "reduced".equalsIgnoreCase(args[3]);
                effectManager.playEffect(player, player.getLocation(), player.getLocation().getDirection(), def, forceReduced);
                sender.sendMessage("[MythicAssets] Đang xem thử effect " + effId
                    + (forceReduced ? " (REDUCED)" : "") + ".");
            }
            case "compare" -> {
                if (args.length < 4) {
                    sender.sendMessage("Cú pháp: /ma effect compare <idA> <idB>");
                    return true;
                }
                var a = effects.get(args[2].trim().toLowerCase(Locale.ROOT));
                var b = effects.get(args[3].trim().toLowerCase(Locale.ROOT));
                if (a == null || b == null) {
                    sender.sendMessage("[MythicAssets] Không tìm thấy một trong hai effect cần so sánh.");
                    return true;
                }
                int pts = effectManager.compareEffects(player, a, b);
                sender.sendMessage("[MythicAssets] Đang so sánh " + a.id() + " (trái) vs " + b.id() + " (phải) (" + pts + " hạt).");
            }
            case "pause" -> sender.sendMessage("[MythicAssets] "
                + (effectManager.pausePreview(player.getUniqueId()) ? "Đã tạm dừng preview hiệu ứng." : "Không có preview đang chạy."));
            case "replay" -> sender.sendMessage("[MythicAssets] "
                + (effectManager.replayLastPreview(player) ? "Đang phát lại hiệu ứng gần nhất." : "Chưa có hiệu ứng gần nhất để phát lại."));
            case "noshake" -> {
                boolean disable = args.length >= 3 && Boolean.parseBoolean(args[2]);
                effectManager.setShakeDisabled(player.getUniqueId(), disable);
                sender.sendMessage("[MythicAssets] Tắt rung hình hiệu ứng: " + disable);
            }
            default -> sender.sendMessage("Cú pháp: /ma effect <list|preview|compare|pause|replay|quality|noshake|stop>");
        }
        return true;
    }

    private boolean handleBoss(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.boss")) {
            return true;
        }
        var mgr = plugin.getBossEncounterManager();
        var bosses = plugin.getActiveSnapshot().bosses();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "list" -> sender.sendMessage("[MythicAssets] Bosses (" + bosses.size() + "): "
                + (bosses.isEmpty() ? "(trống)" : String.join(", ", bosses.keySet())));
            case "status" -> sender.sendMessage(mgr.formatStatusReport());
            case "rewards" -> sender.sendMessage(mgr.formatRewardsReport(args.length >= 3 ? args[2] : null));
            case "cancel" -> {
                if (args.length < 3 || "all".equalsIgnoreCase(args[2])) {
                    mgr.cancelAll();
                    sender.sendMessage("[MythicAssets] Đã hủy mọi trận boss đang hoạt động.");
                } else {
                    boolean ok = mgr.cancelEncounter(args[2], "Admin hủy lệnh");
                    sender.sendMessage("[MythicAssets] " + (ok ? "Đã hủy trận tại " : "Không tìm thấy trận tại ") + args[2]);
                }
            }
            case "check" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma boss check <bossId>");
                    return true;
                }
                var def = bosses.get(args[2].toLowerCase(Locale.ROOT));
                var r = mgr.checkReadiness(def);
                sender.sendMessage("[MythicAssets] Boss " + args[2] + " [" + r.status() + "]: " + r.reason());
            }
            case "preview" -> {
                if (!(sender instanceof Player p) || args.length < 4) {
                    sender.sendMessage("Cú pháp (trong game): /ma boss preview <bossId> <attackId> [reduced]");
                    return true;
                }
                var def = bosses.get(args[2].toLowerCase(Locale.ROOT));
                boolean reduced = args.length >= 5 && "reduced".equalsIgnoreCase(args[4]);
                mgr.previewTelegraph(p, def, args[3], reduced);
            }
            default -> sender.sendMessage("Cú pháp: /ma boss <list|check|preview|status|rewards|cancel>");
        }
        return true;
    }

    private boolean handleEmote(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.emote")) {
            return true;
        }
        var mgr = plugin.getWardrobeManager();
        var emotes = plugin.getActiveSnapshot().emotes();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if ("list".equals(action)) {
            sender.sendMessage("[MythicAssets] Emotes (" + emotes.size() + "): "
                + (emotes.isEmpty() ? "(trống)" : String.join(", ", emotes.keySet())));
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        switch (action) {
            case "stop" -> sender.sendMessage("[MythicAssets] "
                + (mgr.stopEmote(p, "lệnh dừng") ? "Đã dừng emote." : "Bạn không có emote đang chạy."));
            case "hide-others" -> {
                boolean hide = args.length >= 3 && Boolean.parseBoolean(args[2]);
                mgr.setHideOtherEmotes(p.getUniqueId(), hide);
                sender.sendMessage("[MythicAssets] Ẩn emote người khác: " + hide);
            }
            case "play", "preview" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma emote " + action + " <emoteId>");
                    return true;
                }
                var res = mgr.playEmote(p, AssetId.parse(args[2].toLowerCase(Locale.ROOT)), "preview".equals(action));
                sender.sendMessage("[MythicAssets] " + res.message());
            }
            case "invite" -> {
                if (args.length < 4) {
                    sender.sendMessage("Cú pháp: /ma emote invite <player> <emoteId>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    sender.sendMessage("[MythicAssets] Không tìm thấy người chơi: " + args[2]);
                    return true;
                }
                var res = mgr.invitePartnerEmote(p, target, AssetId.parse(args[3].toLowerCase(Locale.ROOT)));
                sender.sendMessage("[MythicAssets] " + res.message());
            }
            case "accept" -> sender.sendMessage("[MythicAssets] " + mgr.acceptPartnerEmote(p).message());
            case "decline" -> sender.sendMessage("[MythicAssets] " + mgr.declinePartnerEmote(p).message());
            case "favorite" -> {
                if (args.length < 3) {
                    sender.sendMessage("[MythicAssets] Emote yêu thích: " + mgr.getStore().getProfile(p.getUniqueId()).favoriteEmotes());
                    return true;
                }
                if (plugin.isDataWriteLocked() || mgr.getStore().isWriteLocked()) {
                    sender.sendMessage("[MythicAssets] " + msg("compat.write_locked", mgr.getStore().getWriteLockReason()));
                    return true;
                }
                String emId = args[2].toLowerCase(Locale.ROOT);
                boolean added = mgr.getStore().addFavoriteEmote(p.getUniqueId(), emId);
                if (added) {
                    try { mgr.getStore().save(); } catch (Exception ignored) {}
                }
                sender.sendMessage("[MythicAssets] " + (added ? "Đã thêm vào ô yêu thích: " : "Đã có hoặc đầy ô yêu thích (6): ") + emId);
            }
            case "group" -> {
                String gop = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "";
                switch (gop) {
                    case "create" -> sender.sendMessage("[MythicAssets] " + (args.length >= 4
                        ? mgr.createGroupPose(p, AssetId.parse(args[3].toLowerCase(Locale.ROOT))).message()
                        : "Cú pháp: /ma emote group create <emoteId>"));
                    case "join" -> {
                        Player host = args.length >= 4 ? Bukkit.getPlayerExact(args[3]) : null;
                        sender.sendMessage("[MythicAssets] " + (host != null
                            ? mgr.joinGroupPose(p, host).message() : "Cú pháp: /ma emote group join <hostPlayer>"));
                    }
                    case "leave" -> sender.sendMessage("[MythicAssets] "
                        + (mgr.leaveGroupPose(p, "rời nhóm") ? "Đã rời tư thế nhóm." : "Bạn không ở trong tư thế nhóm nào."));
                    default -> sender.sendMessage("Cú pháp: /ma emote group <create|join|leave>");
                }
            }
            default -> sender.sendMessage("Cú pháp: /ma emote <list|play|preview|stop|hide-others|invite|accept|decline|favorite|group>");
        }
        return true;
    }

    private boolean handleWardrobe(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.wardrobe")) {
            return true;
        }
        var mgr = plugin.getWardrobeManager();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if ("audit".equals(action)) {
            if (!checkPerm(sender, "mythicassets.admin")) return true;
            sender.sendMessage(mgr.formatUpgradeAudit());
            return true;
        }
        if ("remap".equals(action)) {
            if (!checkPerm(sender, "mythicassets.admin")) return true;
            if (args.length < 5) {
                sender.sendMessage("Cú pháp: /ma wardrobe remap <emote|cosmetic> <oldId> <newId>");
                return true;
            }
            sender.sendMessage(mgr.remapWardrobeId("emote".equalsIgnoreCase(args[2]), args[3], args[4]));
            return true;
        }
        if ("unlock".equals(action)) {
            if (!checkPerm(sender, "mythicassets.admin")) return true;
            if (args.length < 5) {
                sender.sendMessage("Cú pháp: /ma wardrobe unlock <player> <emote|cosmetic> <id>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                sender.sendMessage("[MythicAssets] Không tìm thấy người chơi: " + args[2]);
                return true;
            }
            boolean ok = "emote".equalsIgnoreCase(args[3])
                ? mgr.unlockEmote(target.getUniqueId(), args[4], "admin:" + sender.getName())
                : mgr.unlockCosmetic(target.getUniqueId(), args[4], "admin:" + sender.getName());
            sender.sendMessage("[MythicAssets] " + (ok ? "Đã mở khóa " : "Người chơi đã sở hữu ") + args[4]);
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        switch (action) {
            case "list" -> sender.sendMessage(mgr.formatWardrobeSummary(p));
            case "gui" -> mgr.openWardrobeGui(p);
            case "loadout" -> {
                String op = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "";
                String name = args.length >= 4 ? args[3] : "";
                var res = switch (op) {
                    case "save" -> mgr.saveLoadout(p, name, args.length >= 5 ? args[4] : "default");
                    case "apply" -> mgr.applyLoadout(p, name);
                    case "delete" -> mgr.deleteLoadout(p, name);
                    default -> new dev.mythicassets.paper.wardrobe.WardrobeManager.ActionResult(
                        false, "Cú pháp: /ma wardrobe loadout <save|apply|delete> <name> [context]");
                };
                sender.sendMessage("[MythicAssets] " + res.message());
            }
            case "equip" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma wardrobe equip <cosmeticId>");
                    return true;
                }
                var res = mgr.equipCosmetic(p, AssetId.parse(args[2].toLowerCase(Locale.ROOT)));
                sender.sendMessage("[MythicAssets] " + res.message());
            }
            case "unequip" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma wardrobe unequip <slot>");
                    return true;
                }
                var slot = dev.mythicassets.core.model.CosmeticDefinition.CosmeticSlot.valueOf(args[2].toUpperCase(Locale.ROOT));
                var res = mgr.unequipSlot(p, slot);
                sender.sendMessage("[MythicAssets] " + res.message());
            }
            case "filter" -> {
                String cat = args.length >= 3 ? args[2] : null;
                dev.mythicassets.core.model.CosmeticDefinition.CosmeticSlot slot = null;
                if (args.length >= 4) {
                    try { slot = dev.mythicassets.core.model.CosmeticDefinition.CosmeticSlot.valueOf(args[3].toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ignored) {}
                }
                var matches = mgr.getStore().filterCosmetics(
                    plugin.getActiveSnapshot(), p.getUniqueId(), cat, slot, null, System.currentTimeMillis()
                );
                sender.sendMessage("[MythicAssets] Lọc cosmetic (" + matches.size() + "): "
                    + matches.stream().map(c -> c.id().asString()).toList());
            }
            case "conflict" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma wardrobe conflict <cosmeticId>");
                    return true;
                }
                var warn = mgr.previewArmorConflict(p, AssetId.parse(args[2].toLowerCase(Locale.ROOT)));
                sender.sendMessage("[MythicAssets] " + warn.orElse("Không có xung đột với giáp đang mặc."));
            }
            case "transfer" -> {
                if (args.length < 4) {
                    sender.sendMessage("Cú pháp: /ma wardrobe transfer <player> <cosmeticId>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    sender.sendMessage("[MythicAssets] Không tìm thấy người chơi: " + args[2]);
                    return true;
                }
                sender.sendMessage("[MythicAssets] " + mgr.transferCosmetic(p, target, AssetId.parse(args[3].toLowerCase(Locale.ROOT))).message());
            }
            default -> sender.sendMessage("Cú pháp: /ma wardrobe <list|gui|equip|unequip|loadout|filter|conflict|transfer|unlock|audit|remap>");
        }
        return true;
    }

    private boolean handlePet(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.pet")) return true;
        var mgr = plugin.getPetManager();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if ("unlock".equals(action)) {
            if (!checkPerm(sender, "mythicassets.admin")) return true;
            if (args.length < 4) {
                sender.sendMessage("Cú pháp: /ma pet unlock <player> <petId>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                sender.sendMessage("[MythicAssets] Không tìm thấy người chơi: " + args[2]);
                return true;
            }
            sender.sendMessage("[MythicAssets] " + (mgr.unlockPet(target.getUniqueId(), args[3])
                ? "Đã mở khóa pet " : "Người chơi đã sở hữu pet ") + args[3]);
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        switch (action) {
            case "list" -> sender.sendMessage(mgr.formatPetStatus(p));
            case "recall" -> sender.sendMessage("[MythicAssets] " + (mgr.recall(p, true) ? "Đã thu hồi pet." : "Bạn không có pet đang gọi."));
            case "summon" -> sender.sendMessage("[MythicAssets] " + (args.length >= 3
                ? mgr.summon(p, AssetId.parse(args[2].toLowerCase(Locale.ROOT))).message() : "Cú pháp: /ma pet summon <petId>"));
            case "mode" -> sender.sendMessage("[MythicAssets] " + (args.length >= 3
                ? mgr.setMode(p, dev.mythicassets.core.companion.PetCollectionStore.PetMode.valueOf(args[2].toUpperCase(Locale.ROOT))).message()
                : "Cú pháp: /ma pet mode <FOLLOW|WAIT|SHOULDER|SLEEP>"));
            case "interact" -> sender.sendMessage("[MythicAssets] " + mgr.interactPet(p).message());
            case "journal" -> sender.sendMessage(mgr.formatCompanionJournal(p));
            case "hideothers" -> {
                boolean hide = args.length >= 3 && Boolean.parseBoolean(args[2]);
                sender.sendMessage("[MythicAssets] " + mgr.setHideOtherPets(p, hide).message());
            }
            case "waypoint" -> {
                String lbl = args.length >= 3 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "Điểm đánh dấu";
                sender.sendMessage("[MythicAssets] " + mgr.pingWaypoint(p, p.getLocation(), lbl).message());
            }
            case "rename" -> sender.sendMessage("[MythicAssets] " + (args.length >= 4
                ? mgr.renamePet(p, args[2], String.join(" ", Arrays.copyOfRange(args, 3, args.length))).message()
                : "Cú pháp: /ma pet rename <petId> <name>"));
            case "variant" -> sender.sendMessage("[MythicAssets] " + (args.length >= 4
                ? mgr.changeVariant(p, args[2], args[3]).message() : "Cú pháp: /ma pet variant <petId> <variant>"));
            default -> sender.sendMessage("Cú pháp: /ma pet <list|summon|recall|mode|interact|journal|hideothers|waypoint|rename|variant|unlock>");
        }
        return true;
    }

    private boolean handleMount(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.mount")) return true;
        var mgr = plugin.getMountManager();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if ("unlock".equals(action)) {
            if (!checkPerm(sender, "mythicassets.admin")) return true;
            if (args.length < 4) {
                sender.sendMessage("Cú pháp: /ma mount unlock <player> <mountId>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                sender.sendMessage("[MythicAssets] Không tìm thấy người chơi: " + args[2]);
                return true;
            }
            sender.sendMessage("[MythicAssets] " + (mgr.unlockMount(target.getUniqueId(), args[3])
                ? "Đã mở khóa mount " : "Người chơi đã sở hữu mount ") + args[3]);
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Lệnh này chỉ dùng trong game.");
            return true;
        }
        switch (action) {
            case "list" -> sender.sendMessage("[MythicAssets] Mounts (" + plugin.getActiveSnapshot().mounts().size() + "): "
                + plugin.getActiveSnapshot().mounts().keySet());
            case "summon" -> sender.sendMessage("[MythicAssets] " + (args.length >= 3
                ? mgr.summon(p, AssetId.parse(args[2].toLowerCase(Locale.ROOT))).message() : "Cú pháp: /ma mount summon <mountId>"));
            case "dismount" -> sender.sendMessage("[MythicAssets] " + (mgr.dismount(p, "lệnh xuống thú") ? "Đã xuống thú." : "Bạn không đang cưỡi thú."));
            case "invite" -> {
                Player guest = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : null;
                sender.sendMessage("[MythicAssets] " + (guest != null
                    ? mgr.invitePassenger(p, guest).message() : "Cú pháp: /ma mount invite <player>"));
            }
            case "accept" -> sender.sendMessage("[MythicAssets] " + mgr.acceptPassengerInvite(p).message());
            case "decline" -> sender.sendMessage("[MythicAssets] " + mgr.declinePassengerInvite(p).message());
            case "leave" -> sender.sendMessage("[MythicAssets] "
                + (mgr.dismountPassenger(p, "tự rời ghế phụ") ? "Đã rời ghế phụ." : "Bạn không ngồi trên ghế phụ."));
            default -> sender.sendMessage("Cú pháp: /ma mount <list|summon|dismount|invite|accept|decline|leave|unlock>");
        }
        return true;
    }

    private boolean handleAuthor(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) return true;
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if ("scaffold".equals(action)) {
            if (args.length < 4) {
                sender.sendMessage("Cú pháp: /ma author scaffold <name> <EFFECT|BOSS|WARDROBE|COMPANION>");
                return true;
            }
            var type = dev.mythicassets.core.author.PackScaffolder.TemplateType.valueOf(args[3].toUpperCase(Locale.ROOT));
            var res = dev.mythicassets.core.author.PackScaffolder.scaffold(plugin.getPacksDir(), args[2], type);
            sender.sendMessage("[MythicAssets] " + res.message());
            return true;
        }
        if ("review".equals(action)) {
            if (args.length < 3) {
                sender.sendMessage("Cú pháp: /ma author review <toBuildId> [fromBuildId]");
                return true;
            }
            String toId = args[2];
            String fromId = args.length >= 4 ? args[3] : plugin.activeBuildId().orElse(null);
            long gen = plugin.getLifecycleEpoch();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    var to = plugin.getBuildStore().loadBuild(toId).orElse(null);
                    var from = fromId == null ? null : plugin.getBuildStore().loadBuild(fromId).orElse(null);
                    if (to == null) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (plugin.isEpochActive(gen)) sender.sendMessage("[MythicAssets] Không tìm thấy build: " + toId);
                        });
                        return;
                    }
                    var diff = BuildDiffCalculator.diff(from, to);
                    var report = dev.mythicassets.core.author.UpgradeReadinessAnalyzer.analyze(
                        diff, to.snapshot(), plugin.getWardrobeStore(), plugin.getPetStore());
                    String text = report.formatSummary();
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (plugin.isEpochActive(gen)) sender.sendMessage(text);
                    });
                } catch (Exception ex) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (plugin.isEpochActive(gen)) sender.sendMessage("[MythicAssets] Lỗi review: " + ex.getMessage());
                    });
                }
            });
            return true;
        }
        if ("recolor".equals(action)) {
            if (args.length < 5) {
                sender.sendMessage("Cú pháp: /ma author recolor <sourcePack> <targetDraft> <ice|solar|emerald|#from=#to> [--overwrite] [--namespace <newNs>]");
                return true;
            }
            var colorMap = dev.mythicassets.core.author.ThemePaletteSwapper.parseMappingSpec(args[4]);
            if (colorMap.isEmpty()) {
                sender.sendMessage("[MythicAssets] Bảng màu không hợp lệ. Dùng ice, solar, emerald, hoặc #RRGGBB=#RRGGBB.");
                return true;
            }
            boolean overwrite = false;
            String targetNs = null;
            for (int i = 5; i < args.length; i++) {
                if ("--overwrite".equalsIgnoreCase(args[i])) {
                    overwrite = true;
                } else if ("--namespace".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                    targetNs = args[++i];
                }
            }
            var lockStore = plugin.getDraftLockStore();
            if (targetNs == null && lockStore == null) {
                sender.sendMessage("[MythicAssets] Không thể tạo bản nháp. Hãy kiểm tra draft-locks.json.");
                return true;
            }
            Path srcDir = plugin.getPacksDir().resolve(args[2]);
            Path dstRoot = (targetNs != null && !targetNs.isBlank()) ? plugin.getPacksDir() : plugin.getDraftsDir();
            Path dstDir = dstRoot.resolve(args[3]);
            var res = dev.mythicassets.core.author.ThemePaletteSwapper.recolorPack(
                srcDir, dstDir, colorMap, overwrite, targetNs
            );
            if (res.success() && targetNs == null) {
                try {
                    Path draftYaml = dstDir.resolve("pack.yml");
                    String content = java.nio.file.Files.isRegularFile(draftYaml)
                        ? java.nio.file.Files.readString(draftYaml, java.nio.charset.StandardCharsets.UTF_8) : "";
                    long curRev = lockStore.getDraft(args[3]).map(dev.mythicassets.core.author.DraftLockStore.DraftRecord::revision).orElse(0L);
                    var saved = lockStore.saveAndPersist(args[3], sender.getName(), curRev, content);
                    if (!saved.saved()) {
                        sender.sendMessage("[MythicAssets] " + saved.message());
                    }
                } catch (Exception ex) {
                    sender.sendMessage("[MythicAssets] Cảnh báo lưu draft lock: " + ex.getMessage());
                }
            }
            String hint = res.success() && targetNs == null
                ? " Dùng /ma author activate " + args[3] + " " + args[2] + " để kích hoạt."
                : "";
            sender.sendMessage("[MythicAssets] " + res.message() + hint);
            return true;
        }
        if ("activate".equals(action)) {
            if (args.length < 4) {
                sender.sendMessage("Cú pháp: /ma author activate <draftName> <targetPack> [--force]");
                return true;
            }
            boolean force = args.length >= 5 && "--force".equalsIgnoreCase(args[4]);
            Path draftDir = plugin.getDraftsDir().resolve(args[2]);
            if (!force) {
                if (plugin.getDraftLockStore() == null) {
                    sender.sendMessage("[MythicAssets] Không thể kiểm tra bản nháp. Hãy kiểm tra draft-locks.json.");
                    return true;
                }
                Path draftYaml = draftDir.resolve("pack.yml");
                if (java.nio.file.Files.isRegularFile(draftYaml)) {
                    try {
                        String disk = java.nio.file.Files.readString(draftYaml, java.nio.charset.StandardCharsets.UTF_8);
                        if (!plugin.getDraftLockStore().verifyContentSha(args[2], disk)) {
                            var rec = plugin.getDraftLockStore().getDraft(args[2]).orElse(null);
                            sender.sendMessage("[MythicAssets] " + msg("author.draft_conflict",
                                args[2], rec == null ? "?" : rec.revision(), "external-edit"));
                            return true;
                        }
                    } catch (java.io.IOException ex) {
                        sender.sendMessage("[MythicAssets] Không đọc được bản nháp: " + ex.getMessage());
                        return true;
                    }
                }
            }
            dev.mythicassets.core.author.ThemePaletteSwapper.RecolorResult res;
            synchronized (mutationLock()) {
                res = dev.mythicassets.core.author.ThemePaletteSwapper.activateDraft(
                    draftDir,
                    plugin.getPacksDir().resolve(args[3]),
                    plugin.getBackupsDir(),
                    plugin.getImportsDir()
                );
            }
            sender.sendMessage("[MythicAssets] " + res.message());
            return true;
        }
        if ("restore".equals(action)) {
            if (args.length < 4) {
                sender.sendMessage("Cú pháp: /ma author restore <backupName> <targetPack>");
                return true;
            }
            dev.mythicassets.core.author.ThemePaletteSwapper.RecolorResult res;
            synchronized (mutationLock()) {
                res = dev.mythicassets.core.author.ThemePaletteSwapper.restoreBackup(
                    plugin.getBackupsDir().resolve(args[2]),
                    plugin.getPacksDir().resolve(args[3]),
                    plugin.getImportsDir()
                );
            }
            sender.sendMessage("[MythicAssets] " + res.message());
            return true;
        }
        sender.sendMessage("Cú pháp: /ma author <scaffold|review|recolor|activate|restore>");
        return true;
    }

    private boolean handlePerf(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.perf")) {
            return true;
        }
        var tracker = plugin.getMetricsTracker();
        if (tracker == null) {
            sender.sendMessage("[MythicAssets] Telemetry chưa sẵn sàng.");
            return true;
        }
        if (args.length >= 2 && "reset".equalsIgnoreCase(args[1])) {
            tracker.reset();
            sender.sendMessage("[MythicAssets] Đã đặt lại bộ đếm hiệu năng.");
            return true;
        }
        int activeFx = plugin.getEffectManager() != null ? plugin.getEffectManager().totalActiveTaskCount() : 0;
        int activeBosses = plugin.getBossEncounterManager() != null ? plugin.getBossEncounterManager().activeEncounterCount() : 0;
        int activePets = plugin.getPetManager() != null ? plugin.getPetManager().activePetCount() : 0;
        int activeMounts = plugin.getMountManager() != null ? plugin.getMountManager().activeMountCount() : 0;
        sender.sendMessage(tracker.formatSummary(activeFx, activeBosses, activePets, activeMounts));
        return true;
    }

    private boolean handleModel(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.model")) {
            return true;
        }
        var engine = plugin.getStandaloneModelEngine();
        if (engine == null) {
            sender.sendMessage("[MythicAssets] Standalone model engine chưa sẵn sàng.");
            return true;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "list" -> {
                List<String> ids = engine.listLoadedModelIds();
                sender.sendMessage("[MythicAssets] Models (" + ids.size() + "): "
                    + (ids.isEmpty() ? "(trống)" : String.join(", ", ids))
                    + " | activeRigs=" + engine.activeRigCount());
            }
            case "inspect" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma model inspect <modelId>");
                    return true;
                }
                var opt = engine.getCompiledModel(args[2]);
                if (opt.isEmpty()) {
                    sender.sendMessage("[MythicAssets] Không tìm thấy model: " + args[2]);
                    return true;
                }
                var def = opt.get().definition();
                sender.sendMessage("[MythicAssets] Model " + def.id()
                    + " | file=" + def.sourcePath()
                    + " | renderer=" + def.renderer()
                    + " | scale=" + def.scale()
                    + " | bones=" + def.boneNames()
                    + " | animations=" + def.animationNames()
                    + " | anchors=" + def.anchors()
                    + " | warnings=" + def.unsupportedWarnings().size());
            }
            case "preview" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Lệnh preview chỉ dùng trong game.");
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma model preview <modelId> [animation]");
                    return true;
                }
                boolean attached = engine.attachModel(player, args[2]);
                if (!attached) {
                    sender.sendMessage("[MythicAssets] Không thể gắn model: " + args[2]);
                    return true;
                }
                if (args.length >= 4) {
                    engine.playAnimation(player, args[3]);
                }
                sender.sendMessage("[MythicAssets] Đang xem thử model " + args[2] + " (dùng /ma model stop để dừng).");
            }
            case "stop" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Lệnh stop chỉ dùng trong game.");
                    return true;
                }
                boolean stopped = engine.detachModel(player);
                sender.sendMessage(stopped
                    ? "[MythicAssets] Đã dừng xem thử model."
                    : "[MythicAssets] Bạn không có model xem thử nào đang chạy.");
            }
            case "switch" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Lệnh switch chỉ dùng trong game.");
                    return true;
                }
                if (args.length < 4) {
                    sender.sendMessage("Cú pháp: /ma model switch <modelId> <AUTO|BETTERMODEL|STANDALONE>");
                    return true;
                }
                var mode = dev.mythicassets.core.model.BbModelDefinition.RendererMode.parse(args[3]);
                boolean ok = plugin.getBetterModelHook().switchRenderer(player, args[2], mode);
                sender.sendMessage(ok
                    ? "[MythicAssets] Đã chuyển renderer sang " + mode + " cho model " + args[2] + "."
                    : "[MythicAssets] Không thể chuyển renderer sang " + mode + " cho model " + args[2] + ".");
            }
            case "revert" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Lệnh revert chỉ dùng trong game.");
                    return true;
                }
                boolean ok = plugin.getBetterModelHook().revertRenderer(player);
                sender.sendMessage(ok
                    ? "[MythicAssets] Đã quay lại renderer trước đó."
                    : "[MythicAssets] Không có renderer trước đó để khôi phục.");
            }
            case "audit" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma model audit <modelId>");
                    return true;
                }
                var opt = engine.getCompiledModel(args[2]);
                if (opt.isEmpty()) {
                    sender.sendMessage("[MythicAssets] Không tìm thấy model: " + args[2]);
                    return true;
                }
                var compiled = opt.get();
                var issues = dev.mythicassets.core.bbmodel.BbModelExportValidator.audit(
                    compiled.document(), compiled.definition(), compiled.definition().sourcePath()
                );
                sender.sendMessage(dev.mythicassets.core.bbmodel.BbModelExportValidator.formatAuditSummary(args[2], issues));
            }
            default -> sender.sendMessage("Cú pháp: /ma model <list|inspect|audit|preview|switch|revert|stop>");
        }
        return true;
    }

    private boolean handleEditor(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        var gui = plugin.getCreatorEditorGui();
        if (gui == null) {
            sender.sendMessage("[MythicAssets] Creator Editor chưa sẵn sàng.");
            return true;
        }
        String mode = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "effect";
        if ("stopall".equals(mode)) {
            int stopped = gui.stopAllPreviews();
            sender.sendMessage("[MythicAssets] Đã dừng toàn bộ " + stopped + " phiên editor.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("[MythicAssets] Active editor sessions: " + gui.activeSessionCount()
                + " | Dùng /ma editor <effect|model> trong game hoặc /ma editor stopall từ console.");
            return true;
        }
        if (!"effect".equals(mode) && !"model".equals(mode)) {
            sender.sendMessage("Cú pháp: /ma editor <effect|model|stopall> [draftId]");
            return true;
        }
        String draftId = args.length >= 3 ? args[2] : (mode + "_draft_" + player.getName().toLowerCase(Locale.ROOT));
        dev.mythicassets.core.author.VisualEditorSession session;
        try {
            session = gui.openSession(player, draftId, mode, dev.mythicassets.core.author.VisualEditorSession.EditorState.defaults());
        } catch (IllegalArgumentException ex) {
            sender.sendMessage("[MythicAssets] " + ex.getMessage());
            return true;
        }
        sender.sendMessage("[MythicAssets] Đã mở Creator Editor [" + mode + "] cho draft '" + session.draftId() + "'.");
        return true;
    }

    private boolean handleStudio(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "status";
        Path packsDir = plugin.getPacksDir();
        Path dataDir = plugin.getDataFolder() == null ? null : plugin.getDataFolder().toPath();
        switch (action) {
            case "status" -> {
                int packCount = 0;
                if (packsDir != null && java.nio.file.Files.isDirectory(packsDir)) {
                    try (var s = java.nio.file.Files.list(packsDir)) {
                        packCount = (int) s.filter(java.nio.file.Files::isDirectory).count();
                    } catch (java.io.IOException ignored) {
                    }
                }
                int editorSessions = plugin.getCreatorEditorGui() == null ? 0 : plugin.getCreatorEditorGui().activeSessionCount();
                int catalogEntries = 0;
                if (dataDir != null) {
                    var loaded = dev.mythicassets.core.catalog.PackCatalogIndex.loadValidated(dataDir.resolve("catalog.json"));
                    if (loaded.ok()) {
                        catalogEntries = loaded.entries().size();
                    }
                }
                sender.sendMessage("[MythicAssets] Creator Studio ready"
                    + " | packsDir=" + (packsDir == null ? "none" : packsDir.getFileName())
                    + " | packs=" + packCount
                    + " | editorSessions=" + editorSessions
                    + " | catalogEntries=" + catalogEntries
                    + " | signer=" + dev.mythicassets.core.catalog.CatalogBundleSigner.ALGORITHM);
            }
            case "audit" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma studio audit <pack>");
                    return true;
                }
                String packId = args[2];
                runStudioAsyncOrInline(sender, () -> {
                    var report = dev.mythicassets.core.studio.CreatorStudioPipeline.auditPack(packsDir, packId);
                    replyStudio(sender, report.formatSummary());
                });
            }
            case "package" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma studio package <pack> [version]");
                    return true;
                }
                if (dataDir == null) {
                    sender.sendMessage("[MythicAssets] Studio dist chưa sẵn sàng (dataFolder null).");
                    return true;
                }
                String packId = args[2];
                String version = args.length >= 4 ? args[3] : "1.0.0";
                runStudioAsyncOrInline(sender, () -> {
                    try {
                        byte[] secretKey = loadOrCreateStudioSigningKey(dataDir.resolve("studio-signing.key"));
                        var pkg = dev.mythicassets.core.studio.CreatorStudioPipeline.packageAndSign(
                            packsDir,
                            dataDir.resolve("studio-dist"),
                            packId,
                            version,
                            "local-studio",
                            secretKey,
                            System.currentTimeMillis()
                        );
                        if (!pkg.ok()) {
                            replyStudio(sender, "[MythicAssets] " + pkg.message());
                            return;
                        }
                        var verify = dev.mythicassets.core.studio.CreatorStudioPipeline.verifyArchive(
                            pkg.archivePath(), pkg.manifestPath(), secretKey
                        );
                        replyStudio(sender, "[MythicAssets] " + pkg.message()
                            + " | signed=" + pkg.manifest().algorithm() + " | verified=" + verify.ok());
                    } catch (Exception ex) {
                        replyStudio(sender, "[MythicAssets] Đóng gói thất bại: " + ex.getMessage());
                    }
                });
            }
            default -> sender.sendMessage("Cú pháp: /ma studio <status|audit <pack>|package <pack> [version]>");
        }
        return true;
    }

    private void runStudioAsyncOrInline(CommandSender sender, Runnable task) {
        if (Bukkit.getServer() != null && Bukkit.getScheduler() != null) {
            long gen = plugin.getLifecycleEpoch();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                if (!plugin.isEpochActive(gen)) {
                    return;
                }
                task.run();
            });
            return;
        }
        task.run();
    }

    private void replyStudio(CommandSender sender, String message) {
        if (Bukkit.getServer() != null && Bukkit.getScheduler() != null) {
            Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(message));
            return;
        }
        sender.sendMessage(message);
    }

    private static byte[] loadOrCreateStudioSigningKey(Path keyFile) throws java.io.IOException {
        if (java.nio.file.Files.isRegularFile(keyFile)) {
            String hex = java.nio.file.Files.readString(keyFile, java.nio.charset.StandardCharsets.UTF_8).trim();
            if (!hex.isEmpty()) {
                return java.util.HexFormat.of().parseHex(hex);
            }
        }
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        Path parent = keyFile.toAbsolutePath().getParent();
        if (parent != null) {
            java.nio.file.Files.createDirectories(parent);
        }
        java.nio.file.Files.writeString(keyFile, java.util.HexFormat.of().formatHex(key), java.nio.charset.StandardCharsets.UTF_8);
        try {
            java.nio.file.Files.setPosixFilePermissions(
                keyFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")
            );
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
        }
        return key;
    }

    private boolean handleEntity(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.entity")) {
            return true;
        }
        var mgr = plugin.getEntityManager();
        var entities = plugin.getActiveSnapshot().entities();
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "list" -> sender.sendMessage("[MythicAssets] Entities (" + entities.size() + "): "
                + (entities.isEmpty() ? "(trống)" : String.join(", ", entities.keySet()))
                + " | spawned=" + mgr.spawnedCount() + " | disguises=" + mgr.activeDisguiseCount());
            case "inspect" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma entity inspect <entityId>");
                    return true;
                }
                var def = entities.get(args[2].toLowerCase(Locale.ROOT));
                sender.sendMessage(mgr.inspectEntity(null, def));
            }
            case "hitbox" -> {
                if (!(sender instanceof Player player) || args.length < 3) {
                    sender.sendMessage("Cú pháp trong game: /ma entity hitbox <entityId>");
                    return true;
                }
                var def = entities.get(args[2].toLowerCase(Locale.ROOT));
                var pts = dev.mythicassets.paper.entity.EntityManager.computeHitboxWireframe(def, player.getLocation());
                sender.sendMessage("[MythicAssets] Wireframe hitbox gồm " + pts.size() + " đỉnh ("
                    + (def == null ? "không rõ" : def.hitboxWidth() + "x" + def.hitboxHeight()) + ").");
            }
            case "lod" -> {
                if (args.length < 4) {
                    sender.sendMessage("Cú pháp: /ma entity lod <entityId> <distance>");
                    return true;
                }
                var def = entities.get(args[2].toLowerCase(Locale.ROOT));
                double dist = parseFloat(args[3], 0.0f);
                var tier = dev.mythicassets.paper.entity.EntityManager.evaluateLodTier(dist, def == null ? 32.0 : def.lodDistance());
                sender.sendMessage("[MythicAssets] LOD tier tại khoảng cách " + dist + "m: " + tier);
            }
            case "spawn" -> {
                if (!(sender instanceof Player player) || args.length < 3) {
                    sender.sendMessage("Cú pháp trong game: /ma entity spawn <entityId>");
                    return true;
                }
                var res = mgr.spawnEntity(player.getLocation(), AssetId.parse(args[2].toLowerCase(Locale.ROOT)));
                sender.sendMessage("[MythicAssets] " + res.message()
                    + (res.entity() != null ? " (uuid=" + res.entity().getUniqueId() + ")" : ""));
            }
            case "disguise" -> {
                if (!(sender instanceof Player player) || args.length < 3) {
                    sender.sendMessage("Cú pháp trong game: /ma entity disguise <entityId>");
                    return true;
                }
                sender.sendMessage("[MythicAssets] " + mgr.applyDisguise(player, AssetId.parse(args[2].toLowerCase(Locale.ROOT))).message());
            }
            case "undisguise" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Lệnh này chỉ dùng trong game.");
                    return true;
                }
                sender.sendMessage(mgr.removeDisguise(player, "lệnh gỡ hóa thân")
                    ? "[MythicAssets] Đã gỡ hóa thân."
                    : "[MythicAssets] Bạn hiện không đang hóa thân.");
            }
            case "remove" -> {
                if (args.length < 3) {
                    sender.sendMessage("Cú pháp: /ma entity remove <uuid>");
                    return true;
                }
                try {
                    boolean removed = mgr.removeEntity(java.util.UUID.fromString(args[2]));
                    sender.sendMessage(removed ? "[MythicAssets] Đã xóa entity." : "[MythicAssets] Không tìm thấy entity.");
                } catch (IllegalArgumentException ex) {
                    sender.sendMessage("[MythicAssets] UUID không hợp lệ.");
                }
            }
            default -> sender.sendMessage("Cú pháp: /ma entity <list|spawn|inspect|hitbox|lod|disguise|undisguise|remove>");
        }
        return true;
    }

    private boolean handleStats(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.stats")) {
            return true;
        }
        var store = plugin.getPlayerStatsStore();
        if (store == null) {
            sender.sendMessage("[MythicAssets] PlayerStatsStore chưa sẵn sàng.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Cú pháp: /ma stats <player> [list|get|set|add|reset] [key] [value]");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("[MythicAssets] Không tìm thấy người chơi online: " + args[1]);
            return true;
        }
        String action = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "list";
        try {
            switch (action) {
                case "list" -> {
                    Map<String, Double> all = store.getAllStats(target.getUniqueId());
                    if (all.isEmpty()) {
                        sender.sendMessage("[MythicAssets] " + target.getName() + " chưa có chỉ số nào.");
                    } else {
                        StringBuilder sb = new StringBuilder("[MythicAssets] Stats của " + target.getName() + ":");
                        all.forEach((k, v) -> sb.append(" ").append(k).append("=")
                            .append(dev.mythicassets.core.stats.PlayerStatsStore.formatStatValue(v)));
                        sender.sendMessage(sb.toString());
                    }
                }
                case "get" -> {
                    if (args.length < 4) {
                        sender.sendMessage("Cú pháp: /ma stats <player> get <key>");
                        return true;
                    }
                    double val = store.getStat(target.getUniqueId(), args[3]);
                    sender.sendMessage("[MythicAssets] " + target.getName() + "." + args[3] + " = "
                        + dev.mythicassets.core.stats.PlayerStatsStore.formatStatValue(val));
                }
                case "set" -> {
                    if (plugin.isDataWriteLocked() || store.isWriteLocked()) {
                        sender.sendMessage("[MythicAssets] " + msg("compat.write_locked", store.getWriteLockReason()));
                        return true;
                    }
                    if (args.length < 5) {
                        sender.sendMessage("Cú pháp: /ma stats <player> set <key> <value>");
                        return true;
                    }
                    double val = Double.parseDouble(args[4]);
                    store.setStat(target.getUniqueId(), args[3], val);
                    store.save();
                    sender.sendMessage("[MythicAssets] Đã đặt " + target.getName() + "." + args[3] + " = "
                        + dev.mythicassets.core.stats.PlayerStatsStore.formatStatValue(val));
                }
                case "add" -> {
                    if (plugin.isDataWriteLocked() || store.isWriteLocked()) {
                        sender.sendMessage("[MythicAssets] " + msg("compat.write_locked", store.getWriteLockReason()));
                        return true;
                    }
                    if (args.length < 5) {
                        sender.sendMessage("Cú pháp: /ma stats <player> add <key> <delta>");
                        return true;
                    }
                    double delta = Double.parseDouble(args[4]);
                    double next = store.incrementStat(target.getUniqueId(), args[3], delta);
                    store.save();
                    sender.sendMessage("[MythicAssets] Đã cập nhật " + target.getName() + "." + args[3] + " = "
                        + dev.mythicassets.core.stats.PlayerStatsStore.formatStatValue(next));
                }
                case "reset" -> {
                    if (plugin.isDataWriteLocked() || store.isWriteLocked()) {
                        sender.sendMessage("[MythicAssets] " + msg("compat.write_locked", store.getWriteLockReason()));
                        return true;
                    }
                    store.resetPlayer(target.getUniqueId());
                    store.save();
                    sender.sendMessage("[MythicAssets] Đã đặt lại chỉ số của " + target.getName() + ".");
                }
                default -> sender.sendMessage("Cú pháp: /ma stats <player> [list|get|set|add|reset] [key] [value]");
            }
        } catch (Exception ex) {
            sender.sendMessage("[MythicAssets] Lỗi thao tác stats: " + ex.getMessage());
        }
        return true;
    }

    private boolean handlePlaySound(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.playsound")) {
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Cú pháp: /ma playsound <id> [player] [volume] [pitch]");
            return true;
        }
        String soundId = args[1];
        Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : (sender instanceof Player p ? p : null);
        if (target == null) {
            sender.sendMessage("[MythicAssets] Không tìm thấy người chơi đích.");
            return true;
        }
        float volume = args.length >= 4 ? parseFloat(args[3], 1.0f) : 1.0f;
        float pitch = args.length >= 5 ? parseFloat(args[4], 1.0f) : 1.0f;
        target.playSound(target.getLocation(), soundId, SoundCategory.MASTER, volume, pitch);
        sender.sendMessage("[MythicAssets] Đã phát sound '" + soundId + "' cho " + target.getName() + ".");
        return true;
    }

    private boolean handleRepair(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1]) : (sender instanceof Player p ? p : null);
        if (target == null) {
            sender.sendMessage("[MythicAssets] Không tìm thấy người chơi.");
            return true;
        }
        boolean repaired = plugin.getItemFactory().repair(target.getInventory().getItemInMainHand());
        sender.sendMessage(repaired
            ? "[MythicAssets] Đã sửa vật phẩm trên tay của " + target.getName() + "."
            : "[MythicAssets] Vật phẩm không cần sửa hoặc không phải item MythicAssets.");
        return true;
    }

    private boolean handleStatus(CommandSender sender) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        AssetRegistrySnapshot snap = plugin.getActiveSnapshot();
        Map<PlayerResourcePackStatusEvent.Status, Integer> counts = plugin.getDeliveryManager().getStatusCounts();
        String serverMc = dev.mythicassets.paper.compat.PaperRuntimeCompat.detectServerMinecraftVersion();
        dev.mythicassets.paper.compat.PaperRuntimeCompat.SupportTier tier =
            dev.mythicassets.paper.compat.PaperRuntimeCompat.classifyVersion(serverMc);
        dev.mythicassets.core.PackFormatConfig fmt = plugin.resolvePackFormatConfig();
        sender.sendMessage("[MythicAssets] Status:"
            + "\n  Server MC: " + serverMc + " (" + tier + ")"
            + "\n  Pack Format Range: " + fmt.minFormat() + ".." + fmt.maxFormat()
            + " (" + fmt.eraLabel() + ", target=" + fmt.targetClientVersion() + ")"
            + "\n  RecipeChoice Mode: " + dev.mythicassets.paper.recipe.RecipeChoiceCompat.activeModeName()
            + "\n  Active Build: " + plugin.activeBuildId().orElse("none")
            + "\n  Items=" + snap.items().size()
            + " Fonts=" + snap.fontImages().size()
            + " HUDs=" + snap.huds().size()
            + " Effects=" + snap.effects().size()
            + " Bosses=" + snap.bosses().size()
            + " Emotes=" + snap.emotes().size()
            + " Cosmetics=" + snap.cosmetics().size()
            + " Pets=" + snap.pets().size()
            + " Mounts=" + snap.mounts().size()
            + " Models=" + snap.models().size()
            + " Sounds=" + snap.sounds().size()
            + " Equipment=" + snap.equipment().size()
            + " Blocks=" + snap.blocks().size()
            + " Furniture=" + snap.furniture().size()
            + " Recipes=" + snap.recipes().size()
            + " Loots=" + snap.loots().size()
            + " Crops=" + snap.crops().size()
            + " WorldGen=" + snap.worldgen().size()
            + " TtfFonts=" + snap.ttfFonts().size()
            + "\n  Auto-Updater: " + (plugin.getItemAutoUpdater().isEnabled()
                ? "ENABLED (" + plugin.getItemAutoUpdater().getEnchantmentMode() + ")" : "DISABLED")
            + "\n  Delivery Mode: " + plugin.getDeliveryManager().getDeliveryModeLabel()
            + " | Proxy Managed: " + plugin.getDeliveryManager().isProxyManaged()
            + "\n  HTTP Server: " + (plugin.getHttpServer().isRunning() ? "RUNNING (port " + plugin.getHttpServer().getPort() + ")" : "OFF")
            + " | RateLimit Blocked: " + plugin.getHttpServer().getRateLimiter().blockedCount()
            + " | Cache: " + plugin.getHttpServer().getCachedPackCount() + " pack(s), "
            + String.format(Locale.ROOT, "%.2f", plugin.getHttpServer().getCachedBytes() / (1024.0 * 1024.0)) + "/"
            + String.format(Locale.ROOT, "%.0f", plugin.getHttpServer().getMaxCacheBytes() / (1024.0 * 1024.0)) + " MB"
            + "\n  Pack URL: " + (plugin.getDeliveryManager().getActiveUrl() == null ? "none" : plugin.getDeliveryManager().getActiveUrl())
            + "\n  Pack-Locked Players: " + plugin.getDeliveryManager().getPackLockService().lockedCount()
            + "\n  Client Statuses: " + counts
            + "\n  Protection Hooks: " + plugin.getProtectionService().activeHookNames()
            + "\n  MythicMobs Hook: " + (plugin.getMythicMobsHook().isAvailable() ? "AVAILABLE" : "inactive")
            + "\n  BetterModel Hook: " + (plugin.getBetterModelHook().isAvailable() ? "AVAILABLE" : "inactive")
            + "\n  Standalone Model Engine: " + (plugin.isStandaloneModelEngineAvailable() ? "AVAILABLE" : "idle")
            + " | Tracked Stats Players: " + (plugin.getPlayerStatsStore() == null ? 0 : plugin.getPlayerStatsStore().trackedPlayerCount())
            + "\n  Data Write Lock: " + (plugin.isDataWriteLocked() ? "LOCKED (" + plugin.getDataWriteLockReason() + ")" : "UNLOCKED")
            + "\n  Language: " + (plugin.getMessageCatalog() == null ? "vi" : plugin.getMessageCatalog().language())
            + " | Build Cache: " + (plugin.isBuildCacheEnabled() && plugin.getPackBuildCache() != null
                ? plugin.getPackBuildCache().formatSummary() : "disabled")
            + " | MSPT Source: " + (plugin.getMetricsTracker() == null ? "unavailable" : plugin.getMetricsTracker().serverMsptSource())
            + "\n  ItemsAdder Bridge: " + (plugin.getItemsAdderBridge().isAvailable() ? "AVAILABLE" : "inactive"));
        return true;
    }

    private boolean handleImport(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        if (args.length < 2 || !"itemsadder".equalsIgnoreCase(args[1])) {
            sender.sendMessage("Cú pháp: /ma import itemsadder [path] [--apply] [--overwrite] [--strict] [--force-partial] [--confirm <planToken>]");
            return true;
        }
        Path iaRoot = plugin.getDataFolder().toPath().getParent().resolve("ItemsAdder");
        boolean apply = false;
        boolean overwrite = false;
        boolean strict = false;
        boolean forcePartial = false;
        String confirmToken = "";
        for (int i = 2; i < args.length; i++) {
            String token = args[i];
            if ("--apply".equalsIgnoreCase(token)) {
                apply = true;
            } else if ("--overwrite".equalsIgnoreCase(token)) {
                overwrite = true;
            } else if ("--strict".equalsIgnoreCase(token)) {
                strict = true;
            } else if ("--force-partial".equalsIgnoreCase(token)) {
                forcePartial = true;
            } else if ("--confirm".equalsIgnoreCase(token) && i + 1 < args.length) {
                confirmToken = args[++i];
            } else {
                iaRoot = Path.of(token);
            }
        }
        Path resolvedIaRoot = iaRoot;
        boolean doApply = apply;
        ItemsAdderImporter.ImportOptions options = new ItemsAdderImporter.ImportOptions(
            overwrite, strict, plugin.getMigrationAliases(), forcePartial, confirmToken
        );
        long gen = plugin.getLifecycleEpoch();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                ItemsAdderImporter.ImportReport report;
                if (doApply) {
                    synchronized (mutationLock()) {
                        report = ItemsAdderImporter.apply(resolvedIaRoot, plugin.getPacksDir(), options);
                    }
                } else {
                    report = ItemsAdderImporter.preview(resolvedIaRoot, plugin.getPacksDir(), options);
                }
                if (!plugin.isEpochActive(gen)) {
                    return;
                }
                String summary = report.formatSummary();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.getLogger().info("[MythicAssets] " + summary.replace('\n', ' '));
                    sender.sendMessage(summary);
                });
            } catch (Exception ex) {
                if (plugin.isEpochActive(gen)) {
                    Bukkit.getScheduler().runTask(plugin, () ->
                        sender.sendMessage("[MythicAssets] Import thất bại: " + ex.getMessage())
                    );
                }
            }
        });
        return true;
    }

    private boolean handleMigrate(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        if (args.length < 3 || !"itemsadder".equalsIgnoreCase(args[1])) {
            sender.sendMessage("Cú pháp: /ma migrate itemsadder <inventory|world|all> [target] [--apply]");
            return true;
        }
        String scope = args[2].toLowerCase(Locale.ROOT);
        boolean apply = false;
        String targetArg = null;
        for (int i = 3; i < args.length; i++) {
            String token = args[i];
            if ("--apply".equalsIgnoreCase(token)) {
                apply = true;
            } else if (targetArg == null) {
                targetArg = token;
            }
        }
        boolean dryRun = !apply;
        AssetRegistrySnapshot snapshot = plugin.getActiveSnapshot();
        Map<String, String> aliases = plugin.getMigrationAliases();
        var migrator = plugin.getRuntimeMigrator();
        if (migrator == null) {
            sender.sendMessage("[MythicAssets] Runtime migrator chưa sẵn sàng.");
            return true;
        }
        switch (scope) {
            case "inventory" -> {
                MigrationReport report;
                if (targetArg != null) {
                    Player target = Bukkit.getPlayerExact(targetArg);
                    if (target == null) {
                        sender.sendMessage("[MythicAssets] Không tìm thấy người chơi online: " + targetArg);
                        return true;
                    }
                    MigrationReport.Builder rb = MigrationReport.builder(dryRun)
                        .scope("inventory:" + target.getName())
                        .blockScanEnabled(true);
                    if (!plugin.getItemsAdderBridge().isAvailable()) {
                        rb.addNote("ItemsAdder không khả dụng — không thể quét inventory runtime.");
                    } else {
                        rb.recordPlayerScanned();
                        migrator.migrateInventory(
                            target.getInventory(), snapshot,
                            new dev.mythicassets.core.migration.ItemsAdderIdMapper(snapshot, aliases),
                            dryRun, rb
                        );
                    }
                    report = rb.build();
                } else {
                    report = migrator.migrateOnlinePlayers(snapshot, aliases, dryRun);
                }
                sendMigrationSummary(sender, report);
            }
            case "world" -> {
                World world = targetArg != null
                    ? Bukkit.getWorld(targetArg)
                    : (sender instanceof Player p ? p.getWorld() : (Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0)));
                var batch = migrator.startWorldBatch(world, snapshot, aliases, dryRun);
                runBatchOrImmediate(sender, batch);
            }
            case "all" -> {
                var batch = migrator.startAllBatch(snapshot, aliases, dryRun);
                runBatchOrImmediate(sender, batch);
            }
            default -> sender.sendMessage("Cú pháp: /ma migrate itemsadder <inventory|world|all> [target] [--apply]");
        }
        return true;
    }

    private void runBatchOrImmediate(
        CommandSender sender,
        dev.mythicassets.paper.migration.ItemsAdderRuntimeMigrator.BatchWorldMigration batch
    ) {
        if (batch.totalChunks() <= 4) {
            batch.step(Long.MAX_VALUE / 2);
            sendMigrationSummary(sender, batch.buildReport());
            return;
        }
        long budgetNanos = plugin.getMigrationChunkBudgetMs() * 1_000_000L;
        long gen = plugin.getLifecycleEpoch();
        sender.sendMessage("[MythicAssets] Bắt đầu migration theo lô cho " + batch.totalChunks()
            + " chunk đã nạp (budget " + plugin.getMigrationChunkBudgetMs() + " ms/tick)...");
        final org.bukkit.scheduler.BukkitTask[] taskRef = new org.bukkit.scheduler.BukkitTask[1];
        taskRef[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.isEpochActive(gen)) {
                if (taskRef[0] != null) {
                    taskRef[0].cancel();
                }
                return;
            }
            boolean done = batch.step(budgetNanos);
            if (done) {
                if (taskRef[0] != null) {
                    taskRef[0].cancel();
                }
                sendMigrationSummary(sender, batch.buildReport());
            }
        }, 1L, 1L);
    }

    private void sendMigrationSummary(CommandSender sender, MigrationReport report) {
        String summary = report.formatSummary();
        plugin.getLogger().info("[MythicAssets] " + summary.replace('\n', ' '));
        sender.sendMessage(summary);
    }

    private boolean handleDiag(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        AssetRegistrySnapshot snap = plugin.getActiveSnapshot();
        List<String> onlineNames = new ArrayList<>();
        try {
            for (Player p : Bukkit.getOnlinePlayers()) {
                onlineNames.add(p.getName());
            }
        } catch (Throwable ignored) {
        }
        String deliveryMode = plugin.getDeliveryManager() == null ? "off" : plugin.getDeliveryManager().getDeliveryModeLabel();
        String deliveryUrl = plugin.getDeliveryManager() == null ? "" : String.valueOf(plugin.getDeliveryManager().getActiveUrl());
        String version = plugin.getPluginMeta() == null ? "unknown" : plugin.getPluginMeta().getVersion();
        String lang = plugin.getMessageCatalog() == null ? "vi" : plugin.getMessageCatalog().language();
        String cacheSummary = plugin.isBuildCacheEnabled() && plugin.getPackBuildCache() != null
            ? plugin.getPackBuildCache().formatSummary()
            : "disabled";
        String msptSource = plugin.getMetricsTracker() == null
            ? "unavailable"
            : plugin.getMetricsTracker().serverMsptSource();
        String report = dev.mythicassets.core.diag.SupportBundleGenerator.generateReport(
            new dev.mythicassets.core.diag.SupportBundleGenerator.DiagSnapshot(
                version,
                plugin.apiVersion(),
                plugin.schemaVersion(),
                plugin.dataFormatVersion(),
                plugin.activeBuildId().orElse("none"),
                deliveryMode,
                deliveryUrl,
                plugin.hasCapability("bettermodel"),
                plugin.hasCapability("mythicmobs"),
                plugin.hasCapability("standalone_models"),
                snap == null ? 0 : snap.items().size(),
                snap == null ? 0 : snap.models().size(),
                snap == null ? 0 : snap.entities().size(),
                List.of(),
                onlineNames,
                plugin.isDataWriteLocked(),
                plugin.getDataWriteLockReason() == null ? "" : plugin.getDataWriteLockReason(),
                lang,
                cacheSummary,
                msptSource
            )
        );
        if (args.length >= 2 && "bundle".equalsIgnoreCase(args[1]) && plugin.getDataFolder() != null) {
            try {
                Path out = plugin.getDataFolder().toPath().resolve("diag-bundle.txt");
                java.nio.file.Files.createDirectories(out.getParent());
                java.nio.file.Files.writeString(out, report, java.nio.charset.StandardCharsets.UTF_8);
                sender.sendMessage("[MythicAssets] " + msg("diag.saved", out.getFileName()));
            } catch (java.io.IOException ex) {
                sender.sendMessage("[MythicAssets] Không thể ghi diag-bundle.txt: " + ex.getMessage());
            }
        }
        sender.sendMessage(report);
        return true;
    }

    private boolean handleCatalog(CommandSender sender, String[] args) {
        if (!checkPerm(sender, "mythicassets.admin")) {
            return true;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        Path catalogFile = plugin.getDataFolder() == null ? null : plugin.getDataFolder().toPath().resolve("catalog.json");
        var loaded = dev.mythicassets.core.catalog.PackCatalogIndex.loadValidated(catalogFile);
        if (!loaded.ok()) {
            String fileLabel = catalogFile == null ? "catalog.json" : catalogFile.getFileName().toString();
            sender.sendMessage("[MythicAssets] " + msg("catalog.invalid", fileLabel + " — " + String.join("; ", loaded.errors())));
            return true;
        }
        List<dev.mythicassets.core.catalog.PackCatalogIndex.CatalogEntry> entries = loaded.entries();
        return switch (action) {
            case "list" -> {
                if (entries.isEmpty()) {
                    sender.sendMessage("[MythicAssets] " + msg("catalog.empty"));
                } else {
                    StringBuilder sb = new StringBuilder("[MythicAssets] " + msg("catalog.header", entries.size()));
                    for (var e : entries) {
                        sb.append("\n- ").append(e.id()).append("@").append(e.version())
                            .append(" ns=").append(e.namespaces())
                            .append(e.revoked() ? " [REVOKED]" : "");
                    }
                    sender.sendMessage(sb.toString());
                }
                yield true;
            }
            case "check" -> {
                java.util.Set<String> renderers = new java.util.LinkedHashSet<>();
                if (plugin.hasCapability("standalone_models")) {
                    renderers.add("standalone");
                }
                if (plugin.hasCapability("bettermodel")) {
                    renderers.add("bettermodel");
                }
                List<String> problems = new ArrayList<>();
                for (var e : entries) {
                    var res = dev.mythicassets.core.catalog.PackDependencyResolver.resolveInstall(entries, List.of(), e.id(), renderers);
                    if (!res.ok()) {
                        problems.add(e.id() + ": " + res.issues());
                    }
                }
                sender.sendMessage(problems.isEmpty()
                    ? "[MythicAssets] Catalog hợp lệ (" + entries.size() + " gói)."
                    : "[MythicAssets] Phát hiện vấn đề catalog:\n" + String.join("\n", problems));
                yield true;
            }
            case "impact" -> {
                if (args.length < 3) {
                    sender.sendMessage("[MythicAssets] Cú pháp: /ma catalog impact <pack>");
                    yield true;
                }
                var impact = dev.mythicassets.core.catalog.PackDependencyResolver.analyzeUninstall(entries, args[2]);
                String text = switch (impact.status()) {
                    case SAFE -> msg("catalog.impact.ok", args[2]);
                    case BLOCKED_DEPENDENTS -> msg("catalog.impact.blocked", args[2],
                        "direct=" + impact.directDependents() + ", transitive=" + impact.transitiveDependents());
                    case CATALOG_EMPTY_OR_UNKNOWN -> msg("catalog.unknown", args[2]);
                    case NOT_FOUND -> msg("catalog.not_found", args[2]);
                    case CYCLE_DETECTED -> impact.message();
                };
                sender.sendMessage("[MythicAssets] " + text + " | status=" + impact.status() + " | namespaces=" + impact.affectedNamespaces());
                yield true;
            }
            default -> {
                sender.sendMessage("[MythicAssets] Cú pháp: /ma catalog <list|check|impact <pack>>");
                yield true;
            }
        };
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && "diag".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("bundle").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "catalog".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "check", "impact").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "apply".equals(sub)) {
            return plugin.getBuildStore().listBuildIds().stream().filter(s -> s.startsWith(args[1])).toList();
        }
        if (args.length == 3 && "apply".equals(sub)) {
            return List.of("--preview").stream().filter(s -> s.startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
        }
        if ((args.length == 2 || args.length == 3) && "diff".equals(sub)) {
            String prefix = args[args.length - 1];
            return plugin.getBuildStore().listBuildIds().stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "list".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return LIST_CATEGORIES.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "gui".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().items().values().stream()
                .map(i -> i.id().namespace())
                .distinct()
                .filter(ns -> ns.toLowerCase(Locale.ROOT).startsWith(prefix))
                .sorted()
                .toList();
        }
        if (args.length == 2 && "give".equals(sub)) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        }
        if (args.length == 3 && "give".equals(sub)) {
            return plugin.getActiveSnapshot().items().keySet().stream().filter(s -> s.startsWith(args[2])).toList();
        }
        if (args.length == 2 && "hud".equals(sub)) {
            return List.of("list", "show", "hide");
        }
        if (args.length == 2 && "effect".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "preview", "quality", "stop").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "effect".equals(sub) && "preview".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().effects().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 3 && "effect".equals(sub) && "quality".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return List.of("normal", "reduced").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 4 && "effect".equals(sub) && "preview".equalsIgnoreCase(args[1])) {
            String prefix = args[3].toLowerCase(Locale.ROOT);
            return List.of("normal", "reduced").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "boss".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "check", "preview", "status", "rewards", "cancel").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "boss".equals(sub)
            && ("check".equalsIgnoreCase(args[1]) || "preview".equalsIgnoreCase(args[1]) || "rewards".equalsIgnoreCase(args[1]))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().bosses().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 2 && "emote".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "play", "preview", "stop", "hide-others", "invite", "accept", "decline")
                .stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "emote".equals(sub)
            && ("play".equalsIgnoreCase(args[1]) || "preview".equalsIgnoreCase(args[1]))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().emotes().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 3 && "emote".equals(sub) && "invite".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 4 && "emote".equals(sub) && "invite".equalsIgnoreCase(args[1])) {
            String prefix = args[3].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().emotes().values().stream()
                .filter(dev.mythicassets.core.model.EmoteDefinition::partnerRequired)
                .map(e -> e.id().asString())
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 2 && "perf".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("reset").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "wardrobe".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "gui", "equip", "unequip", "loadout", "filter", "conflict", "transfer", "unlock", "audit", "remap").stream()
                .filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "wardrobe".equals(sub) && "loadout".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return List.of("save", "apply", "delete").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "wardrobe".equals(sub) && "remap".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return List.of("emote", "cosmetic").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "wardrobe".equals(sub) && ("equip".equalsIgnoreCase(args[1]) || "conflict".equalsIgnoreCase(args[1]))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().cosmetics().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 3 && "wardrobe".equals(sub) && "unequip".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toUpperCase(Locale.ROOT);
            return Arrays.stream(dev.mythicassets.core.model.CosmeticDefinition.CosmeticSlot.values())
                .map(Enum::name).filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "pet".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "summon", "recall", "mode", "interact", "journal", "hideothers", "waypoint", "rename", "variant", "unlock").stream()
                .filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "pet".equals(sub) && ("summon".equalsIgnoreCase(args[1]) || "rename".equalsIgnoreCase(args[1]) || "variant".equalsIgnoreCase(args[1]))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().pets().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 3 && "pet".equals(sub) && "mode".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toUpperCase(Locale.ROOT);
            return List.of("FOLLOW", "WAIT", "SHOULDER", "SLEEP").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "mount".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "summon", "dismount", "invite", "accept", "decline", "leave", "unlock").stream()
                .filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "mount".equals(sub) && "summon".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().mounts().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 2 && "model".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "inspect", "audit", "preview", "switch", "revert", "stop").stream()
                .filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "model".equals(sub) && ("inspect".equalsIgnoreCase(args[1]) || "audit".equalsIgnoreCase(args[1]) || "preview".equalsIgnoreCase(args[1]) || "switch".equalsIgnoreCase(args[1]))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().models().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 2 && "editor".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("effect", "model", "stopall").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "studio".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("status", "audit", "package").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "studio".equals(sub)
            && ("audit".equalsIgnoreCase(args[1]) || "package".equalsIgnoreCase(args[1]))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            Path packsDir = plugin.getPacksDir();
            if (packsDir != null && java.nio.file.Files.isDirectory(packsDir)) {
                try (var s = java.nio.file.Files.list(packsDir)) {
                    return s.filter(java.nio.file.Files::isDirectory)
                        .map(p -> p.getFileName().toString())
                        .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .sorted()
                        .toList();
                } catch (java.io.IOException ignored) {
                }
            }
            return List.of();
        }
        if (args.length == 4 && "model".equals(sub) && "switch".equalsIgnoreCase(args[1])) {
            String prefix = args[3].toUpperCase(Locale.ROOT);
            return List.of("AUTO", "BETTERMODEL", "STANDALONE").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "entity".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("list", "spawn", "inspect", "hitbox", "lod", "disguise", "undisguise", "remove").stream()
                .filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "entity".equals(sub) && List.of("spawn", "inspect", "hitbox", "lod", "disguise").contains(args[1].toLowerCase(Locale.ROOT))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return plugin.getActiveSnapshot().entities().keySet().stream()
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 2 && "stats".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 3 && "stats".equals(sub)) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return List.of("list", "get", "set", "add", "reset").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && "author".equals(sub)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("scaffold", "review", "recolor", "activate", "restore").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 5 && "author".equals(sub) && "recolor".equalsIgnoreCase(args[1])) {
            String prefix = args[4].toLowerCase(Locale.ROOT);
            return List.of("ice", "solar", "emerald").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 4 && "author".equals(sub) && "scaffold".equalsIgnoreCase(args[1])) {
            String prefix = args[3].toUpperCase(Locale.ROOT);
            return List.of("EFFECT", "BOSS", "WARDROBE", "COMPANION").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 3 && "author".equals(sub) && "review".equalsIgnoreCase(args[1])) {
            return plugin.getBuildStore().listBuildIds().stream().filter(s -> s.startsWith(args[2])).toList();
        }
        if (args.length == 2 && "item".equals(sub)) {
            return List.of("auto-update");
        }
        if (args.length == 3 && "item".equals(sub) && "auto-update".equalsIgnoreCase(args[1])) {
            return List.of("true", "false");
        }
        if (args.length == 2 && "furniture".equals(sub)) {
            return List.of("hitbox");
        }
        if (args.length == 3 && "furniture".equals(sub) && "hitbox".equalsIgnoreCase(args[1])) {
            return List.of("5", "10", "20");
        }
        if (args.length == 3 && "hud".equals(sub)) {
            return new ArrayList<>(plugin.getActiveSnapshot().huds().keySet());
        }
        if (args.length == 2 && "playsound".equals(sub)) {
            return new ArrayList<>(plugin.getActiveSnapshot().sounds().keySet());
        }
        if (args.length == 2 && "build".equals(sub)) {
            return List.of("--clean").stream().filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && "import".equals(sub)) {
            return List.of("itemsadder");
        }
        if (args.length >= 3 && "import".equals(sub) && "itemsadder".equalsIgnoreCase(args[1])) {
            return Arrays.asList("--apply", "--overwrite", "--strict", "--force-partial", "--confirm");
        }
        if (args.length == 2 && "migrate".equals(sub)) {
            return List.of("itemsadder");
        }
        if (args.length == 3 && "migrate".equals(sub) && "itemsadder".equalsIgnoreCase(args[1])) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return List.of("inventory", "world", "all").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length >= 4 && "migrate".equals(sub) && "itemsadder".equalsIgnoreCase(args[1])) {
            List<String> suggestions = new ArrayList<>();
            if (args.length == 4 && "inventory".equalsIgnoreCase(args[2])) {
                Bukkit.getOnlinePlayers().forEach(p -> suggestions.add(p.getName()));
            } else if (args.length == 4 && "world".equalsIgnoreCase(args[2])) {
                Bukkit.getWorlds().forEach(w -> suggestions.add(w.getName()));
            }
            suggestions.add("--apply");
            String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
            return suggestions.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        return List.of();
    }

    private String msg(String key, Object... args) {
        dev.mythicassets.core.i18n.MessageCatalog cat = plugin == null ? null : plugin.getMessageCatalog();
        if (cat == null) {
            cat = new dev.mythicassets.core.i18n.MessageCatalog("vi");
        }
        return cat.format(key, args);
    }

    private Object mutationLock() {
        Object lock = plugin == null ? null : plugin.getNamespaceMutationLock();
        return lock != null ? lock : this;
    }

    private boolean checkPerm(CommandSender sender, String perm) {
        if (!sender.hasPermission(perm)) {
            sender.sendMessage("[MythicAssets] " + msg("error.no_permission", perm));
            return false;
        }
        return true;
    }

    private static float parseFloat(String raw, float fallback) {
        try {
            return Float.parseFloat(raw);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
