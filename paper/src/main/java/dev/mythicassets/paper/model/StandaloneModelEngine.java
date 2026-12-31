package dev.mythicassets.paper.model;

import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opt-in standalone Blockbench {@code .bbmodel} runtime engine using articulated Paper
 * {@link ItemDisplay} bone rigs driven at 20 TPS by {@link BbAnimationEvaluator}.
 * Works with zero BetterModel dependency while yielding priority to BetterModel when present.
 */
public final class StandaloneModelEngine implements Listener {

    public static final String BONE_PDC_PATH = "bb_bone";

    public record CompiledModel(
        BbModelDefinition definition,
        BbModelDocument document,
        BbModelCompiler.CompileOutput compiled
    ) {
    }

    public interface DisplayHandle {
        void updateTransform(Location hostLocation, BbAnimationEvaluator.BonePose pose, double scale);

        void remove();
    }

    public interface DisplayAdapter {
        DisplayHandle spawnBone(Entity host, String boneName, String itemModelKey, double scale);
    }

    private static final class ActiveRig {
        final UUID hostId;
        final Entity host;
        final CompiledModel model;
        final Map<String, DisplayHandle> bones;
        final String baseAnimation;
        String currentAnimation;
        BbAnimationEvaluator.AnimationPriority currentPriority = BbAnimationEvaluator.AnimationPriority.IDLE;
        double animTimeSeconds;
        Map<String, BbAnimationEvaluator.BonePose> blendFromPoses;
        double blendElapsedSeconds;
        double blendDurationSeconds;
        long tickCounter;

        ActiveRig(Entity host, CompiledModel model, Map<String, DisplayHandle> bones, String defaultAnim) {
            this.hostId = host.getUniqueId();
            this.host = host;
            this.model = model;
            this.bones = bones;
            this.baseAnimation = defaultAnim;
            this.currentAnimation = defaultAnim;
            this.animTimeSeconds = 0.0;
        }
    }

    private final Plugin plugin;
    private final NamespacedKey boneKey;
    private final DisplayAdapter adapter;
    private final Map<String, CompiledModel> models = new ConcurrentHashMap<>();
    private final Map<UUID, ActiveRig> activeRigs = new ConcurrentHashMap<>();
    private BukkitTask tickTask;

    public StandaloneModelEngine(Plugin plugin) {
        this(plugin, null);
    }

    public StandaloneModelEngine(Plugin plugin, DisplayAdapter adapter) {
        this.plugin = plugin;
        String ns = (plugin != null && plugin.getName() != null && !plugin.getName().isBlank())
            ? plugin.getName().toLowerCase(Locale.ROOT)
            : "mythicassets";
        this.boneKey = new NamespacedKey(ns, BONE_PDC_PATH);
        this.adapter = adapter != null ? adapter : this::spawnPaperItemDisplay;
    }

    public void reloadFromPacks(Path packsDir, AssetRegistrySnapshot snapshot) {
        models.clear();
        poseCache.clear();
        if (packsDir == null || snapshot == null || snapshot.models().isEmpty()) {
            refreshRigs(null);
            return;
        }
        Map<String, Path> packDirsByNs = indexPackDirsByNamespace(packsDir);
        for (BbModelDefinition def : snapshot.models().values()) {
            Path packDir = packDirsByNs.get(def.id().namespace());
            if (packDir == null) {
                continue;
            }
            Path bbPath = PackLoader.resolveSafe(packDir, def.sourcePath());
            if (bbPath == null || !Files.isRegularFile(bbPath)) {
                continue;
            }
            try {
                String json = Files.readString(bbPath, StandardCharsets.UTF_8);
                BbModelParser.ParseResult parsed = BbModelParser.parse(json, packDir, def.sourcePath());
                if (parsed.isOk()) {
                    BbModelCompiler.CompileOutput compiled = BbModelCompiler.compile(def.id(), parsed.document());
                    registerCompiledModel(def, parsed.document(), compiled);
                }
            } catch (IOException ex) {
                if (plugin != null) {
                    plugin.getLogger().warning("[MythicAssets] Không thể nạp .bbmodel '" + def.id() + "': " + ex.getMessage());
                }
            }
        }
        refreshRigs(null);
    }

