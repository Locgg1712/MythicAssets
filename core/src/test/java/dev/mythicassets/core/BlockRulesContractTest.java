package dev.mythicassets.core;

import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.block.BlockLootCalculator.DropRoll;
import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.BlockToolSpec;
import dev.mythicassets.core.model.CustomBlockDefinition;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@Tag("contract")
class BlockRulesContractTest {
    @Test
    void explicitDenialsWinRegardlessOfCaseOrderOrWildcards() {
        assertFalse(WorldRuleMatcher.matches(" PVP_END ", List.of("*", "!pvp_*")));
        assertFalse(WorldRuleMatcher.matches("pvp_end", List.of("!*_end", "PVP_END")));
        assertTrue(WorldRuleMatcher.matches("survival", List.of("!pvp")));
        assertFalse(WorldRuleMatcher.matches("pvp", List.of("!pvp")));
        assertFalse(WorldRuleMatcher.isAllowed(" FARM_END ", List.of("farm_*"), List.of("!*_End")));
        assertFalse(WorldRuleMatcher.isAllowed("lobby", List.of("lobby"), List.of("*")));
        assertTrue(WorldRuleMatcher.isAllowed("farm", List.of(" FARM "), List.of("farm_end")));
    }

    @Test
    void absentRulesAndBlankEntriesAreIgnoredButPositiveRulesRestrict() {
        var blanks = Arrays.asList(null, " ");
        assertTrue(WorldRuleMatcher.matches(null, null));
        assertTrue(WorldRuleMatcher.matches(null, List.of()));
        assertTrue(WorldRuleMatcher.isAllowed(null, null, null));
        assertTrue(WorldRuleMatcher.isAllowed(null, blanks, blanks));
        assertTrue(WorldRuleMatcher.isAllowed("ice_end", List.of("*_end"), List.of()));
        assertFalse(WorldRuleMatcher.isAllowed("ice_end2", List.of("*_end"), List.of()));
        assertFalse(WorldRuleMatcher.matches("superfarm", List.of("farm*")));
        assertTrue(WorldRuleMatcher.matches("farm", List.of("farm*")));
        assertFalse(WorldRuleMatcher.matches("farm_2", List.of("farm")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"AXE", "SHOVEL", "SWORD", "HOE", "PICKAXE"})
    void tierThresholdIsInclusiveAndWorksWithNamespacedTools(String tool) {
        var rule = new BlockToolSpec(tool, "STONE", true);
        assertTrue(BlockLootCalculator.matchesTool(rule, " minecraft:stone_" + tool + " "));
        assertFalse(BlockLootCalculator.matchesTool(rule, "GOLDEN_" + tool));
        assertFalse(BlockLootCalculator.matchesTool(rule, "STONE"));
    }

    @Test
    void handAndUntieredToolsRespectExplicitRestrictions() {
        assertTrue(BlockLootCalculator.matchesTool(new BlockToolSpec(null, null, null), null));
        var iron = new BlockToolSpec("ANY", "IRON", true);
        assertFalse(BlockLootCalculator.matchesTool(iron, " "));
        assertFalse(BlockLootCalculator.matchesTool(iron, "minecraft:air"));
        assertFalse(BlockLootCalculator.matchesTool(iron, "SHEARS"));
        assertTrue(BlockLootCalculator.matchesTool(iron, "IRON_AXE"));
        assertTrue(BlockLootCalculator.matchesTool(new BlockToolSpec("BRUSH", null, null), "brush"));
        assertFalse(BlockLootCalculator.matchesTool(new BlockToolSpec("AXE", "UNKNOWN", true), "IRON_AXE"));
    }

    @Test
    void fortuneRoundsHalfUpAndIgnoresNonPositiveModifiers() {
        assertEquals(5, BlockLootCalculator.applyFortune(3, 1, 0.5));
        assertEquals(0, BlockLootCalculator.applyFortune(0, 2, 0.5));
        assertEquals(-2, BlockLootCalculator.applyFortune(-2, 2, 0.5));
        assertEquals(2, BlockLootCalculator.applyFortune(2, -1, 0.5));
        assertEquals(2, BlockLootCalculator.applyFortune(2, 3, 0));
        assertEquals(2, BlockLootCalculator.applyFortune(2, 3, -0.5));
    }

    private static CustomBlockDefinition ore(boolean dropSelf, AssetId customDrop, BlockDropSpec... table) {
        return new CustomBlockDefinition(AssetId.parse("demo:ore"), AssetId.parse("demo:block_item"),
            "BARRIER", null, null, 1, 0, dropSelf, customDrop, null, null, "pack.yml", null, List.of(table));
    }

    @Test
    void explicitDropOverridesSelfButSilkTouchRestoresTheOriginalItem() {
        var ore = ore(true, AssetId.parse("demo:gem"));
        assertEquals(List.of(new DropRoll("demo:gem", 2)), BlockLootCalculator.computeDrops(ore, 2, 0, 0.5, null));
        assertEquals(List.of(new DropRoll("demo:gem", 1)), BlockLootCalculator.computeDrops(ore, 0, 0, 0.5, null));
        assertEquals(List.of(new DropRoll("demo:block_item", 1)), BlockLootCalculator.computeDrops(ore, 2, 1, 0.5, null));
        assertTrue(BlockLootCalculator.computeDrops(ore(false, null), 0, 0, 0.5, null).isEmpty());
        assertTrue(BlockLootCalculator.computeDrops(null, 0, 0, 0.5, null).isEmpty());
    }

    @Test
    void guaranteedFixedDropsDoNotConsumeTheNextRandomRoll() {
        var table = ore(false, null, new BlockDropSpec("demo:fixed", 1, 1, 1, false, false));
        var seed = new Random(42);
        assertEquals(List.of(new DropRoll("demo:fixed", 1)), BlockLootCalculator.computeDrops(table, 0, 0, 0.5, seed));
        assertEquals(new Random(42).nextLong(), seed.nextLong());
    }

    @Test
    void explicitTableCanReachUpperBoundAndSkipsSilkOnlyEntries() {
        var ore = ore(false, null,
            new BlockDropSpec("demo:silk", 1, 1, 1, false, true),
            new BlockDropSpec("demo:rare", 1, 1, 0.25, false, false),
            new BlockDropSpec("demo:gem", 2, 4, 0.75, true, false));
        Random rolls = new Random(0) {
            @Override public double nextDouble() { return 0.5; }
            @Override public int nextInt(int bound) { return bound - 1; }
        };
        assertEquals(List.of(new DropRoll("demo:gem", 6)), BlockLootCalculator.computeDrops(ore, 1, 0, 0.5, rolls));
    }
}
