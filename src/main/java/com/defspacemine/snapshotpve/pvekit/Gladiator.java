package com.defspacemine.snapshotpve.pvekit;

import java.util.LinkedHashSet;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import com.defspacemine.snapshotpvp.manakit.ManaKitListener;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import com.defspacemine.snapshotpve.PveLobbyType;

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

    private final ItemStack swordsUpItem = createAbilityItem(
        Material.IRON_SWORD,
        "Swords Up",
        NamedTextColor.GOLD,
        PveKitListener.PVE_DATASTR_0,
        SWORDS_UP_ITEM
    );
    private final ItemStack ironWillItem = createAbilityItem(
        Material.IRON_CHESTPLATE,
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
        player.getInventory().addItem(swordsUpItem.clone(), ironWillItem.clone());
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

        player.sendActionBar(
            Component.text()
                .append(Component.text("Swords Up: ", NamedTextColor.GOLD))
                .append(
                    Component.text(
                        swordsUpTicks +
                            "/" +
                            SWORDS_UP_COOLDOWN_TICKS,
                        NamedTextColor.WHITE
                    )
                )
                .append(Component.text("  |  ", NamedTextColor.GRAY))
                .append(Component.text("Iron Will: ", NamedTextColor.GRAY))
                .append(
                    Component.text(
                        ironWillTicks +
                            "/" +
                            IRON_WILL_COOLDOWN_TICKS,
                        NamedTextColor.WHITE
                    )
                )
                .build()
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

        String ability = item
            .getItemMeta()
            .getPersistentDataContainer()
            .get(PveKitListener.PVE_DATASTR_0, PersistentDataType.STRING);
        if (SWORDS_UP_ITEM.equals(ability)) {
            event.setCancelled(true);
            useSwordsUp(player);
            return;
        }

        ability = item
            .getItemMeta()
            .getPersistentDataContainer()
            .get(PveKitListener.PVE_DATASTR_1, PersistentDataType.STRING);
        if (IRON_WILL_ITEM.equals(ability)) {
            event.setCancelled(true);
            useIronWill(player);
        }
    }

    private static ItemStack createAbilityItem(
        Material material,
        String name,
        NamedTextColor color,
        org.bukkit.NamespacedKey markerKey,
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

    private static int tickCooldown(
        Player player,
        org.bukkit.NamespacedKey key,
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

    private void useSwordsUp(Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        int ticks = pdc.getOrDefault(
            PveKitListener.PVE_DATA_0,
            PersistentDataType.INTEGER,
            0
        );
        if (ticks < SWORDS_UP_COOLDOWN_TICKS) {
            return;
        }

        pdc.set(PveKitListener.PVE_DATA_0, PersistentDataType.INTEGER, 0);
        Set<Player> allies = new LinkedHashSet<>();
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(player.getWorld());
        if (lobby != null) {
            for (Player ally : lobby.getPlayers()) {
                if (ally.getScoreboardTags().contains("playingPVE")) {
                    allies.add(ally);
                }
            }
        }
        allies.add(player);

        PotionEffect strength = new PotionEffect(
            PotionEffectType.STRENGTH,
            SWORDS_UP_DURATION_TICKS,
            1
        );
        for (Player ally : allies) {
            ally.addPotionEffect(strength, true);
        }
    }

    private void useIronWill(Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        int ticks = pdc.getOrDefault(
            PveKitListener.PVE_DATA_1,
            PersistentDataType.INTEGER,
            0
        );
        if (ticks < IRON_WILL_COOLDOWN_TICKS) {
            return;
        }

        pdc.set(PveKitListener.PVE_DATA_1, PersistentDataType.INTEGER, 0);
        double maxHealth = player.getAttribute(Attribute.MAX_HEALTH).getValue();
        player.setHealth(Math.min(player.getHealth() + IRON_WILL_HEAL, maxHealth));
    }
}
