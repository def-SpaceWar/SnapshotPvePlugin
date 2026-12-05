package com.defspacemine.snapshotpve;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.TagStringIO;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntitySnapshot;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Team;

final class PveBoss implements CommandExecutor {
    private static final String USAGE = "Usage: /pveboss <level> <x> <y> <z> [snbt]";
    private final Plugin plugin;

    PveBoss(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("snapshotpve.boss")) {
            sender.sendMessage("You do not have permission to spawn PVE bosses.");
            return true;
        }
        if (args.length < 4) {
            sender.sendMessage(USAGE);
            return true;
        }
        if (!args[0].equals("1") && !args[0].equals("1.1")) {
            sender.sendMessage("Only PVE boss levels 1 and 1.1 are supported.");
            return true;
        }
        boolean revenant = args[0].equals("1.1");
        CommandSender source = sender;
        while (source instanceof ProxiedCommandSender proxied) {
            source = proxied.getCallee();
        }
        Location origin = PvePrologue.getSenderLocation(source);
        if (origin == null || origin.getWorld() == null) {
            sender.sendMessage("Run /pveboss as an entity or command block so its world is known.");
            return true;
        }
        World world = origin.getWorld();
        int difficulty = difficulty(world.getPlayers());
        if (difficulty < 0) {
            sender.sendMessage("No player in this world has a difficulty0 through difficulty4 tag.");
            return true;
        }
        Team team = plugin.getServer().getScoreboardManager().getMainScoreboard().getTeam("hunter");
        if (team == null) {
            sender.sendMessage("The hunter scoreboard team does not exist.");
            return true;
        }

