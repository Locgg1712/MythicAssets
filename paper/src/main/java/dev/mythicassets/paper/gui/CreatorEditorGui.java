package dev.mythicassets.paper.gui;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.author.VisualEditorSession;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * In-game Creator Editor GUI ({@code /ma editor <effect|model|stopall>}) backed by
 * {@link VisualEditorSession} for undoable live tuning and optimistic draft saves.
 */
public final class CreatorEditorGui implements Listener {

    public enum EditorAction {
        COLOR_NEXT,
        DURATION_PLUS,
        DURATION_MINUS,
        HITBOX_PLUS,
        HITBOX_MINUS,
        ANCHOR_UP,
        ANCHOR_DOWN,
        UNDO,
        RESET,
        SAVE_DRAFT,
        STOP_ALL
    }

    private static final List<String> COLOR_PALETTE = List.of(
        "#FF5555", "#55FF55", "#5555FF", "#FFAA00", "#AA55FF", "#00FFFF", "#FFFFFF"
    );

    private static final int SLOT_COLOR = 10;
    private static final int SLOT_DURATION_MINUS = 11;
    private static final int SLOT_DURATION_PLUS = 12;
    private static final int SLOT_HITBOX_MINUS = 13;
    private static final int SLOT_HITBOX_PLUS = 14;
    private static final int SLOT_ANCHOR_DOWN = 15;
    private static final int SLOT_ANCHOR_UP = 16;
    private static final int SLOT_UNDO = 19;
    private static final int SLOT_RESET = 20;
    private static final int SLOT_SAVE = 22;
    private static final int SLOT_INFO = 24;
    private static final int SLOT_STOP_ALL = 25;

    private final Supplier<DraftLockStore> draftStoreSupplier;
    private final ConcurrentHashMap<UUID, VisualEditorSession> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> sessionTypes = new ConcurrentHashMap<>();

    public CreatorEditorGui(Supplier<DraftLockStore> draftStoreSupplier) {
        this.draftStoreSupplier = draftStoreSupplier;
    }

    public VisualEditorSession openSession(
        Player player,
        String draftId,
        String targetType,
        VisualEditorSession.EditorState initialState
    ) {
        UUID playerId = player.getUniqueId();
        String playerName = player.getName();
        String safeType = (targetType == null || targetType.isBlank()) ? "effect" : targetType.toLowerCase(Locale.ROOT);
        DraftLockStore store = draftStoreSupplier == null ? null : draftStoreSupplier.get();
        if (store == null) {
            throw new IllegalArgumentException("Không thể mở bản nháp. Hãy kiểm tra draft-locks.json.");
        }
        VisualEditorSession session = VisualEditorSession.open(draftId, playerName, safeType, initialState, store);
        sessions.put(playerId, session);
        sessionTypes.put(playerId, safeType);

        if (Bukkit.getServer() != null) {
            openInventory(player, session, safeType);
        }
        return session;
    }

