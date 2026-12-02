package com.defspacemine.snapshotpve;

import com.defspacemine.snapshotpvp.SnapshotPvpPlugin;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Team;

/** Scales newly eligible hunters in the command's execution world. */
public class PveScale implements BasicCommand {
    private final Plugin plugin;
    private final NamespacedKey processedKey;

    PveScale(Plugin plugin) {
        this.plugin = plugin;
        this.processedKey = new NamespacedKey(plugin, "pvescale_processed");
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (args.length != 1) {
            sender.sendMessage(
                Component.text(
                    "Usage: /pvescale <mob|all>",
                    NamedTextColor.RED
                )
            );
            return;
        }
        boolean all = args[0].equalsIgnoreCase("all");
        EntityType type = all ? null : parseType(args[0]);
        if (!all && (type == null || type.getEntityClass() == null
            || !Mob.class.isAssignableFrom(type.getEntityClass()))) {
            sender.sendMessage(
                Component.text(
                    "Unknown mob type: " + args[0],
                    NamedTextColor.RED
                )
            );
            return;
        }
        World world = source.getLocation().getWorld();
        if (world == null) {
            sender.sendMessage(
                Component.text(
                    "The command has no execution world.",
                    NamedTextColor.RED
                )
            );
            return;
        }

        int players = countPlayers(world);
        List<Mob> originals = new ArrayList<>(
            world.getEntitiesByClass(Mob.class)
        );
        originals.removeIf(
            mob -> !isEligible(mob, type, processedKey, SnapshotPvpPlugin.getTeamE(mob))
        );
        Team hunter = originals.isEmpty()
            ? null
            : Bukkit.getScoreboardManager().getMainScoreboard().getTeam("hunter");
        if (!originals.isEmpty() && hunter == null) {
            sender.sendMessage(Component.text("The hunter team does not exist.", NamedTextColor.RED));
            return;
        }

        int extras;
        try {
            extras = scaleBatch(originals, players, processedKey,
                mob -> duplicate(mob, hunter, processedKey), PveScale::removeCopy);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not scale PVE mobs", exception);
            sender.sendMessage(Component.text("Could not scale PVE mobs: " + exception.getMessage(), NamedTextColor.RED));
            return;
        }
        sender.sendMessage(
            Component.text(
                "Scaled " +
                    originals.size() +
                    " mob(s) for " +
                    players +
                    " player(s): +" +
                    extras +
                    ".",
                NamedTextColor.GREEN
            )
        );
    }

    @Override
    public String permission() {
        return "snapshotpve.scale";
    }

    /** Scale in percent for a player count; 1 player leaves mobs unchanged */
    static int scalePercent(int players) {
        return switch (players) {
            case 0, 1 -> 100;
            case 2 -> 160;
            case 3 -> 220;
            case 4 -> 280;
            case 5 -> 300;
            default -> 350;
        };
    }

    /** Duplicates to add so the total is floor(mobs * scale) */
    static int extraMobs(int mobs, int players) {
        long extra = (long) mobs * scalePercent(players) / 100 - mobs;
        if (extra > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Too many mobs to scale.");
        }
        return (int) extra;
    }

