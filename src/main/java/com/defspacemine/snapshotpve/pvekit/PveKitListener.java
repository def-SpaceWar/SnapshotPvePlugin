package com.defspacemine.snapshotpve.pvekit;

import dev.triumphteam.gui.guis.Gui;
import dev.triumphteam.gui.guis.GuiItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import com.defspacemine.snapshotpve.PveLobbyType;
import com.defspacemine.snapshotpve.SnapshotPvePlugin;

public final class PveKitListener implements Listener {

    public static final NamespacedKey PVE_KIT = key("pve_kit");
    public static final NamespacedKey PVE_SELECTED_KIT = key(
        "pve_selected_kit"
    );
    public static final NamespacedKey PVE_KIT_LOBBY_ITEM = key(
        "pve_kit_lobby_item"
    );
    public static final NamespacedKey PVE_DATA_0 = key("pve_data_0");
    public static final NamespacedKey PVE_DATA_1 = key("pve_data_1");
    public static final NamespacedKey PVE_DATA_2 = key("pve_data_2");
    public static final NamespacedKey PVE_DATA_3 = key("pve_data_3");
    public static final NamespacedKey PVE_DATA_4 = key("pve_data_4");
    public static final NamespacedKey PVE_DATA_5 = key("pve_data_5");
    public static final NamespacedKey PVE_DATA_6 = key("pve_data_6");
    public static final NamespacedKey PVE_DATA_7 = key("pve_data_7");
    public static final NamespacedKey PVE_DATA_8 = key("pve_data_8");
    public static final NamespacedKey PVE_DATA_9 = key("pve_data_9");
    public static final NamespacedKey PVE_DATASTR_0 = key("pve_data_str_0");
    public static final NamespacedKey PVE_DATASTR_1 = key("pve_data_str_1");
    public static final NamespacedKey PVE_DATASTR_2 = key("pve_data_str_2");
    public static final NamespacedKey PVE_DATASTR_3 = key("pve_data_str_3");
    public static final NamespacedKey PVE_DATASTR_4 = key("pve_data_str_4");
    public static final NamespacedKey PVE_DATASTR_5 = key("pve_data_str_5");
    public static final NamespacedKey PVE_DATASTR_6 = key("pve_data_str_6");
    public static final NamespacedKey PVE_DATASTR_7 = key("pve_data_str_7");
    public static final NamespacedKey PVE_DATASTR_8 = key("pve_data_str_8");
    public static final NamespacedKey PVE_DATASTR_9 = key("pve_data_str_9");
    public static final NamespacedKey PVE_DATABOOL_0 = key("pve_data_bool_0");
    public static final NamespacedKey PVE_DATABOOL_1 = key("pve_data_bool_1");
    public static final NamespacedKey PVE_DATABOOL_2 = key("pve_data_bool_2");
    public static final NamespacedKey PVE_DATABOOL_3 = key("pve_data_bool_3");
    public static final NamespacedKey PVE_DATABOOL_4 = key("pve_data_bool_4");
    public static final NamespacedKey PVE_DATABOOL_5 = key("pve_data_bool_5");
    public static final NamespacedKey PVE_DATABOOL_6 = key("pve_data_bool_6");
    public static final NamespacedKey PVE_DATABOOL_7 = key("pve_data_bool_7");
    public static final NamespacedKey PVE_DATABOOL_8 = key("pve_data_bool_8");
    public static final NamespacedKey PVE_DATABOOL_9 = key("pve_data_bool_9");
    public static final NamespacedKey PVE_DATADBL_0 = key("pve_data_dbl_0");
    public static final NamespacedKey PVE_DATADBL_1 = key("pve_data_dbl_1");
    public static final NamespacedKey PVE_DATADBL_2 = key("pve_data_dbl_2");
    public static final NamespacedKey PVE_DATADBL_3 = key("pve_data_dbl_3");
    public static final NamespacedKey PVE_DATADBL_4 = key("pve_data_dbl_4");
    public static final NamespacedKey PVE_DATADBL_5 = key("pve_data_dbl_5");
    public static final NamespacedKey PVE_DATADBL_6 = key("pve_data_dbl_6");
    public static final NamespacedKey PVE_DATADBL_7 = key("pve_data_dbl_7");
    public static final NamespacedKey PVE_DATADBL_8 = key("pve_data_dbl_8");
    public static final NamespacedKey PVE_DATADBL_9 = key("pve_data_dbl_9");

