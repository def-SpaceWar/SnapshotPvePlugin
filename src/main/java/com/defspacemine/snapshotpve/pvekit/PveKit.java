package com.defspacemine.snapshotpve.pvekit;

import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public abstract class PveKit {

    protected final String id;
    protected final String displayName;
    protected final String description;

    public PveKit(String id, String displayName, String description) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
    }

    public final String getId() {
        return id;
    }

    public final String getDisplayName() {
        return displayName;
    }

    public final String getDescription() {
        return description;
    }

    public ItemStack getIcon() {
        return new ItemStack(Material.IRON_CHESTPLATE);
    }

    protected final ItemStack getIconFromShulker(int x, int y, int z) {
        return getIconFromShulker("template_pve", x, y, z);
    }

    protected final ItemStack getIconFromShulker(
        String worldName,
        int x,
        int y,
        int z
    ) {
        ItemStack icon = ManaKitListener.getItemFromShulker(
            26,
            worldName,
            x,
            y,
            z
        );
        if (icon == null || icon.getType().isAir()) {
            return new ItemStack(Material.IRON_CHESTPLATE);
        }

        ItemStack cleanIcon = icon.clone();
        ItemMeta meta = cleanIcon.getItemMeta();
        if (meta != null) {
            for (Enchantment enchantment : List.copyOf(
                meta.getEnchants().keySet()
            )) {
                meta.removeEnchant(enchantment);
            }
            meta.setEnchantmentGlintOverride(false);
            cleanIcon.setItemMeta(meta);
        }
        return cleanIcon;
    }

    public void giveKit(Player p) {}

    public void onCombatTick(Player p) {}

    public void onDamageInWorld(
        Player p,
        Player attacker,
        Entity victim,
        EntityDamageByEntityEvent e
    ) {}

    public void onDamageDealt(Player p, EntityDamageByEntityEvent e) {}

    public void onDamageTaken(Player p, EntityDamageByEntityEvent e) {}

    public void onInteract(Player p, PlayerInteractEvent e) {}

    public void onInteractEntity(Player p, PlayerInteractEntityEvent e) {}

    public void onConsume(Player p, PlayerItemConsumeEvent e) {}

    public void onProjectileHit(Player p, ProjectileHitEvent e) {}

    public void onShootBow(Player p, EntityShootBowEvent e) {}
}
