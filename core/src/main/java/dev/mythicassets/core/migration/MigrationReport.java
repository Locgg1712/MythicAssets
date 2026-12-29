package dev.mythicassets.core.migration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Immutable reconciliation report summarizing a dry-run or live ItemsAdder runtime migration
 * across player inventories, containers, placed blocks, and spawned furniture.
 */
public record MigrationReport(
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
    public MigrationReport {
        mappedIdCounts = copySorted(mappedIdCounts);
        unmappedIdCounts = copySorted(unmappedIdCounts);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    public boolean isItemCountConserved() {
        return totalItemUnitsBefore == totalItemUnitsAfter;
    }

    public String formatSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append(dryRun ? "=== ItemsAdder Runtime Migration (DRY-RUN) ===" : "=== ItemsAdder Runtime Migration (APPLIED) ===").append('\n');
        sb.append("Items: scanned=").append(itemsScanned)
            .append(", converted=").append(itemsConverted)
            .append(", unmapped=").append(itemsUnmapped)
            .append(", units=").append(totalItemUnitsBefore).append("->").append(totalItemUnitsAfter)
            .append(isItemCountConserved() ? " (CONSERVED)" : " (MISMATCH!)").append('\n');
        sb.append("Containers scanned: ").append(containersScanned).append('\n');
        sb.append("Blocks: scanned=").append(blocksScanned)
            .append(", converted=").append(blocksConverted)
            .append(", unmapped=").append(blocksUnmapped).append('\n');
        sb.append("Furniture: scanned=").append(furnitureScanned)
            .append(", converted=").append(furnitureConverted)
            .append(", unmapped=").append(furnitureUnmapped);
        if (!mappedIdCounts.isEmpty()) {
            sb.append("\nMapped IDs: ").append(mappedIdCounts);
        }
        if (!unmappedIdCounts.isEmpty()) {
            sb.append("\nUnmapped IDs (left untouched): ").append(unmappedIdCounts);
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
        private int itemsScanned;
        private int itemsConverted;
        private int itemsUnmapped;
        private int totalItemUnitsBefore;
        private int totalItemUnitsAfter;
        private int containersScanned;
        private int blocksScanned;
        private int blocksConverted;
        private int blocksUnmapped;
        private int furnitureScanned;
        private int furnitureConverted;
        private int furnitureUnmapped;
        private final Map<String, Integer> mappedIdCounts = new LinkedHashMap<>();
        private final Map<String, Integer> unmappedIdCounts = new LinkedHashMap<>();
        private final List<String> notes = new ArrayList<>();

        private Builder(boolean dryRun) {
            this.dryRun = dryRun;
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

        public void addNote(String note) {
            if (note != null && !note.isBlank()) {
                notes.add(note);
            }
        }

        public MigrationReport build() {
            return new MigrationReport(
                dryRun,
                itemsScanned, itemsConverted, itemsUnmapped,
                totalItemUnitsBefore, totalItemUnitsAfter,
                containersScanned,
                blocksScanned, blocksConverted, blocksUnmapped,
                furnitureScanned, furnitureConverted, furnitureUnmapped,
                mappedIdCounts, unmappedIdCounts, notes
            );
        }
    }
}
