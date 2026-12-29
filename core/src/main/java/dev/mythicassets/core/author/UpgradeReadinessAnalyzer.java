package dev.mythicassets.core.author;

import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java upgrade readiness reviewer implementing the structured release review
 * buckets described in {@code docs/KE-HOACH-CAI-TIEN.md} §14:
 * ready, needs preview, blocking, and unverified.
 */
public final class UpgradeReadinessAnalyzer {

    public record UpgradeReadinessReport(
        String fromBuildId,
        String toBuildId,
        List<String> ready,
        List<String> needsPreview,
        List<String> blocking,
        List<String> unverified
    ) {
        public UpgradeReadinessReport {
            ready = ready == null ? List.of() : List.copyOf(ready);
            needsPreview = needsPreview == null ? List.of() : List.copyOf(needsPreview);
            blocking = blocking == null ? List.of() : List.copyOf(blocking);
            unverified = unverified == null ? List.of() : List.copyOf(unverified);
        }

        public boolean hasBlockers() {
            return !blocking.isEmpty();
        }

        public String formatSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== Duyệt bản cập nhật: ")
                .append(fromBuildId == null ? "(none)" : fromBuildId)
                .append(" -> ").append(toBuildId).append(" ===");
            appendSection(sb, "Có thể áp dụng", ready);
            appendSection(sb, "Cần xem thử", needsPreview);
            appendSection(sb, "Đang chặn phát hành", blocking);
            appendSection(sb, "Chưa xác nhận", unverified);
            return sb.toString();
        }