    public String handleAction(UUID playerId, String playerName, EditorAction action) {
        if (action == EditorAction.STOP_ALL) {
            int count = stopAllPreviews();
            return "[MythicAssets] Đã dừng toàn bộ " + count + " phiên editor.";
        }
        VisualEditorSession session = sessions.get(playerId);
        if (session == null) {
            return "[MythicAssets] Bạn chưa mở phiên editor nào.";
        }
        VisualEditorSession.EditorState cur = session.currentState();
        return switch (action) {
            case COLOR_NEXT -> {
                int idx = COLOR_PALETTE.indexOf(cur.colorHex());
                String nextColor = COLOR_PALETTE.get((idx + 1) % COLOR_PALETTE.size());
                session.applyChange(new VisualEditorSession.EditorState(
                    nextColor, cur.durationTicks(), cur.particle(), cur.soundVolume(), cur.anchorOffsetY(), cur.hitboxScale()
                ));
                yield "[MythicAssets] Đã đổi màu sang " + nextColor;
            }
            case DURATION_PLUS -> {
                int nextTicks = Math.min(1200, cur.durationTicks() + 10);
                session.applyChange(new VisualEditorSession.EditorState(
                    cur.colorHex(), nextTicks, cur.particle(), cur.soundVolume(), cur.anchorOffsetY(), cur.hitboxScale()
                ));
                yield "[MythicAssets] Thời lượng: " + nextTicks + " ticks";
            }
            case DURATION_MINUS -> {
                int nextTicks = Math.max(1, cur.durationTicks() - 10);
                session.applyChange(new VisualEditorSession.EditorState(
                    cur.colorHex(), nextTicks, cur.particle(), cur.soundVolume(), cur.anchorOffsetY(), cur.hitboxScale()
                ));
                yield "[MythicAssets] Thời lượng: " + nextTicks + " ticks";
            }
            case HITBOX_PLUS -> {
                double nextScale = round2(Math.min(8.0, cur.hitboxScale() + 0.2));
                session.applyChange(new VisualEditorSession.EditorState(
                    cur.colorHex(), cur.durationTicks(), cur.particle(), cur.soundVolume(), cur.anchorOffsetY(), nextScale
                ));
                yield "[MythicAssets] Hitbox scale: " + nextScale;
            }
            case HITBOX_MINUS -> {
                double nextScale = round2(Math.max(0.1, cur.hitboxScale() - 0.2));
                session.applyChange(new VisualEditorSession.EditorState(
                    cur.colorHex(), cur.durationTicks(), cur.particle(), cur.soundVolume(), cur.anchorOffsetY(), nextScale
                ));
                yield "[MythicAssets] Hitbox scale: " + nextScale;
            }
            case ANCHOR_UP -> {
                double nextY = round2(Math.min(8.0, cur.anchorOffsetY() + 0.25));
                session.applyChange(new VisualEditorSession.EditorState(
                    cur.colorHex(), cur.durationTicks(), cur.particle(), cur.soundVolume(), nextY, cur.hitboxScale()
                ));
                yield "[MythicAssets] Anchor offset Y: " + nextY;
            }
            case ANCHOR_DOWN -> {
                double nextY = round2(Math.max(-4.0, cur.anchorOffsetY() - 0.25));
                session.applyChange(new VisualEditorSession.EditorState(
                    cur.colorHex(), cur.durationTicks(), cur.particle(), cur.soundVolume(), nextY, cur.hitboxScale()
                ));
                yield "[MythicAssets] Anchor offset Y: " + nextY;
            }
            case UNDO -> session.undo()
                ? "[MythicAssets] Đã hoàn tác (undoStack=" + session.undoDepth() + ")."
                : "[MythicAssets] Không còn bước để hoàn tác.";
            case RESET -> {
                session.reset();
                yield "[MythicAssets] Đã đặt lại về giá trị ban đầu.";
            }
            case SAVE_DRAFT -> {
                DraftLockStore store = draftStoreSupplier == null ? null : draftStoreSupplier.get();
                if (store == null) {
                    yield "[MythicAssets] DraftLockStore chưa sẵn sàng.";
                }
                try {
                    yield "[MythicAssets] " + session.persist(store).message();
                } catch (IOException ex) {
                    java.util.logging.Logger.getLogger(CreatorEditorGui.class.getName()).log(
                        java.util.logging.Level.WARNING, "[MythicAssets] Không ghi được draft-locks.json cho " + session.draftId(), ex);
                    yield "[MythicAssets] Chưa lưu được bản nháp. Hãy kiểm tra draft-locks.json rồi thử lưu lại.";
                }
            }
            case STOP_ALL -> "";
        };
    }

    public int stopAllPreviews() {
        int count = sessions.size();
        sessions.clear();
        sessionTypes.clear();
        return count;
    }

    public Optional<VisualEditorSession> getSession(UUID playerId) {
        return playerId == null ? Optional.empty() : Optional.ofNullable(sessions.get(playerId));
    }

    public int activeSessionCount() {
        return sessions.size();
    }