        try {
            Location location = new Location(
                world,
                PvePrologue.parseCoordinate(args[1], "x", origin.getX()),
                PvePrologue.parseCoordinate(args[2], "y", origin.getY()),
                PvePrologue.parseCoordinate(args[3], "z", origin.getZ())
            );
            String nbt = String.join(" ", Arrays.copyOfRange(args, 4, args.length));
            CompoundBinaryTag extra = parseExtra(nbt);

            Zombie template = revenant
                ? world.createEntity(location, Husk.class)
                : world.createEntity(location, Zombie.class);
            configure(template, difficulty, revenant);
            EntitySnapshot initial = template.createSnapshot();
            if (initial == null) {
                throw new IllegalArgumentException("Could not create the boss template.");
            }
            CompoundBinaryTag base = TagStringIO.tagStringIO().asCompound(initial.getAsString());
            String merged = TagStringIO.tagStringIO().asString(merge(base, extra));
            EntitySnapshot snapshot = plugin.getServer().getEntityFactory().createEntitySnapshot(merged);
            EntityType expectedType = revenant ? EntityType.HUSK : EntityType.ZOMBIE;
            if (snapshot.getEntityType() != expectedType) {
                throw new IllegalArgumentException("The boss must remain a " + (revenant ? "husk." : "zombie."));
            }
            Entity boss = snapshot.createEntity(location);
            if (!boss.isInWorld()) {
                sender.sendMessage("The boss could not be spawned.");
                return true;
            }
            boolean configured = false;
            try {
                if (!(boss instanceof Zombie zombie)) {
                    throw new IllegalStateException("The spawned boss is not a zombie.");
                }
                applyArmorGlint(zombie.getEquipment());
                String requiredTag = revenant ? "secretHusk" : "keyholder";
                if (!boss.getScoreboardTags().contains(requiredTag) && !boss.addScoreboardTag(requiredTag)) {
                    sender.sendMessage("The boss could not receive its required " + requiredTag + " tag.");
                    return true;
                }
                team.addEntity(boss);
                configured = true;
            } finally {
                if (!configured) {
                    boss.remove();
                }
            }
        } catch (IOException | IllegalArgumentException | IllegalStateException exception) {
            sender.sendMessage("PVE boss error: " + exception.getMessage());
        }
        return true;
    }

    static int difficulty(List<Player> players) {
        int highest = -1;
        for (Player player : players) {
            Set<String> tags = player.getScoreboardTags();
            for (int i = 4; i > highest; i--) {
                if (tags.contains("difficulty" + i)) {
                    highest = i;
                    break;
                }
            }
        }
        return highest;
    }

    static CompoundBinaryTag parseExtra(String nbt) throws IOException {
        CompoundBinaryTag extra;
        try {
            extra = nbt.isBlank()
                ? CompoundBinaryTag.empty()
                : TagStringIO.tagStringIO().asCompound(nbt);
        } catch (StringIndexOutOfBoundsException exception) {
            throw new IllegalArgumentException("Invalid SNBT data.", exception);
        }
        if (extra.contains("id")) {
            throw new IllegalArgumentException("The entity id cannot be overridden.");
        }
        return extra;
    }

    static CompoundBinaryTag merge(CompoundBinaryTag base, CompoundBinaryTag extra) {
        CompoundBinaryTag.Builder result = CompoundBinaryTag.builder().put(base);
        for (var entry : extra) {
            BinaryTag old = base.get(entry.getKey());
            BinaryTag value = entry.getValue();
            if (old instanceof CompoundBinaryTag oldCompound && value instanceof CompoundBinaryTag newCompound) {
                value = merge(oldCompound, newCompound);
            }
            result.put(entry.getKey(), value);
        }
        return result.build();
    }

    static void applyArmorGlint(EntityEquipment equipment) {
        ItemStack[] armor = equipment.getArmorContents();
        for (ItemStack item : armor) {
            if (item == null || item.isEmpty()) {
                continue;
            }
            ItemMeta meta = item.getItemMeta();
            if (meta == null) {
                throw new IllegalStateException("Could not read the boss armor metadata.");
            }
            meta.setEnchantmentGlintOverride(true);
            if (!item.setItemMeta(meta)) {
                throw new IllegalStateException("Could not apply the boss armor glint.");
            }
        }
        equipment.setArmorContents(armor);
    }

    private static void configure(Zombie zombie, int difficulty, boolean revenant) {
        configureIdentity(zombie, revenant);
        EntityEquipment equipment = zombie.getEquipment();
        Loadout loadout = revenant ? revenantLoadout(difficulty) : loadout(difficulty);
        equipment.setItemInMainHand(new ItemStack(loadout.mainHand()));
        equipment.setHelmet(armor(loadout.helmet()));
        equipment.setChestplate(armor(loadout.chestplate()));
        equipment.setLeggings(armor(loadout.leggings()));
        equipment.setBoots(armor(loadout.boots()));
    }

    static void configureIdentity(Zombie zombie, boolean revenant) {
        zombie.customName(Component.text(
            revenant ? "The Revenant" : "The Keyholder",
            revenant ? NamedTextColor.GOLD : NamedTextColor.DARK_GREEN,
            TextDecoration.BOLD
        ));
        if (revenant) {
            zombie.setCustomNameVisible(true);
            zombie.setAdult();
        }
    }

    record ArmorSpec(Material material, String trimMaterial, String trimPattern) {}
    record Loadout(Material mainHand, ArmorSpec helmet, ArmorSpec chestplate, ArmorSpec leggings, ArmorSpec boots) {}

    static Loadout loadout(int difficulty) {
        ArmorSpec helmet = new ArmorSpec(Material.GOLDEN_HELMET, "quartz", "coast");
        return switch (difficulty) {
            case 0 -> new Loadout(Material.TRIPWIRE_HOOK, helmet, null, null,
                new ArmorSpec(Material.NETHERITE_BOOTS, "amethyst", "bolt"));
            case 1 -> new Loadout(Material.TRIPWIRE_HOOK, helmet,
                new ArmorSpec(Material.GOLDEN_CHESTPLATE, "amethyst", "eye"),
                new ArmorSpec(Material.IRON_LEGGINGS, "resin", "silence"),
                new ArmorSpec(Material.GOLDEN_BOOTS, "resin", "sentry"));
            case 2 -> new Loadout(Material.TRIAL_KEY, helmet,
                new ArmorSpec(Material.IRON_CHESTPLATE, "resin", "eye"),
                new ArmorSpec(Material.GOLDEN_LEGGINGS, "resin", "silence"),
                new ArmorSpec(Material.IRON_BOOTS, "amethyst", "bolt"));
            case 3 -> new Loadout(Material.TRIAL_KEY, helmet,
                new ArmorSpec(Material.DIAMOND_CHESTPLATE, "amethyst", "eye"),
                new ArmorSpec(Material.IRON_LEGGINGS, "resin", "silence"),
                new ArmorSpec(Material.DIAMOND_BOOTS, "amethyst", "flow"));
            case 4 -> new Loadout(Material.OMINOUS_TRIAL_KEY, helmet,
                new ArmorSpec(Material.NETHERITE_CHESTPLATE, "amethyst", "eye"),
                new ArmorSpec(Material.NETHERITE_LEGGINGS, "amethyst", "silence"),
                new ArmorSpec(Material.NETHERITE_BOOTS, "amethyst", "flow"));
            default -> throw new IllegalArgumentException("Unsupported difficulty.");
        };
    }

    static Loadout revenantLoadout(int difficulty) {
        Loadout original = loadout(difficulty);
        return new Loadout(
            original.mainHand(),
            redstoneTrim(original.helmet()),
            redstoneTrim(original.chestplate()),
            redstoneTrim(original.leggings()),
            redstoneTrim(original.boots())
        );
    }

    private static ArmorSpec redstoneTrim(ArmorSpec spec) {
        return spec == null ? null : new ArmorSpec(spec.material(), "redstone", spec.trimPattern());
    }

    private static ItemStack armor(ArmorSpec spec) {
        if (spec == null) {
            return null;
        }
        TrimMaterial trimMaterial = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_MATERIAL)
            .getOrThrow(Key.key("minecraft", spec.trimMaterial()));
        TrimPattern trimPattern = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_PATTERN)
            .getOrThrow(Key.key("minecraft", spec.trimPattern()));
        ItemStack item = new ItemStack(spec.material());
        ArmorMeta meta = (ArmorMeta) item.getItemMeta();
        meta.setTrim(new ArmorTrim(trimMaterial, trimPattern));
        item.setItemMeta(meta);
        return item;
    }
}
