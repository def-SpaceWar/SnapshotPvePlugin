package com.defspacemine.snapshotpve;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Level;

import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

final class PveWait implements CommandExecutor, Listener {
    private final Plugin plugin;
    private final Set<PendingCommand> pending = new HashSet<>();
    private final Function<World, LobbyScope> lobbyForWorld;

    PveWait(Plugin plugin) {
        this(plugin, world -> {
            PveLobbyType.PveLobbyInstance lobby = PveLobbyType.PveLobbyInstance.forWorld(world);
            return lobby == null ? null : new LobbyScope(lobby, lobby.isLevelLoaded());
        });
    }

    PveWait(Plugin plugin, Function<World, LobbyScope> lobbyForWorld) {
        this.plugin = plugin;
        this.lobbyForWorld = lobbyForWorld;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("snapshotpve.wait")) {
            sender.sendMessage("You do not have permission to schedule commands.");
            return true;
        }
        boolean runCommand = args.length >= 3 && args[1].equalsIgnoreCase("run");
        if (args.length < 2 || (args.length != 2 && !runCommand)) {
            sender.sendMessage("Usage: /pvewait <delayTicks> <function|#function_tag> OR /pvewait <delayTicks> run <command...>");
            return true;
        }

        long delay;
        try {
            delay = Long.parseLong(args[0]);
            if (delay < 0 || delay > Integer.MAX_VALUE) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            sender.sendMessage("delayTicks must be a whole number between 0 and 2147483647.");
            return true;
        }
        String commandToRun;
        if (runCommand) {
            String commandText = String.join(" ", Arrays.copyOfRange(args, 2, args.length)).trim();
            if (commandText.startsWith("/")) {
                commandText = commandText.substring(1);
            }
            if (commandText.isBlank() || Character.isWhitespace(commandText.charAt(0))) {
                sender.sendMessage("Provide a command after run.");
                return true;
            }
            commandToRun = commandText;
        } else {
            String function = args[1];
            String key = function.startsWith("#") ? function.substring(1) : function;
            if (NamespacedKey.fromString(key) == null) {
                sender.sendMessage("Provide a valid Minecraft function name or #function tag.");
                return true;
            }
            commandToRun = "minecraft:function " + function;
        }

        World origin = PveScale.worldOf(sender);
        LobbyScope scope = origin == null ? null : lobbyForWorld.apply(origin);
        PendingCommand queued = new PendingCommand(sender, commandToRun, scope == null ? null : scope.lobby());
        queued.task = plugin.getServer().getScheduler().runTaskLater(plugin, queued, delay);
        pending.add(queued);
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        LobbyScope scope = lobbyForWorld.apply(event.getPlayer().getWorld());
        if (scope == null || !scope.levelLoaded()) {
            return;
        }
        Iterator<PendingCommand> iterator = pending.iterator();
        while (iterator.hasNext()) {
            PendingCommand queued = iterator.next();
            if (queued.lobby == scope.lobby()) {
                queued.task.cancel();
                iterator.remove();
            }
        }
    }

    record LobbyScope(Object lobby, boolean levelLoaded) {}

    private final class PendingCommand implements Runnable {
        private final CommandSender sender;
        private final String commandToRun;
        private final Object lobby;
        private BukkitTask task;

        private PendingCommand(CommandSender sender, String commandToRun, Object lobby) {
            this.sender = sender;
            this.commandToRun = commandToRun;
            this.lobby = lobby;
        }

        @Override
        public void run() {
            if (!pending.remove(this)) {
                return;
            }
            try {
                if (!plugin.getServer().dispatchCommand(sender, commandToRun)) {
                    sender.sendMessage("Could not run delayed command: " + commandToRun);
                    plugin.getLogger().warning("Could not dispatch " + commandToRun);
                }
            } catch (CommandException exception) {
                sender.sendMessage("Could not run delayed command: " + commandToRun);
                plugin.getLogger().log(Level.WARNING, "Could not dispatch " + commandToRun, exception);
            }
        }
    }
}
