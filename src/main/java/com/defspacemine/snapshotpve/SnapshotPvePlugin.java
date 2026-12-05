package com.defspacemine.snapshotpve;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import com.github.retrooper.packetevents.PacketEvents;
import com.defspacemine.snapshotpvp.lobby.LobbyManager;
import com.defspacemine.snapshotpve.pvekit.PveKitListener;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

// Main lifecycle and command wiring for the PVE plugin
public class SnapshotPvePlugin extends JavaPlugin {

    // Handy shared handle for helpers that need the plugin instance
    public static SnapshotPvePlugin instance;
    private SnapshotPveCamera pveCamera;
    private PveKitListener pveKitListener;
    private PveBossBars pveBossBars;
    private PveNoViolence pveNoViolence;

    // Fail loudly when a helper runs before plugin startup
    public static SnapshotPvePlugin getInstance() {
        return Objects.requireNonNull(
            instance,
            "SnapshotPvePlugin is not enabled"
        );
    }

    @Override
    public void onLoad() {}

    // Hook up commands, the villager listener, and the PVE lobby type
    @Override
    public void onEnable() {
        instance = this;
        if (
            PacketEvents.getAPI() == null ||
            !PacketEvents.getAPI().isInitialized()
        ) {
            throw new IllegalStateException(
                "The PacketEvents plugin must be installed and initialized."
            );
        }
        pveCamera = new SnapshotPveCamera(this);
        pveKitListener = new PveKitListener(this);
        getServer().getPluginManager().registerEvents(pveKitListener, this);
        getServer().getPluginManager().registerEvents(new HorsebackRiderListener(), this);
        getServer().getPluginManager().registerEvents(new PveLevelOneHorseback(this), this);
        pveNoViolence = new PveNoViolence(this);
        getServer().getPluginManager().registerEvents(pveNoViolence, this);
        Objects.requireNonNull(
            getCommand("pvenoviolence"),
            "pveNoViolence command is missing from the plugin descriptor"
        ).setExecutor(pveNoViolence);
        Objects.requireNonNull(
            getCommand("pvetransport"),
            "pvetransport command is missing from the plugin descriptor"
        ).setExecutor(new PveTransport());
        Objects.requireNonNull(
            getCommand("pvecam"),
            "pvecam command is missing from the plugin descriptor"
        ).setExecutor(pveCamera);
        getServer().getPluginManager().registerEvents(pveCamera, this);
        // Checkpoint click-throughs and new prompts share one command
        Objects.requireNonNull(
            getCommand("pvecheckpoint"),
            "pvecheckpoint command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) -> {
            if (args.length == 2 && sender instanceof Player player) {
                return PveDialogue.handleChoice(player, args[0], args[1]);
            }
            return sendCheckpointPrompt(sender, args);
        });
        // Prologue line command, including optional appended text
        Objects.requireNonNull(
            getCommand("pveprologuedialogue"),
            "pvePrologueDialogue command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) -> {
            return sendDialogue(sender, args, false);
        });
        // DefSpaceMine-prefixed dialogue command
        Objects.requireNonNull(
            getCommand("pvedefdialogue"),
            "pveDefDialogue command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) -> {
            return sendDialogue(sender, args, true);
        });
        // Administrative level and PvP controls
        Objects.requireNonNull(
            getCommand("setpvelevel"),
            "setPveLevel command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) ->
            setPveLevel(sender, args)
        );
        Objects.requireNonNull(
            getCommand("startpvelevel"),
            "startPveLevel command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) ->
            startPveLevel(sender, args)
        );
        Objects.requireNonNull(
            getCommand("setpvepvp"),
            "setPvePvp command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) ->
            setPvePvp(sender, args)
        );
        // Track summoned entity dialogue and listen for spawns and right-clicks
        PvePrologue prologue = new PvePrologue();
        getServer().getPluginManager().registerEvents(prologue, this);
        Objects.requireNonNull(
            getCommand("pvesummon"),
            "pvesummon command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) ->
            prologue.summon(sender, args)
        );
        Objects.requireNonNull(
            getCommand("pvesummonuniversal"),
            "pvesummonuniversal command is missing from the plugin descriptor"
        ).setExecutor((sender, command, label, args) ->
            prologue.summon(sender, args)
        );
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
            event.registrar().register(
                "pveparticlerectangularspiral",
                "Create an ascending rectangular particle spiral.",
                new BasicCommand() {
                    @Override
                    public void execute(CommandSourceStack source, String[] args) {
                        prologue.particleRectangularSpiral(source, args);
                    }

                    @Override
                    public String permission() {
                        return "snapshotpve.particlespiral";
                    }
                }
            )
        );
        PveWait pveWait = new PveWait(this);
        Objects.requireNonNull(
            getCommand("pvewait"),
            "pvewait command is missing from the plugin descriptor"
        ).setExecutor(pveWait);
        getServer().getPluginManager().registerEvents(pveWait, this);
        Objects.requireNonNull(
            getCommand("pverandom"),
            "pverandom command is missing from the plugin descriptor"
        ).setExecutor(new PveRandom(this));
        Objects.requireNonNull(
            getCommand("pveexecute"),
            "pveexecute command is missing from the plugin descriptor"
        ).setExecutor(new PveExecute(this));
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
            event.registrar().register("pvescale", new PveScale(this))
        );
        Objects.requireNonNull(
            getCommand("pveboss"),
            "pveboss command is missing from the plugin descriptor"
        ).setExecutor(new PveBoss(this));
        Objects.requireNonNull(
            getCommand("pvebossmannequin"),
            "pvebossmannequin command is missing from the plugin descriptor"
        ).setExecutor(new PveBossmannequin(this));
        Objects.requireNonNull(
            getCommand("pveread"),
            "pveread command is missing from the plugin descriptor"
        ).setExecutor(new PveRead(this));
        Objects.requireNonNull(
            getCommand("pvesize"),
            "pvesize command is missing from the plugin descriptor"
        ).setExecutor(new PveSize(this));
        Objects.requireNonNull(
            getCommand("pvespiral"),
            "pvespiral command is missing from the plugin descriptor"
        ).setExecutor(new PveSpiral(this));
        pveBossBars = new PveBossBars(this);
        Objects.requireNonNull(
            getCommand("pvestandardbossbar"),
            "pvestandardbossbar command is missing from the plugin descriptor"
        ).setExecutor(pveBossBars);
        Objects.requireNonNull(
            getCommand("pvetimerbossbar"),
            "pvetimerbossbar command is missing from the plugin descriptor"
        ).setExecutor(pveBossBars);
        getServer().getPluginManager().registerEvents(pveBossBars, this);
        LobbyManager.registeredLobbies.add(new PveLobbyType());
    }

    public PveKitListener getPveKitListener() {
        return Objects.requireNonNull(
            pveKitListener,
            "PVE kit listener is not initialized"
        );
    }

    PveBossBars getPveBossBars() {
        return Objects.requireNonNull(pveBossBars, "PVE boss bars are not initialized");
    }

    PveNoViolence getPveNoViolence() {
        return Objects.requireNonNull(pveNoViolence, "PVE No Violence is not initialized");
    }

    // Toggle PvP across all loaded PVE dimensions
    private boolean setPvePvp(CommandSender sender, String[] args) {
        if (!sender.hasPermission("snapshotpve.setpvp")) {
            sender.sendMessage(
                Component.text(
                    "You do not have permission to change PVE PvP.",
                    NamedTextColor.RED
                )
            );
            return true;
        }
        if (args.length != 1) {
            sender.sendMessage("Usage: /setpvepvp <true|false>");
            return true;
        }

        boolean enabled;
        // Parse strictly so typos don't accidentally flip the setting
        if (args[0].equalsIgnoreCase("true")) {
            enabled = true;
        } else if (args[0].equalsIgnoreCase("false")) {
            enabled = false;
        } else {
            sender.sendMessage("PvP must be true or false.");
            return true;
        }

        // Return the number of touched dimensions for useful feedback
        int updatedWorlds = PveLobbyType.PveLobbyInstance.setPvpForAllLobbies(
            enabled
        );
        if (updatedWorlds == 0) {
            sender.sendMessage(
                Component.text(
                    "No loaded PVE lobby dimension worlds were found.",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        sender.sendMessage(
            Component.text(
                "PvP is now " +
                    (enabled ? "enabled" : "disabled") +
                    " in " +
                    updatedWorlds +
                    " loaded PVE dimension world(s).",
                NamedTextColor.GREEN
            )
        );
        return true;
    }

    // Change the saved level selection for an active lobby
    private boolean setPveLevel(CommandSender sender, String[] args) {
        if (!sender.hasPermission("snapshotpve.setlevel")) {
            sender.sendMessage(
                Component.text(
                    "You do not have permission to change the PVE level.",
                    NamedTextColor.RED
                )
            );
            return true;
        }
        if (args.length < 1 || args.length > 2) {
            sender.sendMessage("Usage: /setPveLevel <level> [pveWorld]");
            sender.sendMessage("Available levels: " + availableLevels());
            return true;
        }

        PveLobbyType.CurrentLevel level;
        // Convert the numeric argument to one of the configured levels
        try {
            level = PveLobbyType.CurrentLevel.fromNumber(
                Integer.parseInt(args[0])
            );
        } catch (NumberFormatException exception) {
            level = null;
        }
        if (level == null) {
            sender.sendMessage("Level must be one of: " + availableLevels());
            return true;
        }

        // Use the named world when supplied, otherwise the player's current world
        World targetWorld;
        if (args.length == 2) {
            targetWorld = Bukkit.getWorld(args[1]);
        } else if (sender instanceof Player player) {
            targetWorld = player.getWorld();
        } else {
            sender.sendMessage(
                "Specify a loaded PVE world when running this command from console."
            );
            return true;
        }
        if (targetWorld == null) {
            sender.sendMessage("That world is not loaded.");
            return true;
        }
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(targetWorld);
        if (lobby == null) {
            sender.sendMessage(
                "That world is not associated with an active PVE lobby."
            );
            return true;
        }

        // Unload the old map, then save the selected level
        lobby.switchLevel(level);
        sender.sendMessage(
            Component.text(
                "PVE level for " +
                    lobby.getWorld().getName() +
                    " is now " +
                    level.levelNumber +
                    ".",
                NamedTextColor.GREEN
            )
        );
        return true;
    }

    // Place the selected level map into its lobby dimension
    private boolean startPveLevel(CommandSender sender, String[] args) {
        if (!sender.hasPermission("snapshotpve.startlevel")) {
            sender.sendMessage(
                Component.text(
                    "You do not have permission to start the PVE level.",
                    NamedTextColor.RED
                )
            );
            return true;
        }
        if (args.length > 1) {
            sender.sendMessage("Usage: /startPveLevel [pveWorld]");
            return true;
        }

        // Console needs an explicit world; players can use their current one
        World targetWorld;
        if (args.length == 1) {
            targetWorld = Bukkit.getWorld(args[0]);
        } else if (sender instanceof Player player) {
            targetWorld = player.getWorld();
        } else {
            sender.sendMessage(
                "Specify a loaded PVE world when running this command from console."
            );
            return true;
        }
        if (targetWorld == null) {
            sender.sendMessage("That world is not loaded.");
            return true;
        }
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(targetWorld);
        if (lobby == null) {
            sender.sendMessage(
                "That world is not associated with an active PVE lobby."
            );
            return true;
        }

        if (lobby.startNewRun()) {
            sender.sendMessage(
                Component.text(
                    "Started PVE level " +
                        lobby.currentLevel.levelNumber +
                        " in " +
                        lobby.getWorld().getName() +
                        ".",
                    NamedTextColor.GREEN
                )
            );
        } else {
            sender.sendMessage(
                Component.text(
                    "Could not start the PVE level. It may already be running, or a required world is not loaded.",
                    NamedTextColor.RED
                )
            );
        }
        return true;
    }

    // List configured level numbers for command feedback
    private static String availableLevels() {
        return Arrays.stream(PveLobbyType.CurrentLevel.values())
            .map(level -> Integer.toString(level.levelNumber))
            .collect(Collectors.joining(", "));
    }

        /** PVE players in the sender's world, or online PVE players for console */
    private List<Player> getDialogueTargets(CommandSender sender) {
        World senderWorld = null;
        // Command blocks and minecarts carry a world; console does not
        switch (sender) {
            case BlockCommandSender block -> senderWorld = block
                .getBlock()
                .getWorld();
            case Entity entity -> senderWorld = entity.getWorld();
            default -> {
            }
        }

        Collection<? extends Player> candidates = senderWorld == null
            ? Bukkit.getOnlinePlayers()
            : senderWorld.getPlayers();

        // Keep only active PVE participants from that audience
        List<Player> targets = new ArrayList<>();
        for (Player player : candidates) {
            if (PveDialogue.hasPveTag(player)) {
                targets.add(player);
            }
        }
        return targets;
    }

    // Parse and schedule one of the colored dialogue commands
    private boolean sendDialogue(
        CommandSender sender,
        String[] args,
        boolean includeDefSpaceMine
    ) {
        String commandName = includeDefSpaceMine
            ? "pveDefDialogue"
            : "pvePrologueDialogue";
        if (args.length < 6) {
            sendDialogueSyntaxError(
                sender,
                commandName,
                "Missing required arguments."
            );
            return true;
        }

        // Delay is in server ticks, and can't be negative
        long delayTicks;
        try {
            delayTicks = Long.parseLong(args[0]);
            if (delayTicks < 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            sender.sendMessage("Delay must be a non-negative number of ticks.");
            return true;
        }

        // Restrict colors to Adventure's named colors
        NamedTextColor color = NamedTextColor.NAMES.value(
            args[1].toLowerCase(java.util.Locale.ROOT)
        );
        if (color == null) {
            sender.sendMessage(
                "Use a named color, such as RED, GOLD, or GREEN."
            );
            return true;
        }

        // Sound and volume/pitch are optional-ish but still validated up front
        Sound sound;
        try {
            sound = parseSound(args[2]);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(exception.getMessage());
            return true;
        }

        float volume;
        float pitch;
        try {
            volume = parseSoundSetting(args[3], "volume", true);
            pitch = parseSoundSetting(args[4], "pitch", false);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(exception.getMessage());
            return true;
        }

        int messageEnd = args.length;
        String runCommand = null;
        int runIndex = findMarker(args, 5, messageEnd, "run=");
        if (runIndex >= 0) {
            runCommand = joinSection(args, runIndex, messageEnd, "run=").trim();
            if (runCommand.isEmpty()) {
                sendDialogueSyntaxError(
                    sender,
                    commandName,
                    "run= requires a console command."
                );
                return true;
            }
            if (!sender.hasPermission("snapshotpve.summon.console")) {
                sender.sendMessage(
                    Component.text(
                        "You do not have permission to run console commands from dialogue.",
                        NamedTextColor.RED
                    )
                );
                return true;
            }
            messageEnd = runIndex;
        }
        String targetSelector = null;
        // Pull the selector off the end so it doesn't become dialogue text
        if (
            !includeDefSpaceMine &&
            messageEnd > 5 &&
            args[messageEnd - 1].regionMatches(true, 0, "target=", 0, 7)
        ) {
            targetSelector = args[messageEnd - 1].substring(7);
            if (!targetSelector.startsWith("@")) {
                sendDialogueSyntaxError(
                    sender,
                    commandName,
                    "target= must be a Minecraft selector such as @a, @p, @r, or @e."
                );
                return true;
            }
            messageEnd--;
        }
        int appendIndex = findMarker(args, 5, messageEnd, "append=");
        String dialogue = String.join(
            " ",
            java.util.Arrays.copyOfRange(
                args,
                5,
                appendIndex < 0 ? messageEnd : appendIndex
            )
        );
        NamedTextColor appendedColor = null;
        TextDecoration appendedStyle = null;
        String appendedDialogue = null;
        if (appendIndex >= 0) {
            // Appended text has its own color/style pair
            if (appendIndex + 3 >= messageEnd) {
                sendDialogueSyntaxError(
                    sender,
                    commandName,
                    "append= requires a color, style, and text."
                );
                return true;
            }
            appendedColor = NamedTextColor.NAMES.value(
                args[appendIndex + 1].toLowerCase(java.util.Locale.ROOT)
            );
            if (appendedColor == null) {
                sendDialogueSyntaxError(
                    sender,
                    commandName,
                    "Invalid append color; use a named color such as RED, GOLD, or GREEN."
                );
                return true;
            }
            try {
                appendedStyle = parseStyle(args[appendIndex + 2]);
            } catch (IllegalArgumentException exception) {
                sendDialogueSyntaxError(
                    sender,
                    commandName,
                    "Invalid append style. " + exception.getMessage()
                );
                return true;
            }
            appendedDialogue = String.join(
                " ",
                java.util.Arrays.copyOfRange(args, appendIndex + 3, messageEnd)
            );
            if (appendedDialogue.isBlank()) {
                sendDialogueSyntaxError(
                    sender,
                    commandName,
                    "append= text cannot be empty."
                );
                return true;
            }
        }
        if (dialogue.isBlank()) {
            sendDialogueSyntaxError(
                sender,
                commandName,
                "Provide message text before append=."
            );
            return true;
        }
        // Default recipients follow the sender's PVE lobby
        Collection<? extends Player> targets =
            targetSelector == null
                ? getDialogueTargets(sender)
                : selectPlayerTargets(sender, targetSelector);
        if (targets == null) {
            return true;
        }
        if (!includeDefSpaceMine) {
            targets = targets
                .stream()
                .filter(player -> !PveDialogue.prologueBlocked(player))
                .toList();
            if (targets.isEmpty()) {
                return true;
            }
        }
        if (runCommand != null) {
            String commandToRun = runCommand;
            Component message = PveDialogue.dialogueComponent(
                color,
                dialogue,
                appendedColor,
                appendedStyle,
                appendedDialogue,
                includeDefSpaceMine
            );
            BukkitTask runTask = PveDialogue.sendToTargetsDelayed(
                targets,
                message,
                sound,
                volume,
                pitch,
                delayTicks,
                () -> dispatchDialogueCommand(sender, commandToRun)
            );
            if (!includeDefSpaceMine) {
                PveDialogue.trackPrologueTask(targets, runTask);
            }
        } else {
            for (Player player : targets) {
                // Route to the appropriate shared renderer
                if (includeDefSpaceMine) {
                    if (appendedDialogue != null) {
                        PveDialogue.sendDefAppendedDelayed(
                            player,
                            color,
                            dialogue,
                            appendedColor,
                            appendedStyle,
                            appendedDialogue,
                            sound,
                            volume,
                            pitch,
                            delayTicks
                        );
                    } else {
                        PveDialogue.sendDefDelayed(
                            player,
                            color,
                            dialogue,
                            sound,
                            volume,
                            pitch,
                            delayTicks
                        );
                    }
                } else if (appendedDialogue != null) {
                    PveDialogue.trackPrologueTask(
                        List.of(player),
                        PveDialogue.sendAppendedDelayed(
                            player,
                            color,
                            dialogue,
                            appendedColor,
                            appendedStyle,
                            appendedDialogue,
                            sound,
                            volume,
                            pitch,
                            delayTicks
                        )
                    );
                } else {
                    PveDialogue.trackPrologueTask(
                        List.of(player),
                        PveDialogue.sendDelayed(
                            player,
                            color,
                            null,
                            dialogue,
                            sound,
                            volume,
                            pitch,
                            delayTicks
                        )
                    );
                }
            }
        }
        return true;
    }

    private void dispatchDialogueCommand(
        CommandSender sender,
        String command
    ) {
        String commandToDispatch = command.startsWith("/")
            ? command.substring(1)
            : command;
        CommandSender commandSender = sender instanceof BlockCommandSender
            ? sender
            : Bukkit.getConsoleSender();
        if (!Bukkit.dispatchCommand(commandSender, commandToDispatch)) {
            getLogger().warning(
                "Could not dispatch a dialogue command: " + commandToDispatch
            );
        }
    }

    // One concise error path with the right command name in the usage line
    private void sendDialogueSyntaxError(
        CommandSender sender,
        String commandName,
        String error
    ) {
        sender.sendMessage("Syntax error: " + error);
        sender.sendMessage(
            "Usage: /" +
                commandName +
                " <delayTicks> <color> <sound|NONE> <volume> <pitch> <message...>" +
                " [append=<color> <style|NONE> <text...>]" +
                (commandName.equals("pvePrologueDialogue")
                    ? " [target=<selector>]"
                    : "") +
                " [run=<console-command...>]"
        );
    }

    // Parse a checkpoint prompt with legacy Yes/No or custom choice options
    private boolean sendCheckpointPrompt(CommandSender sender, String[] args) {
        int messageIndex = findMarker(args, 6, "message=");
        if (args.length < 7 || messageIndex < 0) {
            sender.sendMessage(
                "Usage: /pvecheckpoint <delayTicks> <color> <style|NONE> <sound|NONE> " +
                    "<volume> <pitch> " +
                    "[option=<label>%<color>%<style|NONE>%<command...> ...] " +
                    "message=<dialogue...> " +
                    "[target=<selector>] [scope=PLAYER|EVERYONE]"
            );
            return true;
        }

        List<Integer> optionStarts = new ArrayList<>();
        for (int i = 6; i < messageIndex; i++) {
            if (args[i].regionMatches(true, 0, "option=", 0, 7)) {
                optionStarts.add(i);
            }
        }
        int yesIndex = findMarker(args, 6, messageIndex, "yes=");
        int noIndex = findMarker(args, 6, messageIndex, "no=");
        List<PveDialogue.ChoiceOption> choiceOptions;
        if (!optionStarts.isEmpty()) {
            if (
                optionStarts.get(0) != 6 ||
                yesIndex >= 0 ||
                noIndex >= 0
            ) {
                sender.sendMessage(
                    "Use one or more option= entries, or the legacy yes=/no= entries, but not both."
                );
                return true;
            }
            choiceOptions = new ArrayList<>(optionStarts.size());
            try {
                for (int i = 0; i < optionStarts.size(); i++) {
                    int optionEnd = i + 1 < optionStarts.size()
                        ? optionStarts.get(i + 1)
                        : messageIndex;
                    choiceOptions.add(
                        parseCheckpointOption(
                            joinSection(
                                args,
                                optionStarts.get(i),
                                optionEnd,
                                "option="
                            )
                        )
                    );
                }
            } catch (IllegalArgumentException exception) {
                sender.sendMessage(exception.getMessage());
                return true;
            }
        } else if (yesIndex >= 0 || noIndex >= 0) {
            if (yesIndex != 6 || noIndex <= yesIndex) {
                sender.sendMessage(
                    "Legacy choices must provide yes= and no= before message=."
                );
                return true;
            }
            String yesCommand = joinSection(args, yesIndex, noIndex, "yes=");
            String noCommand = joinSection(args, noIndex, messageIndex, "no=");
            if (yesCommand.isBlank() || noCommand.isBlank()) {
                sender.sendMessage(
                    "Provide a command or - for each legacy Yes/No choice."
                );
                return true;
            }
            choiceOptions = PveDialogue.defaultYesNoOptions(
                yesCommand,
                noCommand
            );
        } else if (messageIndex == 6) {
            choiceOptions = PveDialogue.defaultYesNoOptions("-", "-");
        } else {
            sender.sendMessage(
                "Use one or more option= entries, or the legacy yes=/no= entries."
            );
            return true;
        }

        // Same tick delay and color checks as the single-line command
        long delayTicks;
        try {
            delayTicks = Long.parseLong(args[0]);
            if (delayTicks < 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            sender.sendMessage("Delay must be a non-negative number of ticks.");
            return true;
        }

        NamedTextColor color = NamedTextColor.NAMES.value(
            args[1].toLowerCase(java.util.Locale.ROOT)
        );
        if (color == null) {
            sender.sendMessage(
                "Use a named color, such as RED, GOLD, or GREEN."
            );
            return true;
        }

        TextDecoration style;
        try {
            style = parseStyle(args[2]);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(exception.getMessage());
            return true;
        }

        Sound sound;
        try {
            sound = parseSound(args[3]);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(exception.getMessage());
            return true;
        }

        float volume;
        float pitch;
        try {
            volume = parseSoundSetting(args[4], "volume", true);
            pitch = parseSoundSetting(args[5], "pitch", false);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(exception.getMessage());
            return true;
        }

        int messageEnd = args.length;
        String targetSelector = null;
        PveDialogue.ChoiceScope choiceScope = PveDialogue.ChoiceScope.EVERYONE;
        boolean foundTarget = false;
        boolean foundScope = false;
        // Options live at the end so message text stays unrestricted
        while (messageEnd > messageIndex + 1) {
            String option = args[messageEnd - 1];
            if (option.regionMatches(true, 0, "target=", 0, 7)) {
                if (foundTarget) {
                    sender.sendMessage("Specify target= only once.");
                    return true;
                }
                targetSelector = option.substring(7);
                if (!targetSelector.startsWith("@")) {
                    sender.sendMessage(
                        "target= must be a Minecraft selector such as @a, @p, @r, or @e."
                    );
                    return true;
                }
                foundTarget = true;
                messageEnd--;
            } else if (option.regionMatches(true, 0, "scope=", 0, 6)) {
                if (foundScope) {
                    sender.sendMessage("Specify scope= only once.");
                    return true;
                }
                String scope = option.substring(6);
                if (scope.equalsIgnoreCase("PLAYER")) {
                    choiceScope = PveDialogue.ChoiceScope.PLAYER;
                } else if (scope.equalsIgnoreCase("EVERYONE")) {
                    choiceScope = PveDialogue.ChoiceScope.EVERYONE;
                } else {
                    sender.sendMessage("Use scope=PLAYER or scope=EVERYONE.");
                    return true;
                }
                foundScope = true;
                messageEnd--;
            } else {
                break;
            }
        }
        String dialogue = joinSection(
            args,
            messageIndex,
            messageEnd,
            "message="
        );
        if (dialogue.isBlank()) {
            sender.sendMessage(
                "Provide non-empty checkpoint dialogue."
            );
            return true;
        }

        // Use either the caller's selector or the default PVE audience
        Collection<? extends Player> targets;
        if (targetSelector == null) {
            targets = getDialogueTargets(sender);
        } else {
            targets = selectPlayerTargets(sender, targetSelector);
            if (targets == null) {
                return true;
            }
        }

        PveDialogue.sendCheckpointPromptWithOptions(
            targets,
            color,
            style,
            dialogue,
            sound,
            volume,
            pitch,
            delayTicks,
            choiceOptions,
            choiceScope,
            targetSelector == null
        );
        return true;
    }

    private PveDialogue.ChoiceOption parseCheckpointOption(String option) {
        int labelEnd = option.indexOf('%');
        int colorEnd = labelEnd < 0 ? -1 : option.indexOf('%', labelEnd + 1);
        int styleEnd = colorEnd < 0 ? -1 : option.indexOf('%', colorEnd + 1);
        if (
            labelEnd <= 0 ||
            colorEnd <= labelEnd + 1 ||
            styleEnd <= colorEnd + 1 ||
            styleEnd == option.length() - 1
        ) {
            throw new IllegalArgumentException(
                "Each option must look like option=<label>%<color>%<style|NONE>%<command...>."
            );
        }
        String label = option.substring(0, labelEnd).trim();
        String colorName = option.substring(labelEnd + 1, colorEnd);
        NamedTextColor optionColor = colorName.equalsIgnoreCase("DEFAULT")
            ? NamedTextColor.WHITE
            : NamedTextColor.NAMES.value(
                  colorName.toLowerCase(java.util.Locale.ROOT)
              );
        if (optionColor == null) {
            throw new IllegalArgumentException(
                "Choice colors must be named colors such as GREEN, RED, or DEFAULT."
            );
        }
        TextDecoration optionStyle;
        try {
            optionStyle = parseStyle(
                option.substring(colorEnd + 1, styleEnd)
            );
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                "Use a choice style: NONE, BOLD, ITALIC, UNDERLINED, STRIKETHROUGH, or OBFUSCATED."
            );
        }
        String command = option.substring(styleEnd + 1).trim();
        if (label.isEmpty() || command.isEmpty()) {
            throw new IllegalArgumentException(
                "Choice labels and commands must not be empty; use - for no action."
            );
        }
        return new PveDialogue.ChoiceOption(
            label,
            optionColor,
            optionStyle,
            command
        );
    }

        // Resolve a Minecraft selector and keep player entities only
    private Collection<? extends Player> selectPlayerTargets(
        CommandSender sender,
        String targetSelector
    ) {
        World senderWorld = null;
        switch (sender) {
            case BlockCommandSender block -> senderWorld = block
                .getBlock()
                .getWorld();
            case Entity entity -> senderWorld = entity.getWorld();
            default -> {
            }
        }
        final World filterWorld = senderWorld;

        try {
            return Bukkit.selectEntities(sender, targetSelector)
                .stream()
                .filter(Player.class::isInstance)
                .map(Player.class::cast)
                .filter(player ->
                    filterWorld == null || player.getWorld().equals(filterWorld)
                )
                .toList();
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(
                "Invalid target selector: " + exception.getMessage()
            );
            return null;
        }
    }

    // Search the full argument tail for a marker
    private int findMarker(String[] args, int start, String marker) {
        return findMarker(args, start, args.length, marker);
    }

    // Find a marker inside a bounded section
    private int findMarker(String[] args, int start, int end, String marker) {
        // Case-insensitive marker match, since command keywords aren't case-sensitive
        for (int i = start; i < end; i++) {
            if (args[i].regionMatches(true, 0, marker, 0, marker.length())) {
                return i;
            }
        }
        return -1;
    }

    // Join marker content with the remaining words in that section
    private String joinSection(
        String[] args,
        int start,
        int end,
        String marker
    ) {
        String first = args[start].substring(marker.length());
        String remaining = String.join(
            " ",
            java.util.Arrays.copyOfRange(args, start + 1, end)
        );
        return remaining.isEmpty() ? first : first + " " + remaining;
    }

    // Map user-facing style names to Adventure decorations
    private TextDecoration parseStyle(String styleName) {
        return switch (styleName.toLowerCase(java.util.Locale.ROOT)) {
            case "none" -> null;
            case "bold" -> TextDecoration.BOLD;
            case "italic" -> TextDecoration.ITALIC;
            case "underlined" -> TextDecoration.UNDERLINED;
            case "strikethrough" -> TextDecoration.STRIKETHROUGH;
            case "obfuscated" -> TextDecoration.OBFUSCATED;
            default -> throw new IllegalArgumentException(
                "Use a style: NONE, BOLD, ITALIC, UNDERLINED, STRIKETHROUGH, or OBFUSCATED."
            );
        };
    }

    // Accept Bukkit sound names or namespaced keys; NONE skips playback
    static Sound parseSound(String soundName) {
        if (soundName.equalsIgnoreCase("NONE")) {
            return null;
        }
        String soundKeyText = soundName.toLowerCase(java.util.Locale.ROOT);
        if (!soundKeyText.contains(":")) {
            soundKeyText = soundKeyText.replace('_', '.');
        }
        NamespacedKey soundKey = NamespacedKey.fromString(soundKeyText);
        Sound sound = soundKey == null ? null : Registry.SOUNDS.get(soundKey);
        if (sound == null) {
            throw new IllegalArgumentException(
                "Use a Bukkit sound name, such as UI_BUTTON_CLICK, or NONE."
            );
        }
        return sound;
    }

    // Check volume and pitch before handing them to the sound API
    static float parseSoundSetting(
        String value,
        String settingName,
        boolean allowZero
    ) {
        try {
            float parsed = Float.parseFloat(value);
            if (
                !Float.isFinite(parsed) ||
                parsed < 0 ||
                (!allowZero && parsed == 0)
            ) {
                throw new NumberFormatException();
            }
            return parsed;
        } catch (NumberFormatException exception) {
            String minimum = allowZero ? "non-negative" : "greater than zero";
            throw new IllegalArgumentException(
                settingName + " must be a finite number " + minimum + "."
            );
        }
    }

    // Clear per-session prompts, villagers, and lobby maps on shutdown
    @Override
    public void onDisable() {
        if (pveCamera != null) {
            pveCamera.stopAll();
        }
        if (pveBossBars != null) {
            pveBossBars.stopAll();
        }
        PveDialogue.clearPendingChoices();
        PvePrologue.clearEntityDialogue();
        PveLobbyType.PveLobbyInstance.clearInstances();
        instance = null;
    }
}
