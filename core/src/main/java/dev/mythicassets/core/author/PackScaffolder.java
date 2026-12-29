package dev.mythicassets.core.author;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Generates immediately buildable starter packs for authors across four templates:
 * {@code EFFECT}, {@code BOSS}, {@code WARDROBE}, and {@code COMPANION}.
 */
public final class PackScaffolder {

    private static final Pattern VALID_NS = Pattern.compile("^[a-z0-9_.-]+$");
    // Valid 1x1 purple RGBA PNG
    private static final byte[] SAMPLE_PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    );

    public enum TemplateType {
        EFFECT,
        BOSS,
        WARDROBE,
        COMPANION
    }

    public record ScaffoldResult(boolean created, Path packDir, List<String> filesCreated, String message) {
        public ScaffoldResult {
            filesCreated = filesCreated == null ? List.of() : List.copyOf(filesCreated);
        }
    }

    private PackScaffolder() {
    }

    public static ScaffoldResult scaffold(Path packsRoot, String packName, TemplateType template) {
        if (packsRoot == null || packName == null || packName.isBlank()) {
            return new ScaffoldResult(false, null, List.of(), "Thiếu tên pack.");
        }
        String ns = packName.trim().toLowerCase(Locale.ROOT);
        if (!VALID_NS.matcher(ns).matches()) {
            return new ScaffoldResult(false, null, List.of(),
                "Tên pack/namespace không hợp lệ: " + packName + " (chỉ cho phép [a-z0-9_.-]+).");
        }
        TemplateType type = template == null ? TemplateType.EFFECT : template;
        Path packDir = packsRoot.resolve(ns);
        if (Files.exists(packDir)) {
            return new ScaffoldResult(false, packDir, List.of(),
                "Thư mục pack đã tồn tại (không ghi đè): " + packDir);
        }

        List<String> created = new ArrayList<>();
        try {
            Path texDir = packDir.resolve("textures/item");
            Files.createDirectories(texDir);
            Files.write(texDir.resolve("sample.png"), SAMPLE_PNG);
            created.add("textures/item/sample.png");

            String yaml = buildYaml(ns, type);
            Files.writeString(packDir.resolve("pack.yml"), yaml, StandardCharsets.UTF_8);
            created.add("pack.yml");
            return new ScaffoldResult(true, packDir, created,
                "Đã tạo pack mẫu '" + ns + "' (template=" + type + "). Chạy /ma validate để kiểm tra.");
        } catch (IOException ex) {
            return new ScaffoldResult(false, packDir, created, "Lỗi tạo pack mẫu: " + ex.getMessage());
        }
    }

    private static String buildYaml(String ns, TemplateType type) {
        return switch (type) {
            case EFFECT -> """
                schema: 1
                namespace: %s

                items:
                  sample_staff:
                    material: STICK
                    name: "<light_purple>Sample Staff"
                    texture: item/sample
                    behaviors:
                      - trigger: RIGHT_CLICK
                        cooldown_ms: 1500
                        effect: %s:sample_ring
                        impact_effect: %s:sample_impact
                        miss_effect: %s:sample_trail
                        cooldown_message: "<gray>Hồi chiêu: {remaining}s"
                        ready_message: "<light_purple>Sẵn sàng!"

                effects:
                  sample_ring:
                    type: RING
                    particle: WITCH
                    color: "#9B59B6"
                    radius: 2.5
                    duration_ticks: 16
                    points: 20
                  sample_trail:
                    type: TRAIL
                    particle: PORTAL
                    color: "#6C3483"
                    length: 5.0
                    duration_ticks: 10
                    points: 14
                  sample_impact:
                    type: IMPACT
                    particle: DRAGON_BREATH
                    color: "#D2B4DE"
                    radius: 1.4
                    duration_ticks: 8
                    points: 16
                """.formatted(ns, ns, ns, ns);
            case BOSS -> """
                schema: 1
                namespace: %s

                items:
                  ritual_orb:
                    material: BLAZE_ROD
                    name: "<light_purple>Ritual Orb"
                    texture: item/sample
                  ritual_altar:
                    material: PAPER
                    name: "<dark_purple>Ritual Altar"
                    texture: item/sample

                blocks:
                  ritual_altar:
                    item: %s:ritual_altar
                    base_block: BARRIER
                    hardness: 3.0
                    drop_self: true

                effects:
                  boss_ring:
                    type: RING
                    particle: WITCH
                    radius: 3.0
                    duration_ticks: 16
                    points: 20

                bosses:
                  sample_boss:
                    display_name: "<dark_purple>Sample Warden"
                    fallback_mob_type: WITHER_SKELETON
                    require_better_model: false
                    require_mythic_mobs: false
                    ritual:
                      altar_block: %s:ritual_altar
                      catalyst_item: %s:ritual_orb
                      consume_catalyst: true
                      cooldown_ms: 10000
                      summon_effect: %s:boss_ring
                    attacks:
                      - id: cleave
                        shape: ARC
                        radius: 4.5
                        angle_degrees: 110.0
                        telegraph_ticks: 24
                        damage: 6.0
                        strike_effect: %s:boss_ring
                    rewards:
                      items:
                        - item: %s:ritual_orb
                          amount: 1
                      once_per_encounter: true
                """.formatted(ns, ns, ns, ns, ns, ns, ns);
            case WARDROBE -> """
                schema: 1
                namespace: %s

                items:
                  sample_crown:
                    material: LEATHER_HELMET
                    name: "<gold>Sample Crown"
                    texture: item/sample

                emotes:
                  sample_wave:
                    display_name: "<aqua>Wave"
                    duration_ticks: 30
                    cooldown_ms: 2000
                    unlock_hint: "Mở khóa qua sự kiện"

                cosmetics:
                  sample_crown:
                    display_name: "<gold>Sample Crown"
                    slot: HEAD
                    item: %s:sample_crown
                    hide_in_arena: true
                    unlock_hint: "Mở khóa qua sự kiện"
                """.formatted(ns, ns);
            case COMPANION -> """
                schema: 1
                namespace: %s

                items:
                  companion_token:
                    material: PAPER
                    name: "<light_purple>Companion Token"
                    texture: item/sample

                pets:
                  sample_pet:
                    display_name: "<light_purple>Sample Raven"
                    fallback_entity_type: PARROT
                    variants:
                      - obsidian
                      - amethyst
                    shoulder_perch: true
                    follow_distance: 3.0
                    teleport_distance: 16.0
                    hide_in_arena: true

                mounts:
                  sample_mount:
                    display_name: "<dark_purple>Sample Steed"
                    fallback_entity_type: WOLF
                    speed: 0.34
                    jump_strength: 0.65
                    clearance_height: 2.0
                    max_height_y: 200
                    allow_in_arena: false
                """.formatted(ns);
        };
    }
}
