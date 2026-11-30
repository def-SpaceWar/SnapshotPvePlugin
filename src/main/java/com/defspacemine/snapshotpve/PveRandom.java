package com.defspacemine.snapshotpve;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongBinaryOperator;
import java.util.logging.Level;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

final class PveRandom implements CommandExecutor {
    private static final String USAGE =
        "Usage: /pverandom <lowest> <highest> <number> \"<command>\" [<number> \"<command>\" ...]";

    private final Plugin plugin;
    private final LongBinaryOperator draw;

    PveRandom(Plugin plugin) {
        this(plugin, (min, maxExclusive) -> ThreadLocalRandom.current().nextLong(min, maxExclusive));
    }

    PveRandom(Plugin plugin, LongBinaryOperator draw) {
        this.plugin = plugin;
        this.draw = draw;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("snapshotpve.random")) {
            sender.sendMessage("You do not have permission to run random commands.");
            return true;
        }
        if (args.length < 4) {
            sender.sendMessage(USAGE);
            return true;
        }

        Selection selection;
        try {
            selection = parse(args);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage("PVE random error: " + exception.getMessage());
            return true;
        }
        int selected = (int) draw.applyAsLong(selection.lowest(), (long) selection.highest() + 1);
        String commandToRun = selection.commands().get(selected);
        if (commandToRun == null) {
            return true;
        }
        try {
            if (!plugin.getServer().dispatchCommand(sender, commandToRun)) {
                sender.sendMessage("Could not run random command: " + commandToRun);
                plugin.getLogger().warning("Could not dispatch " + commandToRun);
            }
        } catch (CommandException exception) {
            sender.sendMessage("Could not run random command: " + commandToRun);
            plugin.getLogger().log(Level.WARNING, "Could not dispatch " + commandToRun, exception);
        }
        return true;
    }

    static Selection parse(String[] args) {
        int lowest = parseNumber(args[0]);
        int highest = parseNumber(args[1]);
        if (lowest > highest) {
            throw new IllegalArgumentException("The lowest number must not exceed the highest number.");
        }
        String mappings = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        Map<Integer, String> commands = new HashMap<>();
        int index = 0;
        while (index < mappings.length()) {
            while (index < mappings.length() && Character.isWhitespace(mappings.charAt(index))) {
                index++;
            }
            if (index == mappings.length()) {
                break;
            }
            int start = index;
            while (index < mappings.length() && !Character.isWhitespace(mappings.charAt(index))) {
                index++;
            }
            int number = parseNumber(mappings.substring(start, index));
            if (number < lowest || number > highest) {
                throw new IllegalArgumentException("Mapped numbers must be within the specified range.");
            }
            while (index < mappings.length() && Character.isWhitespace(mappings.charAt(index))) {
                index++;
            }
            if (index == mappings.length() || mappings.charAt(index++) != '"') {
                throw new IllegalArgumentException("Each number must be followed by a quoted command.");
            }
            StringBuilder text = new StringBuilder();
            boolean closed = false;
            while (index < mappings.length()) {
                char character = mappings.charAt(index++);
                if (character == '"') {
                    closed = true;
                    break;
                }
                if (character == '\\' && index < mappings.length()
                    && (mappings.charAt(index) == '"' || mappings.charAt(index) == '\\')) {
                    character = mappings.charAt(index++);
                }
                text.append(character);
            }
            if (!closed || (index < mappings.length() && !Character.isWhitespace(mappings.charAt(index)))) {
                throw new IllegalArgumentException("Each command must end with a closing quote.");
            }
            String commandText = text.toString().trim();
            if (commandText.startsWith("/")) {
                commandText = commandText.substring(1);
            }
            if (commandText.isBlank() || Character.isWhitespace(commandText.charAt(0))) {
                throw new IllegalArgumentException("Commands must not be empty.");
            }
            if (commands.putIfAbsent(number, commandText) != null) {
                throw new IllegalArgumentException("Each number may only be mapped once.");
            }
        }
        if (commands.isEmpty()) {
            throw new IllegalArgumentException("Provide at least one number and command.");
        }
        return new Selection(lowest, highest, commands);
    }

    private static int parseNumber(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Numbers must be whole 32-bit integers.", exception);
        }
    }

    record Selection(int lowest, int highest, Map<Integer, String> commands) {}
}
