package com.defspacemine.snapshotpve;

import java.util.HashSet;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

public final class PveNoViolence implements CommandExecutor, Listener {

    private static final String PERMISSION = "snapshotpve.noviolence";
    private static final Material STONE_SWORD = Material.STONE_SWORD;
    private static final Material STONE_AXE = Material.STONE_AXE;

    private final Plugin plugin;
    private final NamespacedKey originalItemKey;
    private final Set<World> enabledWorlds = new HashSet<>();

    public PveNoViolence(Plugin plugin) {
        this.plugin = plugin;
        this.originalItemKey = new NamespacedKey(
            plugin,
            "pve_no_violence_original_item"
        );
        plugin.getServer().getOnlinePlayers().forEach(this::restoreInventory);
        plugin
            .getServer()
            .getScheduler()
            .runTaskTimer(plugin, this::enforceEnabledWorlds, 1L, 1L);
    }

    @Override
    public boolean onCommand(
        CommandSender sender,
        Command command,
        String label,
        String[] args
    ) {
        if (
            !(sender instanceof BlockCommandSender) &&
            !sender.hasPermission(PERMISSION)
        ) {
            sender.sendMessage("You do not have permission to change PVE violence.");
            return true;
        }
        if (args.length != 1) {
            sender.sendMessage("Usage: /pveNoViolence <true|false>");
            return true;
        }

        boolean enabled;
        if (args[0].equalsIgnoreCase("true")) {
            enabled = true;
        } else if (args[0].equalsIgnoreCase("false")) {
            enabled = false;
        } else {
            sender.sendMessage("PVE No Violence must be true or false.");
            return true;
        }

        World world = getSenderWorld(sender);
        if (world == null) {
            sender.sendMessage(
                "Run this command from a player or command block in a PVE lobby world."
            );
            return true;
        }
        if (PveLobbyType.PveLobbyInstance.forWorld(world) == null) {
            sender.sendMessage("This command only works in a PVE lobby world.");
            return true;
        }

        setEnabled(world, enabled);
        if (enabled) {
            sender.sendMessage(
                "PVE No Violence is enabled in " + world.getName() + "."
            );
        } else {
            sender.sendMessage(
                "PVE No Violence is disabled in " + world.getName() + "."
            );
        }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (
            isEnabled(player.getWorld()) &&
            isProhibited(event.getItem())
        ) {
            event.setCancelled(true);
            enforceInventory(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityShootBow(EntityShootBowEvent event) {
        if (
            event.getEntity() instanceof Player player &&
            isEnabled(player.getWorld()) &&
            isProhibited(event.getBow())
        ) {
            event.setCancelled(true);
            enforceInventory(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (
            event.getEntity().getShooter() instanceof Player player &&
            isEnabled(player.getWorld()) &&
            (
                event.getEntity() instanceof Trident ||
                isProhibited(player.getInventory().getItemInMainHand())
            )
        ) {
            event.setCancelled(true);
            enforceInventory(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (
            !(event.getDamager() instanceof Player) &&
            !(
                event.getDamager() instanceof Projectile projectile &&
                projectile.getShooter() instanceof Player
            )
        ) {
            return;
        }

        Player attacker;
        if (event.getDamager() instanceof Player player) {
            attacker = player;
        } else {
            attacker = (Player) ((Projectile) event.getDamager()).getShooter();
        }

        boolean attackerWorldEnabled = isEnabled(attacker.getWorld());
        boolean projectileIntoEnabledWorld =
            event.getDamager() instanceof AbstractArrow &&
            isEnabled(event.getEntity().getWorld());
        if (
            projectileIntoEnabledWorld ||
            (
                attackerWorldEnabled &&
                isProhibited(attacker.getInventory().getItemInMainHand())
            )
        ) {
            event.setCancelled(true);
            if (attackerWorldEnabled) {
                enforceInventory(attacker);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (!isEnabled(player.getWorld())) {
            return;
        }

        ItemStack currentItem = event.getCurrentItem();
        ItemStack cursor = player.getItemOnCursor();
        boolean currentIsProhibited = isProhibited(currentItem);
        boolean cursorIsProhibited = isProhibited(cursor);
        if (currentIsProhibited || cursorIsProhibited) {
            event.setCancelled(true);
            if (cursorIsProhibited) {
                player.setItemOnCursor(restrictItem(cursor));
            }
            if (
                currentIsProhibited &&
                event.getClickedInventory() == player.getInventory()
            ) {
                event.setCurrentItem(restrictItem(currentItem));
            }
            return;
        }

        boolean movingMarkedItem =
            isMarked(event.getCurrentItem()) ||
            isMarked(event.getCursor());
        if (
            event.getHotbarButton() >= 0 &&
            isMarked(
                player.getInventory().getItem(event.getHotbarButton())
            )
        ) {
            movingMarkedItem = true;
        }
        if (
            movingMarkedItem &&
            (
                event.getClickedInventory() != player.getInventory() ||
                event.isShiftClick()
            )
        ) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (
            !(event.getWhoClicked() instanceof Player player) ||
            !isEnabled(player.getWorld())
        ) {
            return;
        }
        ItemStack cursor = player.getItemOnCursor();
        if (isProhibited(cursor)) {
            event.setCancelled(true);
            player.setItemOnCursor(restrictItem(cursor));
            return;
        }
        if (!isMarked(cursor)) {
            return;
        }
        int topInventorySize = event.getView().getTopInventory().getSize();
        if (
            event.getRawSlots()
                .stream()
                .anyMatch(slot -> slot < topInventorySize)
        ) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        ItemStack item = event.getItem().getItemStack();
        if (isEnabled(player.getWorld())) {
            event.getItem().setItemStack(restrictItem(item));
        } else {
            event.getItem().setItemStack(restoreItem(item, player));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (
            isEnabled(player.getWorld()) &&
            (
                isProhibited(event.getItemDrop().getItemStack()) ||
                isMarked(event.getItemDrop().getItemStack())
            )
        ) {
            event.setCancelled(true);
            enforceInventory(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        World world = player.getWorld();
        if (!isEnabled(world)) {
            return;
        }
        for (int i = 0; i < event.getDrops().size(); i++) {
            event.getDrops().set(i, restoreItem(event.getDrops().get(i), player));
        }
        setEnabled(world, false);
        if (!world.getPlayers().contains(player)) {
            restoreInventory(player);
        }
    }

    @EventHandler
    public void onPlayerItemHeld(PlayerItemHeldEvent event) {
        if (isEnabled(event.getPlayer().getWorld())) {
            enforceInventory(event.getPlayer());
        }
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        restoreInventory(player);
        if (isEnabled(player.getWorld())) {
            enforceInventory(player);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (isEnabled(player.getWorld())) {
            enforceInventory(player);
        } else {
            restoreInventory(player);
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(
            plugin,
            () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (isEnabled(player.getWorld())) {
                    enforceInventory(player);
                } else {
                    restoreInventory(player);
                }
            },
            1L
        );
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        enabledWorlds.remove(event.getWorld());
    }

    private void enforceEnabledWorlds() {
        for (World world : Set.copyOf(enabledWorlds)) {
            world.getPlayers().forEach(this::enforceInventory);
        }
    }

    void setEnabled(World world, boolean enabled) {
        if (enabled) {
            enabledWorlds.add(world);
            world.getPlayers().forEach(this::enforceInventory);
        } else {
            enabledWorlds.remove(world);
            world.getPlayers().forEach(this::restoreInventory);
        }
    }

    void refreshInventory(Player player) {
        if (isEnabled(player.getWorld())) {
            enforceInventory(player);
        } else {
            restoreInventory(player);
        }
    }

    private void enforceInventory(Player player) {
        PlayerInventory inventory = player.getInventory();
        int storageSize = inventory.getStorageContents().length;
        for (int slot = 0; slot < storageSize; slot++) {
            inventory.setItem(slot, restrictItem(inventory.getItem(slot)));
        }
        inventory.setItemInOffHand(restrictItem(inventory.getItemInOffHand()));
        player.setItemOnCursor(restrictItem(player.getItemOnCursor()));
    }

    private void restoreInventory(Player player) {
        PlayerInventory inventory = player.getInventory();
        int storageSize = inventory.getStorageContents().length;
        for (int slot = 0; slot < storageSize; slot++) {
            inventory.setItem(slot, restoreItem(inventory.getItem(slot), player));
        }
        inventory.setItemInOffHand(
            restoreItem(inventory.getItemInOffHand(), player)
        );
        player.setItemOnCursor(
            restoreItem(player.getItemOnCursor(), player)
        );
    }

    private ItemStack restrictItem(ItemStack item) {
        if (item == null || item.getType().isAir() || isMarked(item)) {
            return item;
        }

        Material replacementType = replacementType(item.getType());
        if (replacementType == null || replacementType == item.getType()) {
            return item;
        }

        ItemStack replacement = new ItemStack(replacementType);
        ItemMeta meta = replacement.getItemMeta();
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(
            originalItemKey,
            PersistentDataType.BYTE_ARRAY,
            item.serializeAsBytes()
        );
        replacement.setItemMeta(meta);
        return replacement;
    }

    private ItemStack restoreItem(ItemStack item, Player player) {
        if (!isMarked(item)) {
            return item;
        }
        byte[] serialized = item
            .getItemMeta()
            .getPersistentDataContainer()
            .get(originalItemKey, PersistentDataType.BYTE_ARRAY);
        try {
            return ItemStack.deserializeBytes(serialized);
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().log(
                Level.WARNING,
                "Could not restore a PVE No Violence item for " +
                    player.getName() +
                    ".",
                exception
            );
            return item;
        }
    }

    private boolean isMarked(ItemStack item) {
        return (
            item != null &&
            item.hasItemMeta() &&
            item
                .getItemMeta()
                .getPersistentDataContainer()
                .has(originalItemKey, PersistentDataType.BYTE_ARRAY)
        );
    }

    private boolean isProhibited(ItemStack item) {
        return item != null && isProhibited(item.getType());
    }

    private boolean isProhibited(Material material) {
        String name = material.name();
        return (
            material == Material.BOW ||
            material == Material.TRIDENT ||
            name.endsWith("_HOE") ||
            name.endsWith("_SPEAR") ||
            name.equals("SPEAR")
        );
    }

    private Material replacementType(Material material) {
        if (isProhibited(material) || material.name().endsWith("_SWORD")) {
            return STONE_SWORD;
        }
        if (material.name().endsWith("_AXE")) {
            return STONE_AXE;
        }
        return null;
    }

    private boolean isEnabled(World world) {
        return enabledWorlds.contains(world);
    }

    private World getSenderWorld(CommandSender sender) {
        if (sender instanceof Player player) {
            return player.getWorld();
        }
        if (sender instanceof BlockCommandSender blockSender) {
            return blockSender.getBlock().getWorld();
        }
        return null;
    }
}