    /** Rebind live displays as well, so an old rig cannot repopulate the shared pose cache. */
    private void refreshRigs(String changedId) {
        for (ActiveRig old : List.copyOf(activeRigs.values())) {
            String id = old.model.definition().id().asString();
            if (changedId != null && !id.equals(changedId)) {
                continue;
            }
            detachById(old.hostId);
            if (models.containsKey(id) && old.host.isValid() && attachModel(old.host, id)) {
                if (old.currentAnimation == null) {
                    stopAnimation(old.host);
                } else {
                    playAnimation(old.host, old.currentAnimation, old.currentPriority, 0.0);
                }
            }
        }
    }

    public void registerCompiledModel(
        BbModelDefinition definition,
        BbModelDocument document,
        BbModelCompiler.CompileOutput compiled
    ) {
        if (definition == null || document == null || compiled == null) {
            return;
        }
        String id = definition.id().asString();
        if (models.put(id, new CompiledModel(definition, document, compiled)) != null) {
            poseCache.clear();
            refreshRigs(id);
        }
    }

    public boolean hasModel(String modelKey) {
        return resolveModel(modelKey) != null;
    }

    public Optional<CompiledModel> getCompiledModel(String modelKey) {
        return Optional.ofNullable(resolveModel(modelKey));
    }

    public List<String> listLoadedModelIds() {
        List<String> ids = new ArrayList<>(models.keySet());
        Collections.sort(ids);
        return ids;
    }

    public int activeRigCount() {
        return activeRigs.size();
    }

    public boolean attachModel(Entity host, String modelKey) {
        if (host == null) {
            return false;
        }
        CompiledModel model = resolveModel(modelKey);
        if (model == null) {
            return false;
        }
        detachModel(host);

        Map<String, DisplayHandle> spawned = new LinkedHashMap<>();
        for (Map.Entry<String, String> boneEntry : model.compiled().boneItemModels().entrySet()) {
            DisplayHandle handle = adapter.spawnBone(host, boneEntry.getKey(), boneEntry.getValue(), model.definition().scale());
            if (handle != null) {
                spawned.put(boneEntry.getKey(), handle);
            }
        }
        if (spawned.isEmpty()) {
            return false;
        }
        String defaultAnim = model.definition().defaultAnimation();
        ActiveRig rig = new ActiveRig(host, model, spawned, defaultAnim);
        activeRigs.put(host.getUniqueId(), rig);
        applyRigPose(rig);
        ensureTickTask();
        return true;
    }

    public boolean playAnimation(Entity host, String animationName) {
        return playAnimation(host, animationName, BbAnimationEvaluator.AnimationPriority.ACTION, 0.0);
    }

    public boolean playAnimation(
        Entity host,
        String animationName,
        BbAnimationEvaluator.AnimationPriority priority,
        double transitionSeconds
    ) {
        if (host == null || animationName == null || animationName.isBlank()) {
            return false;
        }
        ActiveRig rig = activeRigs.get(host.getUniqueId());
        if (rig == null) {
            return false;
        }
        String trimmed = animationName.trim();
        if (!rig.model.definition().hasAnimation(trimmed)) {
            return false;
        }
        BbAnimationEvaluator.AnimationPriority reqPriority =
            priority == null ? BbAnimationEvaluator.AnimationPriority.ACTION : priority;
        if (!reqPriority.canOverride(rig.currentPriority) && !trimmed.equalsIgnoreCase(rig.currentAnimation)) {
            return false;
        }
        if (transitionSeconds > 0.0 && Double.isFinite(transitionSeconds)) {
            rig.blendFromPoses = BbAnimationEvaluator.evaluatePose(
                rig.model.document(), rig.currentAnimation, rig.animTimeSeconds
            );
            rig.blendElapsedSeconds = 0.0;
            rig.blendDurationSeconds = transitionSeconds;
        } else {
            rig.blendFromPoses = null;
            rig.blendDurationSeconds = 0.0;
        }
        rig.currentAnimation = trimmed;
        rig.currentPriority = reqPriority;
        rig.animTimeSeconds = 0.0;
        applyRigPose(rig);
        return true;
    }

