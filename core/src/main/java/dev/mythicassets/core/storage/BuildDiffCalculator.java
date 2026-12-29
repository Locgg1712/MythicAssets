package dev.mythicassets.core.storage;

import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.core.zip.DeterministicPackBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure Java diff calculator comparing two stored builds across logical registry definitions
 * (items, blocks, furniture, fonts, HUDs, sounds, equipment, recipes, loots), affected item
 * auto-updates, breaking removals, and archive entries by per-entry SHA-256.
 */
public final class BuildDiffCalculator {

    public record ItemChange(String id, List<String> changedFields, boolean triggersAutoUpdate) {
        public ItemChange {
            changedFields = changedFields == null ? List.of() : List.copyOf(changedFields);
        }
    }

    public record SectionDiff(List<String> added, List<String> removed, List<String> modified) {
        public SectionDiff {
            added = added == null ? List.of() : List.copyOf(added);
            removed = removed == null ? List.of() : List.copyOf(removed);
            modified = modified == null ? List.of() : List.copyOf(modified);
        }

        public boolean isEmpty() {
            return added.isEmpty() && removed.isEmpty() && modified.isEmpty();
        }
    }

    public record BuildDiff(
        String fromBuildId,
        String toBuildId,
        List<String> addedItems,
        List<String> removedItems,
        List<ItemChange> modifiedItems,
        Map<String, SectionDiff> sectionDiffs,
        List<String> addedFiles,
        List<String> removedFiles,
        List<String> modifiedFiles,
        long zipSizeDeltaBytes,
        List<String> breakingWarnings
    ) {
        public boolean hasChanges() {
            if (!addedItems.isEmpty() || !removedItems.isEmpty() || !modifiedItems.isEmpty()) {
                return true;
            }
            if (!addedFiles.isEmpty() || !removedFiles.isEmpty() || !modifiedFiles.isEmpty()) {
                return true;
            }
            for (SectionDiff sd : sectionDiffs.values()) {
                if (!sd.isEmpty()) {
                    return true;
                }
            }
            return false;
        }

        public String formatSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== Build Diff: ").append(fromBuildId == null ? "(none)" : fromBuildId)
                .append(" -> ").append(toBuildId).append(" ===\n");
            sb.append("ZIP delta: ").append(zipSizeDeltaBytes >= 0 ? "+" : "").append(zipSizeDeltaBytes)
                .append(" bytes (files: +").append(addedFiles.size())
                .append(" -").append(removedFiles.size())
                .append(" ~").append(modifiedFiles.size()).append(")\n");
            sb.append("Items: +").append(addedItems.size())
                .append(" -").append(removedItems.size())
                .append(" ~").append(modifiedItems.size());
            long autoUpdateCount = modifiedItems.stream().filter(ItemChange::triggersAutoUpdate).count();
            if (autoUpdateCount > 0) {
                sb.append(" (").append(autoUpdateCount).append(" sẽ kích hoạt auto-update)");
            }
            for (Map.Entry<String, SectionDiff> e : sectionDiffs.entrySet()) {
                SectionDiff sd = e.getValue();
                if (!sd.isEmpty()) {
                    sb.append("\n  ").append(e.getKey())
                        .append(": +").append(sd.added().size())
                        .append(" -").append(sd.removed().size())
                        .append(" ~").append(sd.modified().size());
                }
            }
            if (!removedItems.isEmpty()) {
                sb.append("\nRemoved items: ").append(limitList(removedItems, 10));
            }
            if (!modifiedItems.isEmpty()) {
                sb.append("\nModified items:");
                int shown = 0;
                for (ItemChange c : modifiedItems) {
                    if (shown >= 10) {
                        sb.append("\n  ... (+").append(modifiedItems.size() - shown).append(" more)");
                        break;
                    }
                    sb.append("\n  ~ ").append(c.id()).append(" ").append(c.changedFields())
                        .append(c.triggersAutoUpdate() ? " [auto-update]" : "");
                    shown++;
                }
            }
            if (!breakingWarnings.isEmpty()) {
                sb.append("\nWarnings (").append(breakingWarnings.size()).append("):");
                for (String w : breakingWarnings) {
                    sb.append("\n  ! ").append(w);
                }
            }
            return sb.toString();
        }
    }

    private BuildDiffCalculator() {
    }

    public static BuildDiff diff(BuildStore.StoredBuild from, BuildStore.StoredBuild to) throws IOException {
        Objects.requireNonNull(to, "to");
        AssetRegistrySnapshot oldSnap = from == null ? AssetRegistrySnapshot.empty() : from.snapshot();
        AssetRegistrySnapshot newSnap = to.snapshot();

        List<String> addedItems = new ArrayList<>();
        List<String> removedItems = new ArrayList<>();
        List<ItemChange> modifiedItems = new ArrayList<>();

        Set<String> allItemIds = new TreeSet<>();
        allItemIds.addAll(oldSnap.items().keySet());
        allItemIds.addAll(newSnap.items().keySet());
        for (String id : allItemIds) {
            ItemDefinition oldDef = oldSnap.items().get(id);
            ItemDefinition newDef = newSnap.items().get(id);
            if (oldDef == null) {
                addedItems.add(id);
            } else if (newDef == null) {
                removedItems.add(id);
            } else {
                List<String> changed = changedItemFields(oldDef, newDef);
                if (!changed.isEmpty()) {
                    boolean triggersAuto = !oldDef.contentFingerprint().equals(newDef.contentFingerprint());
                    modifiedItems.add(new ItemChange(id, changed, triggersAuto));
                }
            }
        }

        Map<String, SectionDiff> sections = new LinkedHashMap<>();
        sections.put("blocks", diffMap(oldSnap.blocks(), newSnap.blocks()));
        sections.put("furniture", diffMap(oldSnap.furniture(), newSnap.furniture()));
        sections.put("font_images", diffMap(oldSnap.fontImages(), newSnap.fontImages()));
        sections.put("huds", diffMap(oldSnap.huds(), newSnap.huds()));
        sections.put("sounds", diffMap(oldSnap.sounds(), newSnap.sounds()));
        sections.put("equipment", diffMap(oldSnap.equipment(), newSnap.equipment()));
        sections.put("recipes", diffMap(oldSnap.recipes(), newSnap.recipes()));
        sections.put("loots", diffMap(oldSnap.loots(), newSnap.loots()));
        sections.put("effects", diffMap(oldSnap.effects(), newSnap.effects()));
        SectionDiff bossDiff = diffMap(oldSnap.bosses(), newSnap.bosses());
        SectionDiff emoteDiff = diffMap(oldSnap.emotes(), newSnap.emotes());
        SectionDiff cosmeticDiff = diffMap(oldSnap.cosmetics(), newSnap.cosmetics());
        SectionDiff petDiff = diffMap(oldSnap.pets(), newSnap.pets());
        SectionDiff mountDiff = diffMap(oldSnap.mounts(), newSnap.mounts());
        SectionDiff modelDiff = diffMap(oldSnap.models(), newSnap.models());
        SectionDiff entityDiff = diffMap(oldSnap.entities(), newSnap.entities());
        sections.put("bosses", bossDiff);
        sections.put("emotes", emoteDiff);
        sections.put("cosmetics", cosmeticDiff);
        sections.put("pets", petDiff);
        sections.put("mounts", mountDiff);
        sections.put("models", modelDiff);
        sections.put("entities", entityDiff);

        List<String> breaking = new ArrayList<>();
        Set<String> removedSet = new TreeSet<>(removedItems);
        if (!removedItems.isEmpty()) {
            breaking.add(removedItems.size() + " item bị xóa khỏi registry (người chơi vẫn giữ bản cũ trong túi).");
        }
        if (!emoteDiff.removed().isEmpty()) {
            breaking.add(emoteDiff.removed().size() + " emote bị xóa (quyền mở khóa vẫn được giữ để admin đối chiếu).");
        }
        if (!cosmeticDiff.removed().isEmpty()) {
            breaking.add(cosmeticDiff.removed().size() + " cosmetic bị xóa (quyền mở khóa vẫn được giữ để admin đối chiếu).");
        }
        if (!petDiff.removed().isEmpty()) {
            breaking.add(petDiff.removed().size() + " pet bị xóa (quyền sở hữu, tên và biến thể vẫn được giữ).");
        }
        if (!mountDiff.removed().isEmpty()) {
            breaking.add(mountDiff.removed().size() + " mount bị xóa (quyền sở hữu thú cưỡi vẫn được giữ).");
        }
        if (!modelDiff.removed().isEmpty()) {
            breaking.add(modelDiff.removed().size() + " model Blockbench bị xóa: " + modelDiff.removed());
        }
        if (!entityDiff.removed().isEmpty()) {
            breaking.add(entityDiff.removed().size() + " custom entity bị xóa: " + entityDiff.removed());
        }
        for (CustomBlockDefinition blk : newSnap.blocks().values()) {
            if (removedSet.contains(blk.itemId().asString())) {
                breaking.add("Block '" + blk.id() + "' tham chiếu item đã bị xóa: " + blk.itemId());
            }
        }
        for (FurnitureDefinition furn : newSnap.furniture().values()) {
            if (removedSet.contains(furn.itemId().asString())) {
                breaking.add("Furniture '" + furn.id() + "' tham chiếu item đã bị xóa: " + furn.itemId());
            }
        }
        for (RecipeDefinition rec : newSnap.recipes().values()) {
            if (rec.result() != null && removedSet.contains(rec.result())) {
                breaking.add("Recipe '" + rec.id() + "' tạo ra item đã bị xóa: " + rec.result());
            }
        }
        for (LootTableDefinition loot : newSnap.loots().values()) {
            loot.drops().forEach(drop -> {
                if (removedSet.contains(drop.item())) {
                    breaking.add("Loot '" + loot.id() + "' rơi item đã bị xóa: " + drop.item());
                }
            });
        }
        for (BossDefinition boss : newSnap.bosses().values()) {
            if (boss.ritual() != null && boss.ritual().catalystItemId() != null
                && removedSet.contains(boss.ritual().catalystItemId().asString())) {
                breaking.add("Boss '" + boss.id() + "' cần vật phẩm triệu hồi đã bị xóa: " + boss.ritual().catalystItemId());
            }
            for (BossDefinition.RewardItemSpec ri : boss.rewards().items()) {
                if (removedSet.contains(ri.itemId())) {
                    breaking.add("Boss '" + boss.id() + "' thưởng item đã bị xóa: " + ri.itemId());
                }
            }
        }
        for (CosmeticDefinition cos : newSnap.cosmetics().values()) {
            if (removedSet.contains(cos.itemId().asString())) {
                breaking.add("Cosmetic '" + cos.id() + "' tham chiếu item đã bị xóa: " + cos.itemId());
            }
        }

        // Compare ZIP entries by per-entry SHA-256
        Map<String, String> oldHashes = from == null ? Map.of() : hashZipEntries(from.zipPath());
        Map<String, String> newHashes = hashZipEntries(to.zipPath());
        List<String> addedFiles = new ArrayList<>();
        List<String> removedFiles = new ArrayList<>();
        List<String> modifiedFiles = new ArrayList<>();
        Set<String> allFiles = new TreeSet<>();
        allFiles.addAll(oldHashes.keySet());
        allFiles.addAll(newHashes.keySet());
        for (String path : allFiles) {
            String oh = oldHashes.get(path);
            String nh = newHashes.get(path);
            if (oh == null) {
                addedFiles.add(path);
            } else if (nh == null) {
                removedFiles.add(path);
            } else if (!oh.equals(nh)) {
                modifiedFiles.add(path);
            }
        }

        long fromSize = from == null ? 0L : from.manifest().zipSizeBytes();
        long delta = to.manifest().zipSizeBytes() - fromSize;

        return new BuildDiff(
            from == null ? null : from.buildId(),
            to.buildId(),
            List.copyOf(addedItems),
            List.copyOf(removedItems),
            List.copyOf(modifiedItems),
            Map.copyOf(sections),
            List.copyOf(addedFiles),
            List.copyOf(removedFiles),
            List.copyOf(modifiedFiles),
            delta,
            List.copyOf(breaking)
        );
    }

    private static List<String> changedItemFields(ItemDefinition a, ItemDefinition b) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(a.material(), b.material())) changed.add("material");
        if (!Objects.equals(a.displayName(), b.displayName())) changed.add("displayName");
        if (!Objects.equals(a.lore(), b.lore())) changed.add("lore");
        if (!Objects.equals(a.texture(), b.texture())) changed.add("texture");
        if (!Objects.equals(a.model(), b.model())) changed.add("model");
        if (!Objects.equals(a.itemModelKey(), b.itemModelKey())) changed.add("itemModelKey");
        if (!Objects.equals(a.modelAssetKey(), b.modelAssetKey())) changed.add("modelAssetKey");
        if (!Objects.equals(a.customModelData(), b.customModelData())) changed.add("customModelData");
        if (!Objects.equals(a.maxDurability(), b.maxDurability())) changed.add("maxDurability");
        if (a.unbreakable() != b.unbreakable()) changed.add("unbreakable");
        if (a.glow() != b.glow()) changed.add("glow");
        if (a.hideFlags() != b.hideFlags()) changed.add("hideFlags");
        if (!Objects.equals(a.dyeColor(), b.dyeColor())) changed.add("dyeColor");
        if (!Objects.equals(a.enchantments(), b.enchantments())) changed.add("enchantments");
        if (!Objects.equals(a.attributes(), b.attributes())) changed.add("attributes");
        if (!Objects.equals(a.food(), b.food())) changed.add("food");
        if (!Objects.equals(a.equipment(), b.equipment())) changed.add("equipment");
        if (!Objects.equals(a.behaviors(), b.behaviors())) changed.add("behaviors");
        if (!Objects.equals(a.graphics(), b.graphics())) changed.add("graphics");
        if (!Objects.equals(a.components(), b.components())) changed.add("components");
        return changed;
    }

    private static <V> SectionDiff diffMap(Map<String, V> oldMap, Map<String, V> newMap) {
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> modified = new ArrayList<>();
        Set<String> keys = new TreeSet<>();
        keys.addAll(oldMap.keySet());
        keys.addAll(newMap.keySet());
        for (String key : keys) {
            V ov = oldMap.get(key);
            V nv = newMap.get(key);
            if (ov == null) {
                added.add(key);
            } else if (nv == null) {
                removed.add(key);
            } else if (!Objects.equals(ov, nv)) {
                modified.add(key);
            }
        }
        return new SectionDiff(added, removed, modified);
    }

    private static Map<String, String> hashZipEntries(Path zipPath) throws IOException {
        Map<String, String> map = new TreeMap<>();
        try (ZipFile zf = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                try (InputStream in = zf.getInputStream(entry)) {
                    byte[] bytes = in.readAllBytes();
                    map.put(entry.getName(), DeterministicPackBuilder.digestHex("SHA-256", bytes));
                }
            }
        }
        return map;
    }

    private static String limitList(List<String> items, int max) {
        if (items.size() <= max) {
            return String.join(", ", items);
        }
        return String.join(", ", items.subList(0, max)) + " ... (+" + (items.size() - max) + ")";
    }
}
