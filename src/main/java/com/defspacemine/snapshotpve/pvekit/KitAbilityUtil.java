package com.defspacemine.snapshotpve.pvekit;

import com.defspacemine.snapshotpve.PveLobbyType;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scoreboard.Team;

/**
 * Shared helpers for the "cooldown finishes -> ability item appears -> using it
 * consumes the item" kit pattern (same behaviour as {@link Gladiator}).
 */
final class KitAbilityUtil {

    private KitAbilityUtil() {}

    static ItemStack createAbilityItem(
        Material material,
        String name,
        NamedTextColor color,
        NamespacedKey markerKey,
        String marker
    ) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(
            Component.text(name)
                .color(color)
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false)
        );
        meta.addEnchant(Enchantment.VANISHING_CURSE, 1, true);
        meta.getPersistentDataContainer().set(
            markerKey,
            PersistentDataType.STRING,
            marker
        );
        item.setItemMeta(meta);
        return item;
    }

    /** @return the ability marker stored on the item under the key, or null. */
    static String getMarker(ItemStack item, NamespacedKey markerKey) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item
            .getItemMeta()
            .getPersistentDataContainer()
            .get(markerKey, PersistentDataType.STRING);
    }

    static boolean hasAbilityItem(
        Player player,
        NamespacedKey markerKey,
        String marker
    ) {
        for (ItemStack stack : player.getInventory().getContents()) {
            if (marker.equals(getMarker(stack, markerKey))) {
                return true;
            }
        }
        return false;
    }

    /** Gives the ability item if the cooldown is finished and the player has none. */
    static void giveWhenReady(
        Player player,
        int ticks,
        int cooldownTicks,
        NamespacedKey markerKey,
        String marker,
        ItemStack item
    ) {
        if (
            ticks >= cooldownTicks &&
            !hasAbilityItem(player, markerKey, marker)
        ) {
            player.getInventory().addItem(item.clone());
        }
    }

    static int tickCooldown(
        Player player,
        NamespacedKey key,
        int cooldownTicks
    ) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        int ticks = Math.max(
            0,
            pdc.getOrDefault(key, PersistentDataType.INTEGER, 0)
        );
        ticks = Math.min(ticks + 1, cooldownTicks);
        pdc.set(key, PersistentDataType.INTEGER, ticks);
        return ticks;
    }

    static boolean isReady(Player player, NamespacedKey key, int cooldownTicks) {
        return (
            player
                .getPersistentDataContainer()
                .getOrDefault(key, PersistentDataType.INTEGER, 0) >=
            cooldownTicks
        );
    }

    static void resetCooldown(Player player, NamespacedKey key) {
        player
            .getPersistentDataContainer()
            .set(key, PersistentDataType.INTEGER, 0);
    }

    /** If the cooldown is ready, resets it and returns true. */
    static boolean tryUse(Player player, NamespacedKey key, int cooldownTicks) {
        if (!isReady(player, key, cooldownTicks)) {
            return false;
        }
        resetCooldown(player, key);
        return true;
    }

    static void consumeHeldItem(Player player) {
        player.getInventory().setItemInMainHand(null);
    }

    /** The player plus every other player in the lobby that is playing PVE. */
    static Set<Player> getAllies(Player player) {
        Set<Player> allies = new LinkedHashSet<>();
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(player.getWorld());
        // getPlayers() returns null once the lobby is being torn down
        List<Player> lobbyPlayers = lobby == null ? null : lobby.getPlayers();
        if (lobbyPlayers != null) {
            for (Player ally : lobbyPlayers) {
                if (ally.getScoreboardTags().contains("playingPVE")) {
                    allies.add(ally);
                }
            }
        }
        allies.add(player);
        return allies;
    }

    static void applyToAllies(Player player, PotionEffect effect) {
        for (Player ally : getAllies(player)) {
            ally.addPotionEffect(effect, true);
        }
    }

    /** Name of the scoreboard team that marks a mob as an enemy. */
    static final String ENEMY_TEAM = "hunter";

    /** An enemy is any valid mob in the given world that is on the "hunter" team. */
    static boolean isEnemy(Entity entity, World world) {
        if (
            !(entity instanceof Mob mob) ||
            !mob.isValid() ||
            mob.isDead() ||
            !mob.getWorld().equals(world)
        ) {
            return false;
        }
        Team team = Bukkit.getScoreboardManager()
            .getMainScoreboard()
            .getEntryTeam(mob.getUniqueId().toString());
        return team != null && ENEMY_TEAM.equals(team.getName());
    }

    /** The player responsible for the damage (melee or projectile), or null. */
    static Player resolveAttacker(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player direct) {
            return direct;
        }
        if (
            damager instanceof Projectile projectile &&
            projectile.getShooter() instanceof Player shooter
        ) {
            return shooter;
        }
        return null;
    }

    static Component cooldownText(
        String label,
        NamedTextColor color,
        int ticks,
        int cooldownTicks
    ) {
        return Component.text()
            .append(Component.text(label + ": ", color))
            .append(
                Component.text(ticks + "/" + cooldownTicks, NamedTextColor.WHITE)
            )
            .build();
    }

    static void sendActionBar(Player player, Component... parts) {
        player.sendActionBar(
            Component.join(
                JoinConfiguration.separator(
                    Component.text("  |  ", NamedTextColor.GRAY)
                ),
                parts
            )
        );
    }
}