    private final Map<String, PveKit> kitRegistry = new HashMap<>();

    public PveKitListener(JavaPlugin plugin) {
        registerKit(new Gladiator());
        registerKit(new Hunter());
        registerKit(new Heavyweight());
        registerKit(new Farmer());
        registerKit(new Spearman());

        new BukkitRunnable() {
            @Override
            public void run() {
                for (Player player : plugin.getServer().getOnlinePlayers()) {
                    PveKit kit = getPlayerKit(player);
                    if (kit != null) {
                        kit.onCombatTick(player);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private static NamespacedKey key(String value) {
        return new NamespacedKey("defspacemine", value);
    }

    public void registerKit(PveKit kit) {
        Objects.requireNonNull(kit, "kit");
        PveKit previous = kitRegistry.putIfAbsent(kit.getId(), kit);
        if (previous != null) {
            throw new IllegalArgumentException(
                "A PVE kit with id '" + kit.getId() + "' is already registered."
            );
        }
    }

    public PveKit getKit(String id) {
        return kitRegistry.get(id);
    }

    public PveKit getPlayerKit(Player player) {
        String kitId = player
            .getPersistentDataContainer()
            .get(PVE_KIT, PersistentDataType.STRING);
        return kitId == null ? null : getKit(kitId);
    }

    public void givePlayerKit(Player player, PveKit kit) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(kit, "kit");
        if (getKit(kit.getId()) != kit) {
            throw new IllegalArgumentException(
                "PVE kit '" + kit.getId() + "' is not registered."
            );
        }

        clearPveKitData(player);
        removeKitSelectionItem(player);
        player
            .getPersistentDataContainer()
            .set(PVE_KIT, PersistentDataType.STRING, kit.getId());
        player
            .getPersistentDataContainer()
            .set(PVE_SELECTED_KIT, PersistentDataType.STRING, kit.getId());
        kit.giveKit(player);
    }

    public void clearPlayerKit(Player player) {
        clearPveKitData(player);
    }

    public void clearPveKitData(Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        for (NamespacedKey key : List.of(
            PVE_KIT,
            PVE_SELECTED_KIT,
            PVE_DATA_0,
            PVE_DATA_1,
            PVE_DATA_2,
            PVE_DATA_3,
            PVE_DATA_4,
            PVE_DATA_5,
            PVE_DATA_6,
            PVE_DATA_7,
            PVE_DATA_8,
            PVE_DATA_9,
            PVE_DATASTR_0,
            PVE_DATASTR_1,
            PVE_DATASTR_2,
            PVE_DATASTR_3,
            PVE_DATASTR_4,
            PVE_DATASTR_5,
            PVE_DATASTR_6,
            PVE_DATASTR_7,
            PVE_DATASTR_8,
            PVE_DATASTR_9,
            PVE_DATABOOL_0,
            PVE_DATABOOL_1,
            PVE_DATABOOL_2,
            PVE_DATABOOL_3,
            PVE_DATABOOL_4,
            PVE_DATABOOL_5,
            PVE_DATABOOL_6,
            PVE_DATABOOL_7,
            PVE_DATABOOL_8,
            PVE_DATABOOL_9,
            PVE_DATADBL_0,
            PVE_DATADBL_1,
            PVE_DATADBL_2,
            PVE_DATADBL_3,
            PVE_DATADBL_4,
            PVE_DATADBL_5,
            PVE_DATADBL_6,
            PVE_DATADBL_7,
            PVE_DATADBL_8,
            PVE_DATADBL_9
        )) {
            pdc.remove(key);
        }
    }

    public PveKit getSelectedKit(Player player) {
        String kitId = player
            .getPersistentDataContainer()
            .get(PVE_SELECTED_KIT, PersistentDataType.STRING);
        if (kitId == null) {
            return getPlayerKit(player);
        }
        return getKit(kitId);
    }

    public ItemStack createKitSelectionItem() {
        ItemStack item = new ItemStack(Material.CHEST);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(
            Component.text("Select PVE Kit", NamedTextColor.GOLD)
        );
        meta.lore(
            List.of(
                Component.text(
                    "Right-click to choose your kit.",
                    NamedTextColor.GRAY
                )
            )
        );
        meta.getPersistentDataContainer().set(
            PVE_KIT_LOBBY_ITEM,
            PersistentDataType.STRING,
            "kit_selection"
        );
        item.setItemMeta(meta);
        return item;
    }

    public void showKits(Player player) {
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(player.getWorld());
        if (lobby == null) {
            player.sendMessage(
                Component.text(
                    "Kit selection is only available in a PVE lobby.",
                    NamedTextColor.RED
                )
            );
            return;
        }
        if (getPlayerKit(player) != null) {
            player.sendMessage(
                Component.text(
                    "You already have a PVE kit for this run.",
                    NamedTextColor.RED
                )
            );
            return;
        }

        List<PveKit> kits = new ArrayList<>(kitRegistry.values());
        // kits.sort(Comparator.comparing(PveKit::getDisplayName));

        Gui gui = Gui.gui()
            .title(Component.text("Available PVE Kits"))
            .rows(6)
            .create();
        gui.setDefaultClickAction(event -> event.setCancelled(true));

        PveKit selectedKit = getSelectedKit(player);
        for (PveKit kit : kits) {
            ItemStack icon;
            try {
                icon = kit.getIcon();
            } catch (RuntimeException exception) {
                icon = null;
                SnapshotPvePlugin.getInstance()
                    .getLogger()
                    .log(
                        Level.WARNING,
                        "Could not load the icon for PVE kit '" +
                            kit.getId() +
                            "'; using a placeholder.",
                        exception
                    );
            }
            if (icon == null || icon.getType().isAir()) {
                icon = new ItemStack(Material.IRON_CHESTPLATE);
            }
            ItemMeta meta = icon.getItemMeta();
            boolean selected =
                selectedKit != null && kit.getId().equals(selectedKit.getId());
            meta.displayName(
                Component.text(
                    kit.getDisplayName() + (selected ? " [Selected]" : ""),
                    selected ? NamedTextColor.GREEN : NamedTextColor.GOLD
                )
            );
            meta.setEnchantmentGlintOverride(selected);
            meta.lore(
                List.of(
                    Component.text(kit.getDescription(), NamedTextColor.GRAY),
                    Component.text(
                        selected ? "Already selected" : "Click to select",
                        selected ? NamedTextColor.GREEN : NamedTextColor.YELLOW
                    )
                )
            );
            icon.setItemMeta(meta);
            gui.addItem(
                new GuiItem(icon, event -> {
                    event.setCancelled(true);
                    if (
                        !player.isOnline() ||
                        PveLobbyType.PveLobbyInstance.forWorld(
                            player.getWorld()
                        ) != lobby ||
                        getPlayerKit(player) != null
                    ) {
                        player.sendMessage(
                            Component.text(
                                "Kit selection is no longer available.",
                                NamedTextColor.RED
                            )
                        );
                        return;
                    }

                    gui.close(player);
                    player
                        .getPersistentDataContainer()
                        .set(
                            PVE_SELECTED_KIT,
                            PersistentDataType.STRING,
                            kit.getId()
                        );
                    if (lobby.isLevelLoaded()) {
                        givePlayerKit(player, kit);
                        player.sendMessage(
                            Component.text(
                                "You selected " +
                                    kit.getDisplayName() +
                                    ".",
                                NamedTextColor.GREEN
                            )
                        );
                    } else {
                        player.sendMessage(
                            Component.text(
                                "You selected " +
                                    kit.getDisplayName() +
                                    ". It will be given when the level starts.",
                                NamedTextColor.GREEN
                            )
                        );
                    }
                })
            );
        }
        gui.open(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onKitSelectionItemInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (
            event.getHand() != EquipmentSlot.HAND ||
            !event.getAction().isRightClick() ||
            PveLobbyType.PveLobbyInstance.forWorld(player.getWorld()) == null
        ) {
            return;
        }

        String action = getKitLobbyItemAction(event.getItem());
        if (!"kit_selection".equals(action)) {
            return;
        }
        event.setCancelled(true);
        showKits(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onKitSelectionItemDrop(PlayerDropItemEvent event) {
        if (
            PveLobbyType.PveLobbyInstance.forWorld(
                event.getPlayer().getWorld()
            ) == null
        ) {
            return;
        }
        ItemStack item = event.getItemDrop().getItemStack();
        if (getKitLobbyItemAction(item) == null) {
            return;
        }
        event.setCancelled(true);
        showKits(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onKitSelectionItemSwap(PlayerSwapHandItemsEvent event) {
        if (
            PveLobbyType.PveLobbyInstance.forWorld(
                event.getPlayer().getWorld()
            ) == null
        ) {
            return;
        }
        if (
            getKitLobbyItemAction(event.getMainHandItem()) != null ||
            getKitLobbyItemAction(event.getOffHandItem()) != null
        ) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onKitSelectionItemInventoryClick(InventoryClickEvent event) {
        if (
            !(event.getWhoClicked() instanceof Player player) ||
            PveLobbyType.PveLobbyInstance.forWorld(player.getWorld()) == null
        ) {
            return;
        }
        if (
            getKitLobbyItemAction(event.getCurrentItem()) != null ||
            getKitLobbyItemAction(event.getCursor()) != null
        ) {
            event.setCancelled(true);
        }
    }

    private String getKitLobbyItemAction(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item
            .getItemMeta()
            .getPersistentDataContainer()
            .get(PVE_KIT_LOBBY_ITEM, PersistentDataType.STRING);
    }

    private void removeKitSelectionItem(Player player) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            if (
                getKitLobbyItemAction(player.getInventory().getItem(slot)) !=
                null
            ) {
                player.getInventory().setItem(slot, null);
            }
        }
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        Entity victim = event.getEntity();
        Entity causingEntity = event.getDamageSource().getCausingEntity();
        Player attacker = null;
        if (causingEntity instanceof Player player) {
            attacker = player;
        } else if (
            event.getDamager() instanceof LightningStrike strike &&
            strike.getCausingEntity() instanceof Player player
        ) {
            attacker = player;
        } else if (event.getDamager() instanceof Player player) {
            attacker = player;
        }

        for (Player player : victim.getWorld().getPlayers()) {
            if (player.equals(victim) || player.equals(attacker)) {
                continue;
            }
            PveKit kit = getPlayerKit(player);
            if (kit != null) {
                kit.onDamageInWorld(player, attacker, victim, event);
            }
        }

        if (victim instanceof Player player) {
            PveKit kit = getPlayerKit(player);
            if (kit != null) {
                kit.onDamageTaken(player, event);
            }
        }

        if (attacker != null) {
            PveKit kit = getPlayerKit(attacker);
            if (kit != null) {
                kit.onDamageDealt(attacker, event);
            }
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        PveKit kit = getPlayerKit(player);
        if (kit != null) {
            kit.onInteract(player, event);
        }
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        PveKit kit = getPlayerKit(player);
        if (kit != null) {
            kit.onInteractEntity(player, event);
        }
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        PveKit kit = getPlayerKit(player);
        if (kit != null) {
            kit.onConsume(player, event);
        }
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) {
            return;
        }
        PveKit kit = getPlayerKit(player);
        if (kit != null) {
            kit.onProjectileHit(player, event);
        }
    }

    @EventHandler
    public void onShootBow(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PveKit kit = getPlayerKit(player);
        if (kit != null) {
            kit.onShootBow(player, event);
        }
    }
}
