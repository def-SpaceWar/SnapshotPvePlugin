package com.defspacemine.snapshotpve.pvekit;

import static com.defspacemine.snapshotpve.pvekit.KitAbilityUtil.*;

import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

public final class Spearman extends PveKit {

    private static final String SHULKER_WORLD = "template_pve";
    private static final int SHULKER_X = -2;
    private static final int SHULKER_Y = 65;
    private static final int SHULKER_Z = 4;

    private static final int FOCUS_COOLDOWN_TICKS = 30 * 20;
    private static final int FOCUS_DURATION_TICKS = 6 * 20;
    private static final int FOCUS_AMPLIFIER = 1; // Haste II

    private static final int REPEL_COOLDOWN_TICKS = 20 * 20;
    private static final double REPEL_RADIUS = 4.0;
    private static final double REPEL_DAMAGE = 2.0; // 1 heart
    private static final double REPEL_HORIZONTAL_KNOCKBACK = 1.4;
    private static final double REPEL_VERTICAL_KNOCKBACK = 0.4;

    private static final int PINPOINT_COOLDOWN_TICKS = 40 * 20;
    private static final double PINPOINT_MULTIPLIER = 4.0;

    private static final double TRIDENT_SPLASH_RADIUS = 3.0;
    private static final double TRIDENT_SPLASH_DAMAGE = 6.0; // 3 hearts

    private static final String FOCUS_ITEM = "spearman_focus";
    private static final String REPEL_ITEM = "spearman_repel";
    private static final String PINPOINT_ITEM = "spearman_pinpoint";

    // The third ability needs its own cooldown/marker keys. If PveKitListener has
    // PVE_DATA_2 / PVE_DATASTR_2, you can swap these for them.
    private static final NamespacedKey PINPOINT_COOLDOWN_KEY = Objects.requireNonNull(
        NamespacedKey.fromString("snapshotpve:spearman_pinpoint_cd")
    );
    private static final NamespacedKey PINPOINT_MARKER_KEY = Objects.requireNonNull(
        NamespacedKey.fromString("snapshotpve:spearman_pinpoint_item")
    );

    /** Spearmen whose next melee hit deals 4x damage. */
    private final Set<UUID> pinpointArmed = new HashSet<>();

    /** True while this kit deals its own ability damage, so Pinpoint isn't consumed by it. */
    private boolean dealingAbilityDamage = false;

    private final ItemStack focusItem = createAbilityItem(
        Material.CLOCK,
        "Focus",
        NamedTextColor.YELLOW,
        PveKitListener.PVE_DATASTR_0,
        FOCUS_ITEM
    );
    private final ItemStack repelItem = createAbilityItem(
        Material.SLIME_BALL,
        "Repel",
        NamedTextColor.GREEN,
        PveKitListener.PVE_DATASTR_1,
        REPEL_ITEM
    );
    private final ItemStack pinpointItem = createAbilityItem(
        Material.COMPASS,
        "Pinpoint",
        NamedTextColor.RED,
        PINPOINT_MARKER_KEY,
        PINPOINT_ITEM
    );

    public Spearman() {
        super(
            "spearman",
            "Spearman",
            "Keep enemies at bay and land devastating strikes."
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
        pinpointArmed.remove(player.getUniqueId());
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        pdc.set(PveKitListener.PVE_DATA_0, PersistentDataType.INTEGER, 0);
        pdc.set(PveKitListener.PVE_DATA_1, PersistentDataType.INTEGER, 0);
        pdc.set(PINPOINT_COOLDOWN_KEY, PersistentDataType.INTEGER, 0);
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
        int focusTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_0,
            FOCUS_COOLDOWN_TICKS
        );
        int repelTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_1,
            REPEL_COOLDOWN_TICKS
        );
        int pinpointTicks = tickCooldown(
            player,
            PINPOINT_COOLDOWN_KEY,
            PINPOINT_COOLDOWN_TICKS
        );

        giveWhenReady(
            player,
            focusTicks,
            FOCUS_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_0,
            FOCUS_ITEM,
            focusItem
        );
        giveWhenReady(
            player,
            repelTicks,
            REPEL_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_1,
            REPEL_ITEM,
            repelItem
        );
        giveWhenReady(
            player,
            pinpointTicks,
            PINPOINT_COOLDOWN_TICKS,
            PINPOINT_MARKER_KEY,
            PINPOINT_ITEM,
            pinpointItem
        );

        Component pinpointText = pinpointArmed.contains(player.getUniqueId())
            ? Component.text()
                .append(Component.text("Pinpoint: ", NamedTextColor.RED))
                .append(Component.text("ARMED", NamedTextColor.WHITE))
                .build()
            : cooldownText("Pinpoint", NamedTextColor.RED, pinpointTicks, PINPOINT_COOLDOWN_TICKS);

