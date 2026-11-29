package com.defspacemine.snapshotpve.pvekit;

import static com.defspacemine.snapshotpve.pvekit.KitAbilityUtil.*;

import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class Gladiator extends PveKit {

    private static final String SHULKER_WORLD = "template_pve";
    private static final int SHULKER_X = 2;
    private static final int SHULKER_Y = 65;
    private static final int SHULKER_Z = 4;
    private static final int SWORDS_UP_COOLDOWN_TICKS = 20 * 20;
    private static final int SWORDS_UP_DURATION_TICKS = 8 * 20;
    private static final int IRON_WILL_COOLDOWN_TICKS = 30 * 20;
    private static final double IRON_WILL_HEAL = 6.0;
    private static final String SWORDS_UP_ITEM = "gladiator_swords_up";
    private static final String IRON_WILL_ITEM = "gladiator_iron_will";

    // Neither weapons nor armor, so they don't get mixed up with real gear.
    private final ItemStack swordsUpItem = createAbilityItem(
        Material.BLAZE_POWDER,
        "Swords Up",
        NamedTextColor.GOLD,
        PveKitListener.PVE_DATASTR_0,
        SWORDS_UP_ITEM
    );
    private final ItemStack ironWillItem = createAbilityItem(
        Material.IRON_INGOT,
        "Iron Will",
        NamedTextColor.GRAY,
        PveKitListener.PVE_DATASTR_1,
        IRON_WILL_ITEM
    );

    public Gladiator() {
        super(
            "gladiator",
            "Gladiator",
            "Strengthen yourself and allies with decent recovery in combat."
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
        // Ability items are handed out by onCombatTick once the matching
        // cooldown finishes.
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
        int swordsUpTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_0,
            SWORDS_UP_COOLDOWN_TICKS
        );
        int ironWillTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_1,
            IRON_WILL_COOLDOWN_TICKS
        );

        giveWhenReady(
            player,
            swordsUpTicks,
            SWORDS_UP_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_0,
            SWORDS_UP_ITEM,
            swordsUpItem
        );
        giveWhenReady(
            player,
            ironWillTicks,
            IRON_WILL_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_1,
            IRON_WILL_ITEM,
            ironWillItem
        );

        sendActionBar(
            player,
            cooldownText("Swords Up", NamedTextColor.GOLD, swordsUpTicks, SWORDS_UP_COOLDOWN_TICKS),
            cooldownText("Iron Will", NamedTextColor.GRAY, ironWillTicks, IRON_WILL_COOLDOWN_TICKS)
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

        if (SWORDS_UP_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_0))) {
            event.setCancelled(true);
            if (useSwordsUp(player)) {
                consumeHeldItem(player);
            }
            return;
        }

        if (IRON_WILL_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_1))) {
            event.setCancelled(true);
            if (useIronWill(player)) {
                consumeHeldItem(player);
            }
        }
    }

    /** @return true if the ability was used (cooldown was ready). */
    private boolean useSwordsUp(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_0, SWORDS_UP_COOLDOWN_TICKS)) {
            return false;
        }
        applyToAllies(
            player,
            new PotionEffect(
                PotionEffectType.STRENGTH,
                SWORDS_UP_DURATION_TICKS,
                1
            )
        );
        return true;
    }

    /** @return true if the ability was used (cooldown was ready). */
    private boolean useIronWill(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_1, IRON_WILL_COOLDOWN_TICKS)) {
            return false;
        }
        double maxHealth = player.getAttribute(Attribute.MAX_HEALTH).getValue();
        player.setHealth(Math.min(player.getHealth() + IRON_WILL_HEAL, maxHealth));
        return true;
    }
}
