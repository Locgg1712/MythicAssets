package dev.mythicassets.core;

import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.emoji.FontReplacer;
import dev.mythicassets.core.emoji.SpaceFont;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.BlockToolSpec;
import dev.mythicassets.core.model.CustomBlockDefinition;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class BlockLootAndEmojiTest {

    @Test
    void fontReplacerHandlesAllShortcodePositionsAndOffsets() {
        FontReplacer replacer = new EmojiReplacer(Map.of(
            "demo:star", "\uE001",
            "demo:heart", "\uE002",
            "other:star", "\uE003"
        ));

        // Start
        assertEquals("\uE002 hello", replacer.replace(":heart: hello"));
        // Middle
        assertEquals("say \uE002 now", replacer.replace("say :heart: now"));
        // End
        assertEquals("wow \uE001", replacer.replace("wow :demo:star:"));
        // Multiple emojis in one string
        assertEquals("\uE002 + \uE001 + \uE003", replacer.replace(":heart: + :demo:star: + :other:star:"));
        // No emoji
        assertEquals("plain text without shortcodes", replacer.replace("plain text without shortcodes"));
        // Ambiguous / unknown shortcode preserved
        assertEquals(":star: and :unknown_emoji:", replacer.replace(":star: and :unknown_emoji:"));
        // Space offsets
        assertEquals("A" + SpaceFont.shift(-8) + "B" + SpaceFont.shift(16) + "C",
            replacer.replace("A:space_-8:B:offset_16:C"));
    }

    @Test
    void blockToolMatcherHandlesTypesTiersAndCopperTools() {
        BlockToolSpec ironPick = new BlockToolSpec("PICKAXE", "IRON", true);
        assertTrue(BlockLootCalculator.matchesTool(ironPick, "IRON_PICKAXE"));
        assertTrue(BlockLootCalculator.matchesTool(ironPick, "minecraft:diamond_pickaxe"));
        assertTrue(BlockLootCalculator.matchesTool(ironPick, "NETHERITE_PICKAXE"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, "COPPER_PICKAXE"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, "STONE_PICKAXE"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, "WOODEN_PICKAXE"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, "GOLDEN_PICKAXE"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, "IRON_AXE"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, "AIR"));
        assertFalse(BlockLootCalculator.matchesTool(ironPick, null));

        BlockToolSpec stonePick = new BlockToolSpec("PICKAXE", "STONE", true);
        assertTrue(BlockLootCalculator.matchesTool(stonePick, "COPPER_PICKAXE"));
        assertTrue(BlockLootCalculator.matchesTool(stonePick, "STONE_PICKAXE"));
        assertFalse(BlockLootCalculator.matchesTool(stonePick, "WOODEN_PICKAXE"));

        BlockToolSpec shears = new BlockToolSpec("SHEARS", "ANY", false);
        assertTrue(BlockLootCalculator.matchesTool(shears, "SHEARS"));
        assertFalse(BlockLootCalculator.matchesTool(shears, "IRON_SWORD"));

        assertTrue(BlockLootCalculator.matchesTool(null, "AIR"));
    }

    @Test
    void computeDropsSupportsFortuneSilkTouchAndChanceTables() {
        CustomBlockDefinition ore = new CustomBlockDefinition(
            AssetId.parse("demo:ruby_ore"),
            AssetId.parse("demo:ruby_ore_item"),
            "BARRIER",
            null,
            null,
            3.0,
            0,
            true,
            null,
            null,
            null,
            "pack.yml",
            new BlockToolSpec("PICKAXE", "IRON", true),
            List.of(
                new BlockDropSpec("demo:ruby", 2, 2, 1.0, true, false),
                new BlockDropSpec("demo:dust", 1, 1, 1.0, false, false),
                new BlockDropSpec("demo:never", 1, 1, 0.0, true, false)
            )
        );

        // Fortune 0: base amounts
        List<BlockLootCalculator.DropRoll> f0 = BlockLootCalculator.computeDrops(ore, 0, 0, 0.5, new Random(1));
        assertEquals(List.of(
            new BlockLootCalculator.DropRoll("demo:ruby", 2),
            new BlockLootCalculator.DropRoll("demo:dust", 1)
        ), f0);

        // Fortune 2: 2 * (1 + 2 * 0.5) = 4, dust unaffected
        List<BlockLootCalculator.DropRoll> f2 = BlockLootCalculator.computeDrops(ore, 2, 0, 0.5, new Random(1));
        assertEquals(List.of(
            new BlockLootCalculator.DropRoll("demo:ruby", 4),
            new BlockLootCalculator.DropRoll("demo:dust", 1)
        ), f2);

        // Fortune 3: 2 * (1 + 3 * 0.5) = 5
        assertEquals(5, BlockLootCalculator.applyFortune(2, 3, 0.5));

        // Silk Touch overrides drops[] and drops block item itself
        List<BlockLootCalculator.DropRoll> silk = BlockLootCalculator.computeDrops(ore, 3, 1, 0.5, new Random(1));
        assertEquals(List.of(new BlockLootCalculator.DropRoll("demo:ruby_ore_item", 1)), silk);

        // Min..max range with seeded random stays inside bounds
        CustomBlockDefinition variable = new CustomBlockDefinition(
            AssetId.parse("demo:gem_ore"),
            AssetId.parse("demo:gem_ore"),
            "BARRIER", null, null, 2.0, 0, true, null, null, null, "pack.yml",
            null,
            List.of(new BlockDropSpec("demo:gem", 1, 3, 1.0, false, false))
        );
        Random seeded = new Random(42);
        for (int i = 0; i < 20; i++) {
            int amt = BlockLootCalculator.computeDrops(variable, 0, 0, 0.5, seeded).get(0).amount();
            assertTrue(amt >= 1 && amt <= 3, "amount out of bounds: " + amt);
        }

        // Legacy fallback when drops[] is empty
        CustomBlockDefinition legacy = new CustomBlockDefinition(
            AssetId.parse("demo:stone_tile"),
            AssetId.parse("demo:stone_tile"),
            "BARRIER", null, null, 1.5, 0, true, null, null, null, "pack.yml"
        );
        assertEquals(List.of(new BlockLootCalculator.DropRoll("demo:stone_tile", 1)),
            BlockLootCalculator.computeDrops(legacy, 2, 0, 0.5, new Random(1)));
    }

    @Test
    void packLoaderParsesBlockToolAndDropsAndRoundTripsJson(@TempDir Path tempDir) throws IOException {
        Path packDir = tempDir.resolve("demo");
        Files.createDirectories(packDir.resolve("textures/item"));
        Files.write(packDir.resolve("textures/item/ruby_ore.png"), new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47});
        Files.writeString(packDir.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              ruby_ore:
                material: PAPER
                texture: item/ruby_ore
              ruby:
                material: DIAMOND
                texture: item/ruby_ore
            blocks:
              ruby_ore:
                item: demo:ruby_ore
                hardness: 3.0
                tool:
                  type: pickaxe
                  tier: iron
                  cancel-break-wrong-tool: true
                drops:
                  - item: demo:ruby
                    min: 1
                    max: 2
                    chance: 1.0
                    fortune: true
                  - item: minecraft:raw_iron
                    amount: 1
                    chance: 0.5
                    fortune: false
            """);

        PackLoader.LoadOutcome outcome = new PackLoader(DefaultMaterialCatalog.INSTANCE).loadAll(tempDir);
        assertTrue(outcome.issues().isEmpty(), () -> outcome.issues().toString());
        assertEquals(1, outcome.packs().size());
        CustomBlockDefinition block = outcome.packs().get(0).blocks().get(AssetId.parse("demo:ruby_ore"));
        assertNotNull(block);
        assertNotNull(block.tool());
        assertEquals("PICKAXE", block.tool().type());
        assertEquals("IRON", block.tool().tier());
        assertEquals(Boolean.TRUE, block.tool().cancelBreakWrongTool());
        assertEquals(2, block.drops().size());
        assertEquals("demo:ruby", block.drops().get(0).item());
        assertEquals(1, block.drops().get(0).minAmount());
        assertEquals(2, block.drops().get(0).maxAmount());
        assertTrue(block.drops().get(0).fortune());
        assertEquals("minecraft:raw_iron", block.drops().get(1).item());
        assertFalse(block.drops().get(1).fortune());

        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(block.id().asString(), block), Map.of(), Map.of(), Map.of()
        );
        AssetRegistrySnapshot roundTripped = AssetRegistrySnapshot.fromJson(snap.toJson());
        CustomBlockDefinition restored = roundTripped.blocks().get("demo:ruby_ore");
        assertNotNull(restored);
        assertEquals(block.tool(), restored.tool());
        assertEquals(block.drops(), restored.drops());
    }
}