    static boolean isEligible(Mob mob, EntityType type, NamespacedKey key, Team team) {
        return mob.isValid()
            && !mob.isDead()
            && (type == null || mob.getType() == type)
            && team != null
            && team.getName().equals("hunter")
            && !mob.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    static int scaleBatch(
        List<Mob> originals,
        int players,
        NamespacedKey key,
        Function<Mob, Mob> spawnCopy,
        Consumer<Mob> removeCopy
    ) {
        int extras = extraMobs(originals.size(), players);
        List<Mob> marked = new ArrayList<>();
        List<Mob> copies = new ArrayList<>();
        boolean complete = false;
        try {
            for (Mob original : originals) {
                original.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
                marked.add(original);
            }
            for (int i = 0; i < extras; i++) {
                copies.add(spawnCopy.apply(originals.get(i % originals.size())));
            }
            complete = true;
            return copies.size();
        } finally {
            if (!complete) {
                for (Mob copy : copies) {
                    removeCopy.accept(copy);
                }
                for (Mob original : marked) {
                    original.getPersistentDataContainer().remove(key);
                }
            }
        }
    }

    private static EntityType parseType(String name) {
        NamespacedKey key = NamespacedKey.fromString(
            name.toLowerCase(Locale.ROOT)
        );
        return key == null ? null : Registry.ENTITY_TYPE.get(key);
    }

    static World worldOf(CommandSender sender) {
        if (sender instanceof ProxiedCommandSender proxied) {
            return worldOf(proxied.getCallee());
        }
        if (sender instanceof BlockCommandSender block) {
            return block.getBlock().getWorld();
        }
        if (sender instanceof Entity entity) {
            return entity.getWorld();
        }
        return null;
    }

    // Players in the lobby owning this dimension, or just this dimension
    private static int countPlayers(World world) {
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(world);
        List<Player> players = lobby != null
            ? lobby.getLobbyPlayers()
            : world.getPlayers();
        int count = 0;
        for (Player player : players) {
            if (player.getGameMode() != GameMode.SPECTATOR) {
                count++;
            }
        }
        return count;
    }

    private static Mob duplicate(Mob original, Team hunterTeam, NamespacedKey key) {
        Entity copy = original.copy();
        boolean spawned = false;
        try {
            if (!(copy instanceof Mob clone)) {
                throw new IllegalStateException("The copied entity is not a mob.");
            }
            detachPassengers(clone, PveScale::removeCopyTree);
            clone.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            copyStats(original, clone);
            hunterTeam.addEntity(clone);
            if (!clone.spawnAt(original.getLocation(), CreatureSpawnEvent.SpawnReason.CUSTOM)
                || !clone.isInWorld()) {
                throw new IllegalStateException("A mob spawn was cancelled.");
            }
            hunterTeam.addEntity(clone);
            spawned = true;
            return clone;
        } finally {
            if (!spawned) {
                removeCopyTree(copy);
            }
        }
    }

    static void detachPassengers(Entity copy, Consumer<Entity> discard) {
        for (Entity passenger : new ArrayList<>(copy.getPassengers())) {
            if (!copy.removePassenger(passenger)) {
                throw new IllegalStateException("Could not detach a copied passenger.");
            }
            discard.accept(passenger);
        }
    }

    private static void removeCopyTree(Entity copy) {
        detachPassengers(copy, PveScale::removeCopyTree);
        removeCopy(copy);
    }

    private static void removeCopy(Entity copy) {
        Team team = SnapshotPvpPlugin.getTeamE(copy);
        if (team != null) {
            team.removeEntity(copy);
        }
        copy.remove();
    }

    private static void copyStats(Mob original, Mob clone) {
        if (original instanceof Slime from && clone instanceof Slime to) {
            to.setSize(from.getSize());
        }
        for (Attribute attribute : Registry.ATTRIBUTE) {
            AttributeInstance from = original.getAttribute(attribute);
            AttributeInstance to = clone.getAttribute(attribute);
            if (from == null || to == null) {
                continue;
            }
            to.setBaseValue(from.getBaseValue());
            for (AttributeModifier modifier : from.getModifiers()) {
                AttributeModifier existing = to.getModifier(modifier.getKey());
                if (!modifier.equals(existing)) {
                    if (existing != null) {
                        to.removeModifier(existing);
                    }
                    to.addModifier(modifier);
                }
            }
        }
        AttributeInstance maxHealth = clone.getAttribute(Attribute.MAX_HEALTH);
        double max = maxHealth == null ? original.getHealth() : maxHealth.getValue();
        clone.setHealth(Math.min(original.getHealth(), max));
    }
}