    public void shutdown() {
        stopAllPreviews();
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof EditorHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        EditorAction action = actionForSlot(event.getRawSlot());
        if (action == null) {
            return;
        }
        String feedback = handleAction(player.getUniqueId(), player.getName(), action);
        player.sendMessage(feedback);
        if (action == EditorAction.STOP_ALL) {
            player.closeInventory();
            return;
        }
        VisualEditorSession session = sessions.get(player.getUniqueId());
        if (session != null && Bukkit.getServer() != null) {
            populate(holder.inventory, session, holder.targetType);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        sessions.remove(id);
        sessionTypes.remove(id);
    }

    private void openInventory(Player player, VisualEditorSession session, String targetType) {
        EditorHolder holder = new EditorHolder(session.draftId(), targetType);
        Inventory inv = Bukkit.createInventory(holder, 27, Component.text("Editor [" + targetType + "]: " + session.draftId()));
        holder.inventory = inv;
        populate(inv, session, targetType);
        player.openInventory(inv);
    }

    private void populate(Inventory inv, VisualEditorSession session, String targetType) {
        VisualEditorSession.EditorState s = session.currentState();
        inv.setItem(SLOT_COLOR, button(Material.MAGENTA_DYE, "Màu: " + s.colorHex(), "Click để đổi màu tiếp theo"));
        inv.setItem(SLOT_DURATION_MINUS, button(Material.REDSTONE, "Duration -10", "Hiện tại: " + s.durationTicks() + " ticks"));
        inv.setItem(SLOT_DURATION_PLUS, button(Material.GLOWSTONE_DUST, "Duration +10", "Hiện tại: " + s.durationTicks() + " ticks"));
        inv.setItem(SLOT_HITBOX_MINUS, button(Material.SLIME_BALL, "Hitbox -0.2", "Hiện tại: " + s.hitboxScale()));
        inv.setItem(SLOT_HITBOX_PLUS, button(Material.MAGMA_CREAM, "Hitbox +0.2", "Hiện tại: " + s.hitboxScale()));
        inv.setItem(SLOT_ANCHOR_DOWN, button(Material.FEATHER, "Anchor Y -0.25", "Hiện tại: " + s.anchorOffsetY()));
        inv.setItem(SLOT_ANCHOR_UP, button(Material.PHANTOM_MEMBRANE, "Anchor Y +0.25", "Hiện tại: " + s.anchorOffsetY()));
        inv.setItem(SLOT_UNDO, button(Material.ARROW, "Undo (" + session.undoDepth() + ")", "Hoàn tác bước gần nhất"));
        inv.setItem(SLOT_RESET, button(Material.BARRIER, "Reset", "Quay về trạng thái ban đầu"));
        inv.setItem(SLOT_SAVE, button(Material.WRITABLE_BOOK, "Save Draft", "Lưu vào DraftLockStore"));
        inv.setItem(SLOT_INFO, button(Material.PAPER, "Diff (" + targetType + ")", session.formatDiff()));
        inv.setItem(SLOT_STOP_ALL, button(Material.RED_CONCRETE, "Stop All", "Dừng toàn bộ phiên editor"));
    }

    private static EditorAction actionForSlot(int slot) {
        return switch (slot) {
            case SLOT_COLOR -> EditorAction.COLOR_NEXT;
            case SLOT_DURATION_MINUS -> EditorAction.DURATION_MINUS;
            case SLOT_DURATION_PLUS -> EditorAction.DURATION_PLUS;
            case SLOT_HITBOX_MINUS -> EditorAction.HITBOX_MINUS;
            case SLOT_HITBOX_PLUS -> EditorAction.HITBOX_PLUS;
            case SLOT_ANCHOR_DOWN -> EditorAction.ANCHOR_DOWN;
            case SLOT_ANCHOR_UP -> EditorAction.ANCHOR_UP;
            case SLOT_UNDO -> EditorAction.UNDO;
            case SLOT_RESET -> EditorAction.RESET;
            case SLOT_SAVE -> EditorAction.SAVE_DRAFT;
            case SLOT_STOP_ALL -> EditorAction.STOP_ALL;
            default -> null;
        };
    }

    private static ItemStack button(Material mat, String name, String lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name));
            meta.lore(List.of(Component.text(lore)));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    static final class EditorHolder implements InventoryHolder {
        final String draftId;
        final String targetType;
        Inventory inventory;

        EditorHolder(String draftId, String targetType) {
            this.draftId = draftId;
            this.targetType = targetType;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
