package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.BinaryTagTypes;
import net.kyori.adventure.nbt.TagStringIO;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class PveBossTest {
    private static Player player(String... tags) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
            new Class<?>[] {Player.class}, (proxy, method, args) -> {
                if (method.getName().equals("getScoreboardTags")) {
                    return Set.of(tags);
                }
                throw new AssertionError("Unexpected player method: " + method.getName());
            });
    }

    @Test
    void difficultyUsesHighestRecognizedTagAcrossPlayers() {
        assertEquals(-1, PveBoss.difficulty(List.of(player("difficulty5"), player())));
        assertEquals(0, PveBoss.difficulty(List.of(player("difficulty0"))));
        assertEquals(4, PveBoss.difficulty(List.of(
            player("difficulty1", "difficulty4"), player("difficulty2", "difficulty3")
        )));
    }

    @Test
    void commandDoesNotSpawnWithoutDifficultyOrForUnknownLevel() {
        List<String> messages = new ArrayList<>();
        World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(),
            new Class<?>[] {World.class}, (proxy, method, args) -> {
                if (method.getName().equals("getPlayers")) {
                    return List.of(player("other"));
                }
                throw new AssertionError("Unexpected world method: " + method.getName());
            });
        Player sender = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
            new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
                case "hasPermission" -> true;
                case "getLocation" -> new Location(world, 0, 64, 0);
                case "sendMessage" -> {
                    messages.add((String) args[0]);
                    yield null;
                }
                default -> throw new AssertionError("Unexpected sender method: " + method.getName());
            });
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[] {Plugin.class}, (proxy, method, args) -> {
                throw new AssertionError("Unexpected plugin method: " + method.getName());
            });
        Command command = new Command("pveboss") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                throw new AssertionError("Command executor should not be called");
            }
        };
        PveBoss boss = new PveBoss(plugin);
        boss.onCommand(sender, command, "pveboss", new String[] {"1", "~", "~", "~"});
        boss.onCommand(sender, command, "pveboss", new String[] {"1.1", "~", "~", "~"});
        boss.onCommand(sender, command, "pveboss", new String[] {"2", "~", "~", "~"});
        assertEquals(List.of(
            "No player in this world has a difficulty0 through difficulty4 tag.",
            "No player in this world has a difficulty0 through difficulty4 tag.",
            "Only PVE boss levels 1 and 1.1 are supported."
        ), messages);
    }

    @Test
    void revenantUsesTheSameLoadoutsWithRedstoneTrims() {
        for (int difficulty = 0; difficulty <= 4; difficulty++) {
            PveBoss.Loadout keyholder = PveBoss.loadout(difficulty);
            PveBoss.Loadout revenant = PveBoss.revenantLoadout(difficulty);
            assertEquals(keyholder.mainHand(), revenant.mainHand());
            assertRedstoneTrim(keyholder.helmet(), revenant.helmet());
            assertRedstoneTrim(keyholder.chestplate(), revenant.chestplate());
            assertRedstoneTrim(keyholder.leggings(), revenant.leggings());
            assertRedstoneTrim(keyholder.boots(), revenant.boots());
        }
        assertThrows(IllegalArgumentException.class, () -> PveBoss.revenantLoadout(5));
    }

    private static void assertRedstoneTrim(PveBoss.ArmorSpec original, PveBoss.ArmorSpec actual) {
        if (original == null) {
            assertNull(actual);
        } else {
            assertEquals(new PveBoss.ArmorSpec(original.material(), "redstone", original.trimPattern()), actual);
        }
    }

    @Test
    void revenantHasVisibleGoldBoldNameAndIsAdult() {
        List<String> operations = new ArrayList<>();
        Zombie zombie = (Zombie) Proxy.newProxyInstance(
            Zombie.class.getClassLoader(), new Class<?>[] {Zombie.class},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "customName" -> assertEquals(
                        Component.text("The Revenant", NamedTextColor.GOLD, TextDecoration.BOLD), args[0]
                    );
                    case "setCustomNameVisible" -> assertEquals(true, args[0]);
                    case "setAdult" -> { }
                    default -> throw new AssertionError("Unexpected zombie method: " + method.getName());
                }
                operations.add(method.getName());
                return null;
            }
        );
        PveBoss.configureIdentity(zombie, true);
        assertEquals(List.of("customName", "setCustomNameVisible", "setAdult"), operations);
    }

    @Test
    void levelOneLoadoutsMatchEachDifficulty() {
        PveBoss.ArmorSpec helmet = new PveBoss.ArmorSpec(Material.GOLDEN_HELMET, "quartz", "coast");
        assertEquals(new PveBoss.Loadout(Material.TRIPWIRE_HOOK, helmet, null, null,
            new PveBoss.ArmorSpec(Material.NETHERITE_BOOTS, "amethyst", "bolt")), PveBoss.loadout(0));
        assertEquals(new PveBoss.Loadout(Material.TRIPWIRE_HOOK, helmet,
            new PveBoss.ArmorSpec(Material.GOLDEN_CHESTPLATE, "amethyst", "eye"),
            new PveBoss.ArmorSpec(Material.IRON_LEGGINGS, "resin", "silence"),
            new PveBoss.ArmorSpec(Material.GOLDEN_BOOTS, "resin", "sentry")), PveBoss.loadout(1));
        assertEquals(new PveBoss.Loadout(Material.TRIAL_KEY, helmet,
            new PveBoss.ArmorSpec(Material.IRON_CHESTPLATE, "resin", "eye"),
            new PveBoss.ArmorSpec(Material.GOLDEN_LEGGINGS, "resin", "silence"),
            new PveBoss.ArmorSpec(Material.IRON_BOOTS, "amethyst", "bolt")), PveBoss.loadout(2));
        assertEquals(new PveBoss.Loadout(Material.TRIAL_KEY, helmet,
            new PveBoss.ArmorSpec(Material.DIAMOND_CHESTPLATE, "amethyst", "eye"),
            new PveBoss.ArmorSpec(Material.IRON_LEGGINGS, "resin", "silence"),
            new PveBoss.ArmorSpec(Material.DIAMOND_BOOTS, "amethyst", "flow")), PveBoss.loadout(3));
        assertEquals(new PveBoss.Loadout(Material.OMINOUS_TRIAL_KEY, helmet,
            new PveBoss.ArmorSpec(Material.NETHERITE_CHESTPLATE, "amethyst", "eye"),
            new PveBoss.ArmorSpec(Material.NETHERITE_LEGGINGS, "amethyst", "silence"),
            new PveBoss.ArmorSpec(Material.NETHERITE_BOOTS, "amethyst", "flow")), PveBoss.loadout(4));
        assertThrows(IllegalArgumentException.class, () -> PveBoss.loadout(5));
    }

    @Test
    void armorGlintsEvenWhenCustomDataDisabledIt() {
        FakeArmor boots = new FakeArmor(Material.NETHERITE_BOOTS);
        FakeArmor leggings = new FakeArmor(Material.IRON_LEGGINGS);
        FakeArmor chest = new FakeArmor(Material.DIAMOND_CHESTPLATE);
        FakeArmor helmet = new FakeArmor(Material.GOLDEN_HELMET);
        ItemStack[] armor = {boots, leggings, chest, helmet};
        List<ItemStack[]> applied = new ArrayList<>();
        EntityEquipment equipment = (EntityEquipment) Proxy.newProxyInstance(
            EntityEquipment.class.getClassLoader(), new Class<?>[] {EntityEquipment.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getArmorContents" -> armor.clone();
                case "setArmorContents" -> {
                    applied.add((ItemStack[]) args[0]);
                    yield null;
                }
                default -> throw new AssertionError("Unexpected equipment method: " + method.getName());
            }
        );
        PveBoss.applyArmorGlint(equipment);
        assertTrue(boots.glint && leggings.glint && chest.glint && helmet.glint);
        assertEquals(1, applied.size());
        for (int i = 0; i < armor.length; i++) {
            assertTrue(armor[i] == applied.get(0)[i]);
        }
    }

    @Test
    void emptyArmorSlotsAreLeftEmpty() {
        FakeArmor boots = new FakeArmor(Material.NETHERITE_BOOTS);
        FakeArmor helmet = new FakeArmor(Material.GOLDEN_HELMET);
        FakeArmor air = new FakeArmor(Material.AIR);
        ItemStack[] armor = {boots, null, air, helmet};
        EntityEquipment equipment = (EntityEquipment) Proxy.newProxyInstance(
            EntityEquipment.class.getClassLoader(), new Class<?>[] {EntityEquipment.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getArmorContents" -> armor.clone();
                case "setArmorContents" -> {
                    ItemStack[] applied = (ItemStack[]) args[0];
                    assertNull(applied[1]);
                    assertTrue(applied[2] == air);
                    yield null;
                }
                default -> throw new AssertionError("Unexpected equipment method: " + method.getName());
            }
        );
        PveBoss.applyArmorGlint(equipment);
        assertTrue(boots.glint && helmet.glint);
        assertFalse(air.glint);
    }

    private static final class FakeArmor extends ItemStack {
        private final Material material;
        private boolean glint;
        private final ItemMeta meta = (ItemMeta) Proxy.newProxyInstance(
            ItemMeta.class.getClassLoader(), new Class<?>[] {ItemMeta.class},
            (proxy, method, args) -> {
                if (method.getName().equals("setEnchantmentGlintOverride")) {
                    glint = (Boolean) args[0];
                    return null;
                }
                throw new AssertionError("Unexpected item meta method: " + method.getName());
            }
        );

        FakeArmor(Material material) {
            this.material = material;
        }

        @Override
        public Material getType() {
            return material;
        }

        @Override
        public boolean isEmpty() {
            return material == Material.AIR;
        }

        @Override
        public ItemMeta getItemMeta() {
            return meta;
        }

        @Override
        public boolean setItemMeta(ItemMeta itemMeta) {
            return itemMeta == meta;
        }
    }

    @Test
    void customDataMergesCompoundsAndReplacesOtherValues() throws IOException {
        TagStringIO snbt = TagStringIO.tagStringIO();
        CompoundBinaryTag defaults = snbt.asCompound(
            "{id:\"minecraft:zombie\",equipment:{head:{id:\"minecraft:golden_helmet\"},"
                + "mainhand:{id:\"minecraft:tripwire_hook\"}},Health:20.0f,Tags:[\"old\"]}"
        );
        CompoundBinaryTag custom = PveBoss.parseExtra(
            "{equipment:{head:{id:\"minecraft:diamond_helmet\"}},Health:40.0f,Tags:[\"custom\"]}"
        );
        CompoundBinaryTag merged = PveBoss.merge(defaults, custom);
        assertEquals("minecraft:zombie", merged.getString("id"));
        assertEquals("minecraft:diamond_helmet", merged.getCompound("equipment").getCompound("head").getString("id"));
        assertEquals("minecraft:tripwire_hook", merged.getCompound("equipment").getCompound("mainhand").getString("id"));
        assertEquals(40.0f, merged.getFloat("Health"));
        assertEquals("custom", merged.getList("Tags").getString(0));
    }

    @Test
    void invalidDataAndEntityTypeOverridesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> PveBoss.parseExtra("{Health:"));
        assertThrows(IllegalArgumentException.class, () -> PveBoss.parseExtra("{id:\"minecraft:pig\"}"));
    }

    @Test
    void snbtBooleanIsRecognized() throws IOException {
        assertEquals(BinaryTagTypes.BYTE, PveBoss.parseExtra("{NoAI:true}").get("NoAI").type());
    }
}
