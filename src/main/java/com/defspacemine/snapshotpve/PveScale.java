package com.defspacemine.snapshotpve;

import com.defspacemine.snapshotpvp.SnapshotPvpPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.scoreboard.Team;

/**
 * Scales the mob count in the executing command block's dimension by the
 * number of players: /pvescale
 */
public class PveScale implements CommandExecutor {

    @Override
    public boolean onCommand(
        CommandSender sender,
        Command command,
        String label,
        String[] args
    ) {
        if (args.length != 1) {
            sender.sendMessage(
                Component.text(
                    "Usage: /pvescale <mob|all>",
                    NamedTextColor.RED
                )
            );
            return true;
        }
        boolean all = args[0].equalsIgnoreCase("all");
        EntityType type = all ? null : parseType(args[0]);
        if (!all && type == null) {
            sender.sendMessage(
                Component.text(
                    "Unknown mob type: " + args[0],
                    NamedTextColor.RED
                )
            );
            return true;
        }
        World world = worldOf(sender);
        if (world == null) {
            sender.sendMessage(
                Component.text(
                    "Run /pvescale from a command block or entity.",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        int players = countPlayers(world);
        List<Mob> originals = new ArrayList<>(
            world.getEntitiesByClass(Mob.class)
        );
        originals.removeIf(
            mob -> !mob.isValid() || (!all && mob.getType() != type)
        );
        int extras = extraMobs(originals.size(), players);
        for (int i = 0; i < extras; i++) {
            duplicate(originals.get(i % originals.size()));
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
        return true;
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
        return mobs * scalePercent(players) / 100 - mobs;
    }

    private static EntityType parseType(String name) {
        NamespacedKey key = NamespacedKey.fromString(
            name.toLowerCase(Locale.ROOT)
        );
        return key == null ? null : Registry.ENTITY_TYPE.get(key);
    }

    private static World worldOf(CommandSender sender) {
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

    // The copy keeps position, equipment and tags; teams, attributes (incl.
    // size scale), health and slime size are re-applied explicitly
    private static void duplicate(Mob original) {
        Entity copy = original.copy(original.getLocation());
        if (copy instanceof Mob clone) {
            copyStats(original, clone);
        }
        Team team = SnapshotPvpPlugin.getTeamE(original);
        if (team != null) {
            team.addEntity(copy);
        }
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
                if (!to.getModifiers().contains(modifier)) {
                    to.addModifier(modifier);
                }
            }
        }
        AttributeInstance maxHealth = clone.getAttribute(Attribute.MAX_HEALTH);
        double max = maxHealth == null ? original.getHealth() : maxHealth.getValue();
        clone.setHealth(Math.min(original.getHealth(), max));
    }
}