    public Optional<String> getActiveAnimation(UUID hostId) {
        ActiveRig rig = hostId == null ? null : activeRigs.get(hostId);
        return rig == null ? Optional.empty() : Optional.ofNullable(rig.currentAnimation);
    }

    public boolean stopAnimation(Entity host) {
        if (host == null) {
            return false;
        }
        ActiveRig rig = activeRigs.get(host.getUniqueId());
        if (rig == null) {
            return false;
        }
        rig.currentAnimation = null;
        rig.currentPriority = BbAnimationEvaluator.AnimationPriority.IDLE;
        rig.blendFromPoses = null;
        rig.blendDurationSeconds = 0.0;
        rig.animTimeSeconds = 0.0;
        applyRigPose(rig);
        return true;
    }

    public boolean detachModel(Entity host) {
        return host != null && detachById(host.getUniqueId());
    }

    public boolean detachById(UUID hostId) {
        if (hostId == null) {
            return false;
        }
        ActiveRig removed = activeRigs.remove(hostId);
        if (removed == null) {
            return false;
        }
        for (DisplayHandle handle : removed.bones.values()) {
            try {
                handle.remove();
            } catch (Throwable ignored) {
                // Entity may already be gone during world unload/death.
            }
        }
        if (activeRigs.isEmpty()) {
            stopTickTask();
        }
        return true;
    }

    public Optional<Location> getAnchorLocation(Entity host, String anchorName) {
        if (host == null || anchorName == null || anchorName.isBlank()) {
            return Optional.empty();
        }
        ActiveRig rig = activeRigs.get(host.getUniqueId());
        if (rig == null) {
            return Optional.empty();
        }
        Optional<double[]> offset = BbAnimationEvaluator.evaluateAnchor(
            rig.model.document(),
            rig.model.definition().anchors(),
            anchorName,
            rig.currentAnimation,
            rig.animTimeSeconds
        );
        if (offset.isEmpty()) {
            return Optional.empty();
        }
        Location base = host.getLocation();
        if (base == null || base.getWorld() == null) {
            return Optional.empty();
        }
        double[] d = offset.get();
        double scale = rig.model.definition().scale();
        double yawRad = Math.toRadians(-base.getYaw());
        double rx = d[0] * Math.cos(yawRad) - d[2] * Math.sin(yawRad);
        double rz = d[0] * Math.sin(yawRad) + d[2] * Math.cos(yawRad);
        return Optional.of(base.clone().add(rx * scale, d[1] * scale, rz * scale));
    }

    public Optional<Location> getSeatAnchorLocation(Entity host) {
        return getAnchorLocation(host, "seat");
    }

    public Optional<Location> getShoulderAnchorLocation(Entity host) {
        return getAnchorLocation(host, "shoulder");
    }

    public boolean playStandaloneEmote(Player player, String animation) {
        if (player == null || animation == null || animation.isBlank()) {
            return false;
        }
        if (activeRigs.containsKey(player.getUniqueId())) {
            return playAnimation(player, animation);
        }
        for (CompiledModel model : models.values()) {
            if (model.definition().hasAnimation(animation)) {
                return attachModel(player, model.definition().id().asString())
                    && playAnimation(player, animation);
            }
        }
        return false;
    }

