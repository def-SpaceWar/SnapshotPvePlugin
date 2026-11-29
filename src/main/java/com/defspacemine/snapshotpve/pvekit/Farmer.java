package com.defspacemine.snapshotpve.pvekit;

import static com.defspacemine.snapshotpve.pvekit.KitAbilityUtil.*;

import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import java.util.ArrayList;
import java.util.Set;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class Farmer extends PveKit {

    private static final String SHULKER_WORLD = "template_pve";
    private static final int SHULKER_X = -1;
    private static final int SHULKER_Y = 65;
    private static final int SHULKER_Z = 4;

    private static final int REGROWTH_COOLDOWN_TICKS = 40 * 20;
    private static final int REGROWTH_DURATION_TICKS = 10 * 20;
    private static final int CLEANSE_COOLDOWN_TICKS = 15 * 20;

    private static final String REGROWTH_ITEM = "farmer_regrowth";
    private static final String CLEANSE_ITEM = "farmer_cleanse";

    private static final Set<PotionEffectType> NEGATIVE_EFFECTS = Set.of(
        PotionEffectType.SLOWNESS,
        PotionEffectType.MINING_FATIGUE,
        PotionEffectType.NAUSEA,
        PotionEffectType.BLINDNESS,
        PotionEffectType.HUNGER,
        PotionEffectType.WEAKNESS,
        PotionEffectType.POISON,
        PotionEffectType.WITHER,
        PotionEffectType.LEVITATION,
        PotionEffectType.UNLUCK,
        PotionEffectType.DARKNESS,
        PotionEffectType.INFESTED,
        PotionEffectType.OOZING,
        PotionEffectType.WEAVING
    );

    private final ItemStack regrowthItem = createAbilityItem(
        Material.WHEAT,
        "Regrowth",
        NamedTextColor.GREEN,
        PveKitListener.PVE_DATASTR_0,
        REGROWTH_ITEM
    );
    private final ItemStack cleanseItem = createAbilityItem(
        Material.AMETHYST_SHARD,
        "Cleanse",
        NamedTextColor.LIGHT_PURPLE,
        PveKitListener.PVE_DATASTR_1,
        CLEANSE_ITEM
    );

    public Farmer() {
        super(
            "farmer",
            "Farmer",
            "Keep the whole team healthy and free of ailments."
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
        int regrowthTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_0,
            REGROWTH_COOLDOWN_TICKS
        );
        int cleanseTicks = tickCooldown(
            player,
            PveKitListener.PVE_DATA_1,
            CLEANSE_COOLDOWN_TICKS
        );

        giveWhenReady(
            player,
            regrowthTicks,
            REGROWTH_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_0,
            REGROWTH_ITEM,
            regrowthItem
        );
        giveWhenReady(
            player,
            cleanseTicks,
            CLEANSE_COOLDOWN_TICKS,
            PveKitListener.PVE_DATASTR_1,
            CLEANSE_ITEM,
            cleanseItem
        );

        sendActionBar(
            player,
            cooldownText("Regrowth", NamedTextColor.GREEN, regrowthTicks, REGROWTH_COOLDOWN_TICKS),
            cooldownText("Cleanse", NamedTextColor.LIGHT_PURPLE, cleanseTicks, CLEANSE_COOLDOWN_TICKS)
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

        if (REGROWTH_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_0))) {
            event.setCancelled(true);
            if (useRegrowth(player)) {
                consumeHeldItem(player);
            }
            return;
        }

        if (CLEANSE_ITEM.equals(getMarker(item, PveKitListener.PVE_DATASTR_1))) {
            event.setCancelled(true);
            if (useCleanse(player)) {
                consumeHeldItem(player);
            }
        }
    }

    private boolean useRegrowth(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_0, REGROWTH_COOLDOWN_TICKS)) {
            return false;
        }
        applyToAllies(
            player,
            new PotionEffect(
                PotionEffectType.REGENERATION,
                REGROWTH_DURATION_TICKS,
                0
            )
        );
        return true;
    }

    private boolean useCleanse(Player player) {
        if (!tryUse(player, PveKitListener.PVE_DATA_1, CLEANSE_COOLDOWN_TICKS)) {
            return false;
        }
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            if (NEGATIVE_EFFECTS.contains(effect.getType())) {
                player.removePotionEffect(effect.getType());
            }
        }
        return true;
    }
}
