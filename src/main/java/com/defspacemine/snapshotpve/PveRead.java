package com.defspacemine.snapshotpve;

import java.util.Arrays;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Lectern;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

final class PveRead implements CommandExecutor {
    private static final String USAGE =
        "Usage: /pveread <x> <y> <z> <if|unless> page matches <page|range> run <command...>";
    private final Plugin plugin;

    PveRead(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("snapshotpve.read")) {
            sender.sendMessage("You do not have permission to read PVE lecterns.");
            return true;
        }
        if (args.length < 9
            || (!args[3].equalsIgnoreCase("if") && !args[3].equalsIgnoreCase("unless"))
            || !args[4].equalsIgnoreCase("page")
            || !args[5].equalsIgnoreCase("matches")
            || !args[7].equalsIgnoreCase("run")) {
            sender.sendMessage(USAGE);
            return true;
        }

        String commandToRun = String.join(" ", Arrays.copyOfRange(args, 8, args.length)).trim();
        if (commandToRun.startsWith("/")) {
            commandToRun = commandToRun.substring(1);
        }
        if (commandToRun.isBlank() || Character.isWhitespace(commandToRun.charAt(0))) {
            sender.sendMessage("Provide a command after run.");
            return true;
        }

        Location origin = PvePrologue.getSenderLocation(sender);
        if (origin == null || origin.getWorld() == null) {
            sender.sendMessage("PVE lectern checks require a player, entity, or command block location.");
            return true;
        }

        PageRange range;
        int x;
        int y;
        int z;
        try {
            range = PageRange.parse(args[6]);
            x = blockCoordinate(args[0], "x", origin.getX());
            y = blockCoordinate(args[1], "y", origin.getY());
            z = blockCoordinate(args[2], "z", origin.getZ());
        } catch (IllegalArgumentException exception) {
            sender.sendMessage("PVE lectern error: " + exception.getMessage());
            return true;
        }
        World world = origin.getWorld();
        BlockState state = world.getBlockAt(x, y, z).getState();
        if (!(state instanceof Lectern lectern)) {
            sender.sendMessage("There is no lectern at the specified position.");
            return true;
        }
        if (lectern.getSnapshotInventory().isEmpty()) {
            sender.sendMessage("The lectern does not contain a book.");
            return true;
        }

        long page = (long) lectern.getPage() + 1;
        if (page < 1) {
            sender.sendMessage("The lectern has an invalid page number.");
            return true;
        }
        if (range.contains(page) == args[3].equalsIgnoreCase("if")) {
            try {
                if (!plugin.getServer().dispatchCommand(sender, commandToRun)) {
                    sender.sendMessage("Could not run command: " + commandToRun);
                    plugin.getLogger().warning("Could not dispatch " + commandToRun);
                }
            } catch (CommandException exception) {
                sender.sendMessage("Could not run command: " + commandToRun);
                plugin.getLogger().log(Level.WARNING, "Could not dispatch " + commandToRun, exception);
            }
        }
        return true;
    }

    private static int blockCoordinate(String input, String axis, double origin) {
        double coordinate = PvePrologue.parseCoordinate(input, axis, origin);
        double block = Math.floor(coordinate);
        if (block < Integer.MIN_VALUE || block > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Coordinate " + axis + " is outside the block range.");
        }
        return (int) block;
    }

    private record PageRange(int minimum, int maximum) {
        static PageRange parse(String input) {
            int separator = input.indexOf("..");
            if (separator < 0) {
                int page = parsePage(input);
                return new PageRange(page, page);
            }
            String lower = input.substring(0, separator);
            String upper = input.substring(separator + 2);
            if (lower.isEmpty() && upper.isEmpty()) {
                throw new IllegalArgumentException("Provide a page or a non-empty page range.");
            }
            int minimum = lower.isEmpty() ? 1 : parsePage(lower);
            int maximum = upper.isEmpty() ? Integer.MAX_VALUE : parsePage(upper);
            if (minimum > maximum) {
                throw new IllegalArgumentException("The page range minimum cannot exceed its maximum.");
            }
            return new PageRange(minimum, maximum);
        }

        private static int parsePage(String input) {
            if (!input.matches("[0-9]+")) {
                throw new IllegalArgumentException("Pages must be positive whole numbers.");
            }
            try {
                int page = Integer.parseInt(input);
                if (page > 0) {
                    return page;
                }
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Page number is too large.", exception);
            }
            throw new IllegalArgumentException("Pages must be positive whole numbers.");
        }

        boolean contains(long page) {
            return page >= minimum && page <= maximum;
        }
    }
}