    public void tickAll(double deltaSeconds) {
        if (activeRigs.isEmpty()) {
            stopTickTask();
            return;
        }
        List<UUID> stale = new ArrayList<>();
        for (ActiveRig rig : activeRigs.values()) {
            if (rig.host == null || !rig.host.isValid() || (rig.host instanceof Player p && !p.isOnline())) {
                stale.add(rig.hostId);
                continue;
            }
            if (rig.currentAnimation != null) {
                rig.animTimeSeconds += deltaSeconds;
                var animDef = rig.model.document().animations().get(rig.currentAnimation);
                if (animDef != null
                    && animDef.loopMode() == BbModelDocument.LoopMode.ONCE
                    && animDef.lengthSeconds() > 0.0
                    && rig.animTimeSeconds > animDef.lengthSeconds()
                    && rig.baseAnimation != null
                    && !rig.baseAnimation.equalsIgnoreCase(rig.currentAnimation)) {
                    rig.currentAnimation = rig.baseAnimation;
                    rig.currentPriority = BbAnimationEvaluator.AnimationPriority.IDLE;
                    rig.animTimeSeconds = 0.0;
                    rig.blendFromPoses = null;
                    rig.blendDurationSeconds = 0.0;
                }
            }
            if (rig.blendFromPoses != null && rig.blendDurationSeconds > 0.0) {
                rig.blendElapsedSeconds += deltaSeconds;
                if (rig.blendElapsedSeconds >= rig.blendDurationSeconds) {
                    rig.blendFromPoses = null;
                    rig.blendDurationSeconds = 0.0;
                }
            }
            rig.tickCounter++;
            applyRigPose(rig);
        }
        for (UUID id : stale) {
            detachById(id);
        }
    }

    private final dev.mythicassets.core.bbmodel.PoseCache poseCache = new dev.mythicassets.core.bbmodel.PoseCache();

    public dev.mythicassets.core.bbmodel.PoseCache getPoseCache() {
        return poseCache;
    }

    public void shutdown() {
        stopTickTask();
        for (UUID id : new ArrayList<>(activeRigs.keySet())) {
            detachById(id);
        }
        models.clear();
        poseCache.clear();
    }

    public dev.mythicassets.paper.hook.BetterModelHook.Backend asFallbackBackend() {
        return new dev.mythicassets.paper.hook.BetterModelHook.Backend() {
            @Override
            public boolean isAvailable() {
                return !models.isEmpty();
            }

            @Override
            public boolean hasModel(String modelId) {
                return StandaloneModelEngine.this.hasModel(modelId);
            }

            @Override
            public boolean attachModel(Entity entity, String modelId) {
                return StandaloneModelEngine.this.attachModel(entity, modelId);
            }

            @Override
            public boolean detachModel(Entity entity) {
                return StandaloneModelEngine.this.detachModel(entity);
            }

            @Override
            public boolean playEntityAnimation(Entity entity, String animation) {
                return StandaloneModelEngine.this.playAnimation(entity, animation);
            }

            @Override
            public boolean stopEntityAnimation(Entity entity) {
                return StandaloneModelEngine.this.stopAnimation(entity);
            }

            @Override
            public boolean playPlayerEmote(Player player, String animation, boolean loop) {
                return StandaloneModelEngine.this.playStandaloneEmote(player, animation);
            }

            @Override
            public boolean stopPlayerEmote(Player player) {
                return StandaloneModelEngine.this.detachModel(player);
            }
        };
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        detachById(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        detachById(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        detachById(event.getPlayer().getUniqueId());
    }

    private void applyRigPose(ActiveRig rig) {
        int tickBucket = (int) Math.round(rig.animTimeSeconds * 20.0);
        Map<String, BbAnimationEvaluator.BonePose> poses = poseCache.getOrEvaluate(
            rig.model.definition().id().asString(),
            rig.currentAnimation,
            tickBucket,
            () -> BbAnimationEvaluator.evaluatePose(rig.model.document(), rig.currentAnimation, rig.animTimeSeconds)
        );
        if (rig.blendFromPoses != null && rig.blendDurationSeconds > 0.0) {
            double alpha = Math.min(1.0, rig.blendElapsedSeconds / rig.blendDurationSeconds);
            poses = BbAnimationEvaluator.blendPoses(rig.blendFromPoses, poses, alpha);
        }
        Location hostLoc = rig.host.getLocation();
        double scale = rig.model.definition().scale();
        for (Map.Entry<String, DisplayHandle> entry : rig.bones.entrySet()) {
            BbAnimationEvaluator.BonePose pose = poses.get(entry.getKey());
            if (pose != null && hostLoc != null) {
                entry.getValue().updateTransform(hostLoc, pose, scale);
            }
        }
    }

    private CompiledModel resolveModel(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String norm = rawKey.trim().toLowerCase(Locale.ROOT);
        CompiledModel exact = models.get(norm);
        if (exact != null) {
            return exact;
        }
        for (CompiledModel candidate : models.values()) {
            if (candidate.definition().id().path().equalsIgnoreCase(norm)) {
                return candidate;
            }
        }
        return null;
    }

    private void ensureTickTask() {
        if (tickTask != null || plugin == null) {
            return;
        }
        try {
            if (Bukkit.getServer() != null) {
                this.tickTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> tickAll(0.05), 1L, 1L);
            }
        } catch (Throwable ignored) {
            // Headless unit tests drive tickAll() directly.
        }
    }

    private void stopTickTask() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
    }

