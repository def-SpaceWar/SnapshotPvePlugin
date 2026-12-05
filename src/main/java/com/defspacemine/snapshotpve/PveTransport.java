package com.defspacemine.snapshotpve;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

final class PveTransport implements CommandExecutor {
    private static final String PERMISSION = "snapshotpve.transport";
    private static final String USAGE = "Usage: /pveTransport <selector> <x> <y> <z>";

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        CommandSender caller = sender;
        while (caller instanceof ProxiedCommandSender proxied) {
            caller = proxied.getCaller();
        }
        if (!(caller instanceof BlockCommandSender) && !caller.hasPermission(PERMISSION)) {
            sender.sendMessage("You do not have permission to transport PVE players.");
            return true;
        }
        if (args.length != 4) {
            sender.sendMessage(USAGE);
            return true;
        }

        double x;
        double y;
        double z;
        try {
            x = parseCoordinate(args[1]);
            y = parseCoordinate(args[2]);
            z = parseCoordinate(args[3]);
        } catch (NumberFormatException exception) {
            sender.sendMessage("Coordinates must be finite numbers.");
            return true;
        }

        List<Entity> selected;
        try {
            selected = Bukkit.selectEntities(sender, args[0]);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage("Invalid selector: " + args[0]);
            return true;
        }

        int moved = 0;
        for (Entity entity : new ArrayList<>(selected)) {
            if (!(entity instanceof Player player)) {
                continue;
            }
            PveLobbyType.PveLobbyInstance lobby = PveLobbyType.PveLobbyInstance.forWorld(player.getWorld());
            World destination = lobby == null ? null : lobby.world;
            // Players outside a lobby, or already in its main world, are left alone
            if (destination == null || destination.equals(player.getWorld())) {
                continue;
            }
            Location location = new Location(destination, x, y, z);
            location.setYaw(player.getLocation().getYaw());
            location.setPitch(player.getLocation().getPitch());
            player.teleport(location);
            moved++;
        }
        sender.sendMessage("Transported " + moved + " player(s) to their lobby world.");
        return true;
    }

    private static double parseCoordinate(String text) {
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) {
            throw new NumberFormatException(text);
        }
        return value;
    }
}
