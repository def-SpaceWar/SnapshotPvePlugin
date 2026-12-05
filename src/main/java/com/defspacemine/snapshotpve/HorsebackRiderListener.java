package com.defspacemine.snapshotpve;

import org.bukkit.entity.Damageable;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * Defers all damage taken by entities with the pvehorsebackrider tag to their mount.
 * If the entity is not riding anything, damage applies normally.
 */
public class HorsebackRiderListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();

        if (!entity.getScoreboardTags().contains("pvehorsebackrider")) {
            return;
        }

        Entity vehicle = entity.getVehicle();
        if (vehicle == null) {
            return;
        }

        double damage = event.getDamage() * PveLevelOneHorseback.HORSE_RESISTANCE_DAMAGE_MULTIPLIER;
        event.setCancelled(true);

        if (vehicle instanceof Damageable damageable) {
            damageable.damage(damage);
        }
    }
}