    private DisplayHandle spawnPaperItemDisplay(Entity host, String boneName, String itemModelKey, double scale) {
        Location loc = host.getLocation();
        if (loc == null || loc.getWorld() == null) {
            return null;
        }
        World world = loc.getWorld();
        ItemDisplay display = world.spawn(loc, ItemDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setGravity(false);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setTeleportDuration(1);
            entity.setInterpolationDuration(1);
            entity.getPersistentDataContainer().set(boneKey, PersistentDataType.STRING, boneName);

            ItemStack stack = new ItemStack(Material.PAPER);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                AssetId parsed = AssetId.parse(itemModelKey);
                meta.setItemModel(new NamespacedKey(parsed.namespace(), parsed.path()));
                stack.setItemMeta(meta);
            }
            entity.setItemStack(stack);
        });
        return new DisplayHandle() {
            @Override
            public void updateTransform(Location hostLocation, BbAnimationEvaluator.BonePose pose, double s) {
                if (!display.isValid() || hostLocation.getWorld() == null) {
                    return;
                }
                display.teleport(hostLocation);
                Transformation tx = computeDisplayTransformation(hostLocation, pose, s);
                display.setTransformation(tx);
                display.setBrightness(pose.emissive() ? new Display.Brightness(15, 15) : null);
            }

            @Override
            public void remove() {
                if (display.isValid()) {
                    display.remove();
                }
            }
        };
    }

    public static Transformation computeDisplayTransformation(
        Location hostLocation,
        BbAnimationEvaluator.BonePose pose,
        double scale
    ) {
        double[] tr = pose.translationBlocks();
        double[] rot = pose.rotationDegrees();
        double[] sc = pose.visible() ? pose.scale() : new double[] {0.0, 0.0, 0.0};
        Quaternionf leftRot = new Quaternionf().rotateYXZ(
            (float) Math.toRadians(-hostLocation.getYaw() + rot[1]),
            (float) Math.toRadians(rot[0]),
            (float) Math.toRadians(rot[2])
        );
        return new Transformation(
            new Vector3f((float) (tr[0] * scale), (float) (tr[1] * scale), (float) (tr[2] * scale)),
            leftRot,
            new Vector3f((float) (sc[0] * scale), (float) (sc[1] * scale), (float) (sc[2] * scale)),
            new Quaternionf()
        );
    }

    private static Map<String, Path> indexPackDirsByNamespace(Path packsDir) {
        Map<String, Path> map = new LinkedHashMap<>();
        if (!Files.isDirectory(packsDir)) {
            return map;
        }
        try (var stream = Files.list(packsDir)) {
            for (Path dir : stream.filter(Files::isDirectory).toList()) {
                String name = dir.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                Path packYml = dir.resolve("pack.yml");
                if (!Files.isRegularFile(packYml)) {
                    continue;
                }
                String ns = readNamespaceFast(packYml);
                if (ns != null && !ns.isBlank()) {
                    map.put(ns.trim().toLowerCase(Locale.ROOT), dir);
                }
            }
        } catch (IOException ignored) {
            return map;
        }
        return map;
    }

    private static String readNamespaceFast(Path packYml) {
        try {
            for (String line : Files.readAllLines(packYml, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("namespace:")) {
                    return trimmed.substring("namespace:".length()).trim().replace("\"", "").replace("'", "");
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }
}
