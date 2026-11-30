package com.defspacemine.snapshotpve.pvekit;

import static com.defspacemine.snapshotpve.pvekit.KitAbilityUtil.*;

import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class Hunter extends PveKit {

    private static final String SHULKER_WORLD = "template_pve";
    private static final int SHULKER_X = 1;
    private static final int SHULKER_Y = 65;
    private static final int SHULKER_Z = 4;

    private static final int TARGET_COOLDOWN_TICKS = 15 * 20;
    private static final int DEXTERITY_COOLDOWN_TICKS = 30 * 20;
    private static final int DEXTERITY_DURATION_TICKS = 4 * 20;
    private static final int DEXTERITY_AMPLIFIER = 2; // Speed III

    // Arrow bonus scales linearly from +0% (point blank) to +50% at max distance.
    private static final double ARROW_MAX_BONUS = 0.5;
    private static final double ARROW_MAX_DISTANCE = 30.0;
    private static final double TARGET_DAMAGE_MULTIPLIER = 1.5;

    private static final String TARGET_ITEM = "hunter_target";
    private static final String DEXTERITY_ITEM = "hunter_dexterity";

    /** Hunter UUID -> currently targeted entity UUID. */
    private final Map<UUID, UUID> targets = new HashMap<>();

    private final ItemStack targetItem = createAbilityItem(
        Material.SPYGLASS,
        "Target",
        NamedTextColor.GOLD,
        PveKitListener.PVE_DATASTR_0,
        TARGET_ITEM
    );
    private final ItemStack dexterityItem = createAbilityItem(
        Material.SUGAR,
        "Dexterity",
        NamedTextColor.AQUA,
        PveKitListener.PVE_DATASTR_1,
        DEXTERITY_ITEM
    );

    public Hunter() {
        super(
            "hunter",
            "Hunter",
            "Pick off marked enemies from range with long-distance arrows."
        );
    }

    @Override
    public ItemStack getIcon() {
        return getIconFromShulker(
            SHULKER_WORLD,
            SHULKER_X,
            SHULKER_Y,
            SHULKER_Z
        );
    }

    @Override
    public void giveKit(Player player) {
        clearTarget(player.getUniqueId());
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        pdc.set(PveKitListener.PVE_DATA_0, PersistentDataType.INTEGER, 0);
        pdc.set(PveKitListener.PVE_DATA_1, PersistentDataType.INTEGER, 0);
        ManaKitListener.giveItemsFromShulker(
            player,
            SHULKER_WORLD,
            SHULKER_X,
            SHULKER_Y,
            SHULKER_Z
        );
    }

    @Override
    public void onCombatTick(Player player) {
        int targetTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_0,
            TARGET_COOLDOWN_TICKS
        );
        int dexterityTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_1,
            DEXTERITY_COOLDOWN_TICKS
        );

        giveWhenReady(
            player,
            targetTicks,
            TARGET_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_0,
            TARGET_ITEM,
            targetItem
        );
        giveWhenReady(
            player,
            dexterityTicks,
            DEXTERITY_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_1,
            DEXTERITY_ITEM,
            dexterityItem
        );

        tickTarget(player);

        sendActionBar(
            player,
            cooldownText("Target", NamedTextColor.GOLD, targetTicks, TARGET_COOLDOWN_TICKS),
            cooldownText("Dexterity", NamedTextColor.AQUA, dexterityTicks, DEXTERITY_COOLDOWN_TICKS)
        );
    }

    @Override
    public void onInteract(Player player, PlayerInteractEvent event) {
        if (
            event.getHand() != EquipmentSlot.HAND ||
            !event.getAction().isRightClick()
        ) {
            return;
        }

        ItemStack item = event.getItem();
        if (item == null || !item.hasItemMeta()) {
            return;
        }

        if (TARGET_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_0))) {
            event.setCancelled(true);
            if (useTarget(player)) {
                consumeHeldItem(player);
            }
            return;
        }

        if (DEXTERITY_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_1))) {
            event.setCancelled(true);
            if (useDexterity(player)) {
                consumeHeldItem(player);
            }
        }
    }

    /** Passive: arrow bonus by distance, plus the Target bonus for the Hunter's own hits. */
    @Override
    public void onDamageDealt(Player player, EntityDamageByEntityEvent event) {
        double multiplier = 1.0;

        if (
            event.getDamager() instanceof AbstractArrow arrow &&
            !(arrow instanceof Trident)
        ) {
            double distance = player
                .getLocation()
                .distance(event.getEntity().getLocation());
            multiplier +=
                ARROW_MAX_BONUS *
                (Math.min(distance, ARROW_MAX_DISTANCE) / ARROW_MAX_DISTANCE);
        }

        if (isTarget(player, event.getEntity())) {
            multiplier *= TARGET_DAMAGE_MULTIPLIER;
        }

        if (multiplier != 1.0) {
            event.setDamage(event.getDamage() * multiplier);
        }
    }

    /** Target bonus for damage dealt by the Hunter's allies (the Hunter is handled above). */
    @Override
    public void onDamageInWorld(
        Player player,
        Player attacker,
        Entity victim,
        EntityDamageByEntityEvent event
    ) {
        Player source = attacker != null ? attacker : resolveAttacker(event);
        if (source == null || source.equals(player)) {
            return;
        }
        if (isTarget(player, victim)) {
            event.setDamage(event.getDamage() * TARGET_DAMAGE_MULTIPLIER);
        }
    }

    private boolean useTarget(Player player) {
        if (!isReady(player, PveKitListener.PVE_DATA_0, TARGET_COOLDOWN_TICKS)) {
            return false;
        }

        UUID currentTarget = targets.get(player.getUniqueId());
        List<Mob> candidates = new ArrayList<>();
        for (Mob mob : player.getWorld().getEntitiesByClass(Mob.class)) {
            if (isEnemy(mob, player.getWorld()) && !mob.getUniqueId().equals(currentTarget)) {
                candidates.add(mob);
            }
        }
        if (candidates.isEmpty()) {
            player.sendMessage(
                Component.text("There are no enemies to target.", NamedTextColor.RED)
            );
            return false;
        }

        resetCooldown(player, PveKitListener.PVE_DATA_0);
        clearTarget(player.getUniqueId());

        Mob target = candidates.get(
            ThreadLocalRandom.current().nextInt(candidates.size())
        );
        target.setGlowing(true);
        targets.put(player.getUniqueId(), target.getUniqueId());
        player.sendMessage(
            Component.text("Target marked: ", NamedTextColor.GOLD).append(target.name())
        );
        return true;
    }

    private boolean useDexterity(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_1, DEXTERITY_COOLDOWN_TICKS)) {
            return false;
        }
        player.addPotionEffect(
            new PotionEffect(
                PotionEffectType.SPEED,
                DEXTERITY_DURATION_TICKS,
                DEXTERITY_AMPLIFIER
            ),
            true
        );
        return true;
    }

    private boolean isTarget(Player hunter, Entity entity) {
        UUID target = targets.get(hunter.getUniqueId());
        return target != null && target.equals(entity.getUniqueId());
    }

    /** Spawns the marker particles and drops the target once it dies. */
    private void tickTarget(Player player) {
        UUID targetId = targets.get(player.getUniqueId());
        if (targetId == null) {
            return;
        }
        Entity target = Bukkit.getEntity(targetId);
        if (target == null || !target.isValid() || target.isDead()) {
            targets.remove(player.getUniqueId());
            return;
        }
        if (target.getTicksLived() % 2 == 0) {
            Location above = target
                .getLocation()
                .add(0, target.getHeight() + 0.5, 0);
            target.getWorld().spawnParticle(Particle.FLAME, above, 2, 0.1, 0.05, 0.1, 0.0);
        }
    }

    private void clearTarget(UUID hunterId) {
        UUID old = targets.remove(hunterId);
        if (old != null) {
            Entity entity = Bukkit.getEntity(old);
            if (entity != null) {
                entity.setGlowing(false);
            }
        }
    }
}
