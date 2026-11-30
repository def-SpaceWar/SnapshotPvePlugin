package com.defspacemine.snapshotpve.pvekit;

import static com.defspacemine.snapshotpve.pvekit.KitAbilityUtil.*;

import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class Heavyweight extends PveKit {

    private static final String SHULKER_WORLD = "template_pve";
    private static final int SHULKER_X = 0;
    private static final int SHULKER_Y = 65;
    private static final int SHULKER_Z = 4;

    private static final double REDUCTION_HEALTH_THRESHOLD = .8; // 8 hearts
    private static final double DAMAGE_MULTIPLIER = 0.5;

    private static final int STONEWALL_COOLDOWN_TICKS = 20 * 20;
    private static final int STONEWALL_DURATION_TICKS = 5 * 20;
    private static final int STEAMROLL_COOLDOWN_TICKS = 40 * 20;
    private static final int STEAMROLL_DURATION_TICKS = 10 * 20;
    // Absorption amplifier 1 = 8 absorption health = 4 hearts.
    private static final int STEAMROLL_AMPLIFIER = 1;

    private static final String STONEWALL_ITEM = "heavyweight_stonewall";
    private static final String STEAMROLL_ITEM = "heavyweight_steamroll";

    private final ItemStack stonewallItem = createAbilityItem(
        Material.BRICK,
        "Stonewall",
        NamedTextColor.GRAY,
        PveKitListener.PVE_DATASTR_0,
        STONEWALL_ITEM
    );
    private final ItemStack steamrollItem = createAbilityItem(
        Material.GOLD_INGOT,
        "Steamroll",
        NamedTextColor.YELLOW,
        PveKitListener.PVE_DATASTR_1,
        STEAMROLL_ITEM
    );

    public Heavyweight() {
        super(
            "heavyweight",
            "Heavyweight",
            "Shrug off damage and shield your team."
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
        int stonewallTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_0,
            STONEWALL_COOLDOWN_TICKS
        );
        int steamrollTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_1,
            STEAMROLL_COOLDOWN_TICKS
        );

        giveWhenReady(
            player,
            stonewallTicks,
            STONEWALL_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_0,
            STONEWALL_ITEM,
            stonewallItem
        );
        giveWhenReady(
            player,
            steamrollTicks,
            STEAMROLL_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_1,
            STEAMROLL_ITEM,
            steamrollItem
        );

        sendActionBar(
            player,
            cooldownText("Stonewall", NamedTextColor.GRAY, stonewallTicks, STONEWALL_COOLDOWN_TICKS),
            cooldownText("Steamroll", NamedTextColor.YELLOW, steamrollTicks, STEAMROLL_COOLDOWN_TICKS)
        );
    }

    /** Passive: 50% less damage while above 8 hearts. */
    @Override
    public void onDamageTaken(Player player, EntityDamageByEntityEvent event) {
        if (player.getHealth() / player.getMaxHealth() > REDUCTION_HEALTH_THRESHOLD) {
            event.setDamage(event.getDamage() * DAMAGE_MULTIPLIER);
        }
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

        if (STONEWALL_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_0))) {
            event.setCancelled(true);
            if (useStonewall(player)) {
                consumeHeldItem(player);
            }
            return;
        }

        if (STEAMROLL_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_1))) {
            event.setCancelled(true);
            if (useSteamroll(player)) {
                consumeHeldItem(player);
            }
        }
    }

    private boolean useStonewall(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_0, STONEWALL_COOLDOWN_TICKS)) {
            return false;
        }
        applyToAllies(
            player,
            new PotionEffect(
                PotionEffectType.RESISTANCE,
                STONEWALL_DURATION_TICKS,
                1
            )
        );
        return true;
    }

    private boolean useSteamroll(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_1, STEAMROLL_COOLDOWN_TICKS)) {
            return false;
        }
        player.addPotionEffect(
            new PotionEffect(
                PotionEffectType.ABSORPTION,
                STEAMROLL_DURATION_TICKS,
                STEAMROLL_AMPLIFIER
            ),
            true
        );
        return true;
    }
}