        sendActionBar(
            player,
            cooldownText("Focus", NamedTextColor.YELLOW, focusTicks, FOCUS_COOLDOWN_TICKS),
            cooldownText("Repel", NamedTextColor.GREEN, repelTicks, REPEL_COOLDOWN_TICKS),
            pinpointText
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

        if (FOCUS_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_0))) {
            event.setCancelled(true);
            if (useFocus(player)) {
                consumeHeldItem(player);
            }
            return;
        }

        if (REPEL_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_1))) {
            event.setCancelled(true);
            if (useRepel(player)) {
                consumeHeldItem(player);
            }
            return;
        }

        if (PINPOINT_ITEM.equals(getMarker(item, PINPOINT_MARKER_KEY))) {
            event.setCancelled(true);
            if (usePinpoint(player)) {
                consumeHeldItem(player);
            }
        }
    }

    /** Pinpoint: the first melee hit after arming deals 4x damage. */
    @Override
    public void onDamageDealt(Player player, EntityDamageByEntityEvent event) {
        if (dealingAbilityDamage) {
            return;
        }
        if (
            !(event.getDamager() instanceof Player damager) ||
            !damager.equals(player)
        ) {
            return; // projectiles and other sources don't count as melee
        }
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            return;
        }
        if (!pinpointArmed.remove(player.getUniqueId())) {
            return;
        }

        event.setDamage(event.getDamage() * PINPOINT_MULTIPLIER);
        player.getWorld().playSound(
            player.getLocation(),
            Sound.ENTITY_PLAYER_ATTACK_CRIT,
            1.0f,
            0.8f
        );
    }

    /** Thrown tridents deal splash damage around where they land. */
    @Override
    public void onProjectileHit(Player player, ProjectileHitEvent event) {
        if (
            !(event.getEntity() instanceof Trident trident) ||
            !player.equals(trident.getShooter())
        ) {
            return;
        }

        Location impact = trident.getLocation();
        World world = impact.getWorld();
        Entity directHit = event.getHitEntity();

        dealingAbilityDamage = true;
        try {
            for (Entity nearby : world.getNearbyEntities(
                impact,
                TRIDENT_SPLASH_RADIUS,
                TRIDENT_SPLASH_RADIUS,
                TRIDENT_SPLASH_RADIUS
            )) {
                if (nearby.equals(directHit) || !isEnemy(nearby, world)) {
                    continue;
                }
                ((LivingEntity) nearby).damage(TRIDENT_SPLASH_DAMAGE, player);
            }
        } finally {
            dealingAbilityDamage = false;
        }

        world.spawnParticle(Particle.CRIT, impact, 30, 0.8, 0.5, 0.8, 0.2);
        world.playSound(impact, Sound.ITEM_TRIDENT_HIT, 1.0f, 1.0f);
    }

    private boolean useFocus(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_0, FOCUS_COOLDOWN_TICKS)) {
            return false;
        }
        applyToAllies(
            player,
            new PotionEffect(
                PotionEffectType.HASTE,
                FOCUS_DURATION_TICKS,
                FOCUS_AMPLIFIER
            )
        );
        return true;
    }

    private boolean useRepel(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_1, REPEL_COOLDOWN_TICKS)) {
            return false;
        }

        Location origin = player.getLocation();
        dealingAbilityDamage = true;
        try {
            for (Entity nearby : player.getNearbyEntities(
                REPEL_RADIUS,
                REPEL_RADIUS,
                REPEL_RADIUS
            )) {
                if (!isEnemy(nearby, player.getWorld())) {
                    continue;
                }
                LivingEntity living = (LivingEntity) nearby;

                Vector push = living
                    .getLocation()
                    .toVector()
                    .subtract(origin.toVector())
                    .setY(0);
                if (push.lengthSquared() < 1.0E-4) {
                    push = origin.getDirection().setY(0);
                }
                if (push.lengthSquared() < 1.0E-4) {
                    push = new Vector(1, 0, 0);
                }
                push.normalize()
                    .multiply(REPEL_HORIZONTAL_KNOCKBACK)
                    .setY(REPEL_VERTICAL_KNOCKBACK);

                living.damage(REPEL_DAMAGE, player);
                living.setVelocity(push); // after damage so our knockback wins
            }
        } finally {
            dealingAbilityDamage = false;
        }

        World world = origin.getWorld();
        world.spawnParticle(Particle.CLOUD, origin.add(0, 0.5, 0), 30, 1.5, 0.2, 1.5, 0.05);
        world.playSound(origin, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.0f, 0.8f);
        return true;
    }

    private boolean usePinpoint(Player player) {
        if (!tryUse(player, PINPOINT_COOLDOWN_KEY, PINPOINT_COOLDOWN_TICKS)) {
            return false;
        }
        pinpointArmed.add(player.getUniqueId());
        return true;
    }
}
