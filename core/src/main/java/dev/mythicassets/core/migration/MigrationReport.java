package dev.mythicassets.core.migration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Immutable reconciliation report summarizing a dry-run or live ItemsAdder runtime migration
 * across player inventories, containers, placed blocks, and spawned furniture, including
 * explicit scope limits, skipped chunks, and failure diagnostics.
 */
public record MigrationReport(
    boolean dryRun,
    String scope,
    int playersScanned,
    int chunksScanned,
    int chunksSkipped,
    boolean blockScanEnabled,
    int itemsScanned,
    int itemsConverted,
    int itemsUnmapped,
    int totalItemUnitsBefore,
    int totalItemUnitsAfter,
    int containersScanned,
    int blocksScanned,
    int blocksConverted,
    int blocksUnmapped,
    int blocksFailed,
    int furnitureScanned,
    int furnitureConverted,
    int furnitureUnmapped,
    int furnitureFailed,
    Map<String, Integer> mappedIdCounts,
    Map<String, Integer> unmappedIdCounts,
    List<String> failures,
    List<String> notes
) {
    public MigrationReport {
        scope = (scope == null || scope.isBlank()) ? "unspecified" : scope;
        mappedIdCounts = copySorted(mappedIdCounts);
        unmappedIdCounts = copySorted(unmappedIdCounts);
        failures = failures == null ? List.of() : List.copyOf(failures);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    /**
     * Backward-compatible constructor matching v0.5.0 signature.
     */
    public MigrationReport(
        boolean dryRun,
        int itemsScanned,
        int itemsConverted,
        int itemsUnmapped,
        int totalItemUnitsBefore,
        int totalItemUnitsAfter,
        int containersScanned,
        int blocksScanned,
        int blocksConverted,
        int blocksUnmapped,
        int furnitureScanned,
        int furnitureConverted,
        int furnitureUnmapped,
        Map<String, Integer> mappedIdCounts,
        Map<String, Integer> unmappedIdCounts,
        List<String> notes
    ) {
        this(
            dryRun, "unspecified", 0, 0, 0, true,
            itemsScanned, itemsConverted, itemsUnmapped,
            totalItemUnitsBefore, totalItemUnitsAfter,
            containersScanned,
            blocksScanned, blocksConverted, blocksUnmapped, 0,
            furnitureScanned, furnitureConverted, furnitureUnmapped, 0,
            mappedIdCounts, unmappedIdCounts, List.of(), notes
        );
    }

    public boolean isItemCountConserved() {
        return totalItemUnitsBefore == totalItemUnitsAfter;
    }

    public boolean hasFailures() {
        return blocksFailed > 0 || furnitureFailed > 0 || !failures.isEmpty();
    }

    public String formatSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append(dryRun ? "=== ItemsAdder Runtime Migration (DRY-RUN) ===" : "=== ItemsAdder Runtime Migration (APPLIED) ===").append('\n');
        sb.append("Scope: ").append(scope)
            .append(" | Players scanned: ").append(playersScanned)
            .append(" | Chunks: scanned=").append(chunksScanned)
            .append(", skipped=").append(chunksSkipped)
            .append(" (blockScan=").append(blockScanEnabled ? "enabled" : "disabled").append(")\n");
        sb.append("Items: scanned=").append(itemsScanned)
            .append(", converted=").append(itemsConverted)
            .append(", unmapped=").append(itemsUnmapped)
            .append(", units=").append(totalItemUnitsBefore).append("->").append(totalItemUnitsAfter)
            .append(isItemCountConserved() ? " (CONSERVED)" : " (MISMATCH!)").append('\n');
        sb.append("Containers scanned: ").append(containersScanned).append('\n');
        sb.append("Blocks: scanned=").append(blocksScanned)
            .append(", converted=").append(blocksConverted)
            .append(", unmapped=").append(blocksUnmapped)
            .append(", failed=").append(blocksFailed).append('\n');
        sb.append("Furniture: scanned=").append(furnitureScanned)
            .append(", converted=").append(furnitureConverted)
            .append(", unmapped=").append(furnitureUnmapped)
            .append(", failed=").append(furnitureFailed);
        if (!blockScanEnabled) {
            sb.append("\nWarning: Quét block đã đặt đang tắt — các custom block trong world chưa được chuyển đổi.");
        }
        if (scope.startsWith("world") || scope.startsWith("all")) {
            sb.append("\nWarning: Phạm vi chỉ gồm người chơi online và chunk đã nạp (unloaded chunks/offline players chưa quét). "
                + "/ma rollback chỉ khôi phục build resource pack; dữ liệu world/túi đồ cần bản sao lưu riêng.");
        }
        if (!mappedIdCounts.isEmpty()) {
            sb.append("\nMapped IDs: ").append(mappedIdCounts);
        }
        if (!unmappedIdCounts.isEmpty()) {
            sb.append("\nUnmapped IDs (left untouched): ").append(unmappedIdCounts);
        }
        if (!failures.isEmpty()) {
            sb.append("\nFailures (").append(failures.size()).append("):");
            for (String f : failures) {
                sb.append("\n  - ").append(f);
            }
        }
        if (!notes.isEmpty()) {
            sb.append("\nNotes (").append(notes.size()).append("):");
            for (String n : notes) {
                sb.append("\n  - ").append(n);
            }
        }
        return sb.toString();
    }

    private static Map<String, Integer> copySorted(Map<String, Integer> src) {
        if (src == null || src.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new TreeMap<>(src));
    }

    public static Builder builder(boolean dryRun) {
        return new Builder(dryRun);
    }

    public static final class Builder {
        private final boolean dryRun;
        private String scope = "unspecified";
        private int playersScanned;
        private int chunksScanned;
        private int chunksSkipped;
        private boolean blockScanEnabled = true;
        private int itemsScanned;
        private int itemsConverted;
        private int itemsUnmapped;
        private int totalItemUnitsBefore;
        private int totalItemUnitsAfter;
        private int containersScanned;
        private int blocksScanned;
        private int blocksConverted;
        private int blocksUnmapped;
        private int blocksFailed;
        private int furnitureScanned;
        private int furnitureConverted;
        private int furnitureUnmapped;
        private int furnitureFailed;
        private final Map<String, Integer> mappedIdCounts = new LinkedHashMap<>();
        private final Map<String, Integer> unmappedIdCounts = new LinkedHashMap<>();
        private final List<String> failures = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();

        private Builder(boolean dryRun) {
            this.dryRun = dryRun;
        }

        public Builder scope(String scope) {
            if (scope != null && !scope.isBlank()) {
                this.scope = scope;
            }
            return this;
        }

        public Builder blockScanEnabled(boolean enabled) {
            this.blockScanEnabled = enabled;
            return this;
        }

        public void recordPlayerScanned() {
            playersScanned++;
        }

        public void recordChunkScanned() {
            chunksScanned++;
        }

        public void recordChunkSkipped(String reason) {
            chunksSkipped++;
            if (reason != null && !reason.isBlank()) {
                notes.add("Chunk skipped: " + reason);
            }
        }

        public void recordContainerScanned() {
            containersScanned++;
        }

        public void recordUnits(int before, int after) {
            totalItemUnitsBefore += before;
            totalItemUnitsAfter += after;
        }

        public void recordItemConverted(String iaId, String maId, int amount) {
            itemsScanned++;
            itemsConverted++;
            mappedIdCounts.merge(iaId + " -> " + maId, amount, Integer::sum);
        }

        public void recordItemUnmapped(String iaId, int amount) {
            itemsScanned++;
            itemsUnmapped++;
            unmappedIdCounts.merge("item:" + iaId, amount, Integer::sum);
        }

        public void recordBlockConverted(String iaId, String maId) {
            blocksScanned++;
            blocksConverted++;
            mappedIdCounts.merge("block:" + iaId + " -> " + maId, 1, Integer::sum);
        }

        public void recordBlockUnmapped(String iaId) {
            blocksScanned++;
            blocksUnmapped++;
            unmappedIdCounts.merge("block:" + iaId, 1, Integer::sum);
        }

        public void recordBlockFailed(String iaId, String location, String reason) {
            blocksScanned++;
            blocksFailed++;
            failures.add("block:" + iaId + " @ " + location + " — " + reason);
        }

        public void recordFurnitureConverted(String iaId, String maId) {
            furnitureScanned++;
            furnitureConverted++;
            mappedIdCounts.merge("furniture:" + iaId + " -> " + maId, 1, Integer::sum);
        }

        public void recordFurnitureUnmapped(String iaId) {
            furnitureScanned++;
            furnitureUnmapped++;
            unmappedIdCounts.merge("furniture:" + iaId, 1, Integer::sum);
        }

        public void recordFurnitureFailed(String iaId, String location, String reason) {
            furnitureScanned++;
            furnitureFailed++;
            failures.add("furniture:" + iaId + " @ " + location + " — " + reason);
        }

        public void addNote(String note) {
            if (note != null && !note.isBlank()) {
                notes.add(note);
            }
        }

        public MigrationReport build() {
            return new MigrationReport(
                dryRun, scope, playersScanned, chunksScanned, chunksSkipped, blockScanEnabled,
                itemsScanned, itemsConverted, itemsUnmapped,
                totalItemUnitsBefore, totalItemUnitsAfter,
                containersScanned,
                blocksScanned, blocksConverted, blocksUnmapped, blocksFailed,
                furnitureScanned, furnitureConverted, furnitureUnmapped, furnitureFailed,
                mappedIdCounts, unmappedIdCounts, failures, notes
            );
        }
    }
}
