package dev.example.sampleaddon;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.api.MythicAssetsRegistryReloadEvent;
import dev.mythicassets.paper.api.event.MythicNpcInteractEvent;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Optional;
import java.util.UUID;

/**
 * Minimal external addon showing how MythicExpansion or custom RPG plugins consume
 * {@link MythicAssetsApi} via Bukkit {@code ServicesManager}.
 */
public final class SampleAddonPlugin extends JavaPlugin implements Listener {

    private MythicAssetsApi api;

    @Override
    public void onEnable() {
        RegisteredServiceProvider<MythicAssetsApi> rsp = Bukkit.getServicesManager().getRegistration(MythicAssetsApi.class);
        if (rsp == null) {
            getLogger().severe("MythicAssetsApi service not found — disabling sample addon.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        this.api = rsp.getProvider();
        Bukkit.getPluginManager().registerEvents(this, this);
        logSnapshot("enable");
    }

    @EventHandler
    public void onRegistryReload(MythicAssetsRegistryReloadEvent event) {
        getLogger().info("Registry reloaded: " + event.getPreviousBuildId() + " -> " + event.getActiveBuildId());
        logSnapshot("reload");
    }

    @EventHandler
    public void onNpcInteract(MythicNpcInteractEvent event) {
        getLogger().info("NPC interacted: player=" + event.getPlayer().getName() + ", entity=" + event.getEntityId());
    }

    public Optional<ItemStack> createSampleItem(String namespacedId) {
        if (api == null) {
            return Optional.empty();
        }
        return api.createItem(AssetId.parse(namespacedId), 1);
    }

    public boolean playerOwnsCosmetic(UUID playerId, String cosmeticId) {
        return api != null && api.hasUnlockedCosmetic(playerId, AssetId.parse(cosmeticId));
    }

    private void logSnapshot(String phase) {
        if (api == null) {
            return;
        }
        getLogger().info("[" + phase + "] version=" + api.registryVersion()
            + ", items=" + api.listItemIds().size()
            + ", effects=" + api.listEffectIds().size()
            + ", bosses=" + api.listBossIds().size()
            + ", entities=" + api.listEntityIds().size()
            + ", emotes=" + api.listEmoteIds().size()
            + ", cosmetics=" + api.listCosmeticIds().size()
            + ", pets=" + api.listPetIds().size()
            + ", mounts=" + api.listMountIds().size()
            + ", models=" + api.listModelIds().size()
            + ", standaloneEngine=" + api.isStandaloneModelEngineAvailable()
            + ", tickP95Ms=" + api.getTickP95Ms()
            + ", betterModel=" + api.isBetterModelAvailable()
            + ", mythicMobs=" + api.isMythicMobsAvailable()
            + ", apiVersion=" + api.apiVersion()
            + ", capStandalone=" + api.hasCapability("standalone_models")
            + ", lang=" + api.getLanguage()
            + ", caps=" + api.supportedCapabilities().size());
    }
}