        private static void appendSection(StringBuilder sb, String title, List<String> entries) {
            sb.append("\n").append(title).append(" (").append(entries.size()).append("):");
            if (entries.isEmpty()) {
                sb.append("\n  - (không có)");
                return;
            }
            for (String e : entries) {
                sb.append("\n  - ").append(e);
            }
        }
    }

    private UpgradeReadinessAnalyzer() {
    }

    public static UpgradeReadinessReport analyze(
        BuildDiffCalculator.BuildDiff diff,
        AssetRegistrySnapshot newSnap,
        PlayerWardrobeStore wardrobeStore,
        PetCollectionStore petStore
    ) {
        List<String> ready = new ArrayList<>();
        List<String> needsPreview = new ArrayList<>();
        List<String> blocking = new ArrayList<>();
        List<String> unverified = new ArrayList<>();

        if (diff != null) {
            if (!diff.addedItems().isEmpty()) {
                ready.add("Thêm " + diff.addedItems().size() + " item mới.");
            }
            long keptIdModified = diff.modifiedItems().size();
            if (keptIdModified > 0) {
                ready.add(keptIdModified + " item được cập nhật giữ nguyên ID.");
                for (BuildDiffCalculator.ItemChange ic : diff.modifiedItems()) {
                    if (ic.changedFields().contains("model") || ic.changedFields().contains("texture")
                        || ic.changedFields().contains("graphics") || ic.changedFields().contains("equipment")) {
                        needsPreview.add("Kiểm tra hiển thị model/texture của item '" + ic.id() + "' (" + ic.changedFields() + ").");
                    }
                }
            }
            summarizeSection(diff, "effects", "effect", ready, needsPreview, false);
            summarizeSection(diff, "cosmetics", "cosmetic", ready, needsPreview, true);
            summarizeSection(diff, "emotes", "emote", ready, needsPreview, true);
            summarizeSection(diff, "bosses", "boss", ready, needsPreview, true);
            summarizeSection(diff, "pets", "pet", ready, needsPreview, true);
            summarizeSection(diff, "mounts", "mount", ready, needsPreview, true);
            summarizeSection(diff, "models", "model", ready, needsPreview, true);
            summarizeSection(diff, "entities", "entity", ready, needsPreview, true);

            blocking.addAll(diff.breakingWarnings());
        }

        if (newSnap != null) {
            for (BossDefinition boss : newSnap.bosses().values()) {
                if (boss.attacks().isEmpty() && boss.fallbackMobType() != null) {
                    blocking.add("Boss '" + boss.id() + "' thiếu đòn đánh có telegraph khi dùng fallback mob.");
                }
            }
            for (dev.mythicassets.core.model.BbModelDefinition model : newSnap.models().values()) {
                if (!model.unsupportedWarnings().isEmpty()) {
                    needsPreview.add("Model '" + model.id() + "' có " + model.unsupportedWarnings().size()
                        + " thành phần chưa hỗ trợ cần kiểm tra: " + model.unsupportedWarnings().get(0));
                }
                if (!model.animationNames().isEmpty() && !model.hasAnimation(model.defaultAnimation())) {
                    blocking.add("Model '" + model.id() + "' thiếu hoạt ảnh mặc định '" + model.defaultAnimation() + "'.");
                }
            }
            for (var metaEntry : newSnap.packMeta().entrySet()) {
                var meta = metaEntry.getValue();
                if (meta != null && meta.standaloneReady()) {
                    ready.add("Pack '" + metaEntry.getKey() + "' sẵn sàng chạy độc lập ("
                        + meta.formatDependencySummary() + ").");
                }
            }
        }

        if (wardrobeStore != null) {
            var audit = wardrobeStore.findMissingAfterUpgrade(newSnap);
            if (audit.hasMissing()) {
                blocking.add("Wardrobe có " + audit.affectedProfiles() + " hồ sơ bị thiếu ID sau nâng cấp (emotes="
                    + audit.missingEmotes() + ", cosmetics=" + audit.missingCosmetics()
                    + "). Dùng /ma wardrobe remap để ánh xạ thay thế.");
            }
        }
        if (petStore != null) {
            var petAudit = petStore.findMissingAfterUpgrade(newSnap);
            if (petAudit.hasMissing()) {
                blocking.add("Bộ sưu tập pet có " + petAudit.affectedProfiles() + " hồ sơ bị thiếu ID: " + petAudit.missingPets());
            }
        }

        unverified.add("Dữ liệu túi đồ người chơi ngoại tuyến và các chunk chưa nạp chưa được đối chiếu.");
        unverified.add("Hiển thị thị giác trên client vanilla và hoạt ảnh BetterModel/MythicMobs cần kiểm thử trực tiếp.");

        return new UpgradeReadinessReport(
            diff == null ? null : diff.fromBuildId(),
            diff == null ? "unknown" : diff.toBuildId(),
            ready,
            needsPreview,
            blocking,
            unverified
        );
    }

    /**
     * Checks whether a partial release selecting only {@code selectedSections} references
     * modified, added, or removed assets in unselected shared sections (§14).
     */
    public static List<String> checkPartialReleaseCoupling(
        AssetRegistrySnapshot oldSnap,
        AssetRegistrySnapshot newSnap,
        java.util.Set<String> selectedSections
    ) {
        if (newSnap == null || selectedSections == null || selectedSections.isEmpty()) {
            return List.of();
        }
        AssetRegistrySnapshot base = oldSnap == null ? AssetRegistrySnapshot.empty() : oldSnap;
        List<String> warnings = new ArrayList<>();
        if (selectedSections.contains("cosmetics") && !selectedSections.contains("items")) {
            for (var cos : newSnap.cosmetics().values()) {
                String itemId = cos.itemId().asString();
                if (!java.util.Objects.equals(base.items().get(itemId), newSnap.items().get(itemId))) {
                    warnings.add("Cosmetic '" + cos.id() + "' dùng chung item '" + itemId
                        + "' đã thay đổi nhưng mục 'items' chưa được chọn phát hành cùng.");
                }
            }
        }
        if (selectedSections.contains("entities") && !selectedSections.contains("models")) {
            for (var ent : newSnap.entities().values()) {
                if (ent.modelId() != null
                    && !java.util.Objects.equals(base.models().get(ent.modelId()), newSnap.models().get(ent.modelId()))) {
                    warnings.add("Entity '" + ent.id() + "' dùng chung model '" + ent.modelId()
                        + "' đã thay đổi nhưng mục 'models' chưa được chọn phát hành cùng.");
                }
            }
        }
        if (selectedSections.contains("bosses") && !selectedSections.contains("effects")) {
            for (var boss : newSnap.bosses().values()) {
                for (var atk : boss.attacks()) {
                    String fx = atk.telegraphEffect();
                    if (fx != null && !java.util.Objects.equals(base.effects().get(fx), newSnap.effects().get(fx))) {
                        warnings.add("Boss '" + boss.id() + "' dùng chung effect '" + fx
                            + "' đã thay đổi nhưng mục 'effects' chưa được chọn phát hành cùng.");
                    }
                }
            }
        }
        return List.copyOf(warnings);
    }

    private static void summarizeSection(
        BuildDiffCalculator.BuildDiff diff,
        String sectionKey,
        String label,
        List<String> ready,
        List<String> needsPreview,
        boolean previewOnModify
    ) {
        BuildDiffCalculator.SectionDiff sd = diff.sectionDiffs().get(sectionKey);
        if (sd == null || sd.isEmpty()) {
            return;
        }
        if (!sd.added().isEmpty()) {
            ready.add("Thêm " + sd.added().size() + " " + label + " mới: " + sd.added());
        }
        if (!sd.modified().isEmpty()) {
            if (previewOnModify) {
                needsPreview.add("Cần xem thử " + sd.modified().size() + " " + label + " thay đổi: " + sd.modified());
            } else {
                ready.add("Cập nhật " + sd.modified().size() + " " + label + ": " + sd.modified());
            }
        }
    }
}
