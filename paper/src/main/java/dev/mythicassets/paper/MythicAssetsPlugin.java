package dev.mythicassets.paper;

import dev.mythicassets.core.MythicAssetsCore;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Standalone Paper entry point for MythicAssets (PR 1 scaffold).
 */
public final class MythicAssetsPlugin extends JavaPlugin implements CommandExecutor {

    private NamespacedKey itemIdKey;

    @Override
    public void onEnable() {
        this.itemIdKey = new NamespacedKey(this, MythicAssetsCore.ITEM_ID_PATH);
        ensureDataDirectories();

        PluginCommand maCommand = getCommand("ma");
        if (maCommand != null) {
            maCommand.setExecutor(this);
        } else {
            getLogger().warning("Command 'ma' is missing from plugin.yml");
        }

        getLogger().info("MythicAssets " + getPluginMeta().getVersion()
            + " enabled (schema=" + MythicAssetsCore.SCHEMA_VERSION
            + ", key=" + itemIdKey.asString() + ")");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage("[MythicAssets] v" + getPluginMeta().getVersion()
            + " scaffold active. Full validate/build/apply commands arrive in PR 2-3.");
        return true;
    }

    public NamespacedKey getItemIdKey() {
        return itemIdKey;
    }

    private void ensureDataDirectories() {
        Path root = getDataFolder().toPath();
        for (String dir : new String[] {"packs", "imports", "builds"}) {
            try {
                Files.createDirectories(root.resolve(dir));
            } catch (IOException ex) {
                getLogger().warning("Failed to create directory " + dir + ": " + ex.getMessage());
            }
        }
    }
}
