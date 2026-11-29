package com.defspacemine.snapshotpve;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scheduler.BukkitRunnable;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

// Weighted dialogue for any summoned mob
public final class PvePrologue implements Listener {

    // One weighted line and an entity's full dialogue deck
    private record DialogueLine(
        String text,
        double weight,
        NamedTextColor color,
        TextDecoration style,
        SoundEffect soundEffect
    ) {}

    private record SoundEffect(Sound sound, float volume, float pitch) {}

    private record AppendedLine(
        String text,
        NamedTextColor color,
        TextDecoration style
    ) {}

        private record SequenceLine(
        String text,
        NamedTextColor color,
        TextDecoration style,
        long delayTicks,
        AppendedLine appendedLine,
        SoundEffect soundEffect,
        String checkPrompt,
        List<PveDialogue.ChoiceOption> checkOptions,
        List<String> entityCommands
    ) {}

    private record WeightedSequenceBranch(
        double weight,
        List<SequenceLine> lines
    ) {}

    private enum AudienceMode {
        PLAYER,
        PLAYING_PVE,
    }

    private record EntityDialogue(
        List<DialogueLine> lines,
        double totalWeight,
        List<SequenceLine> sequenceLines,
        AudienceMode audienceMode,
        List<WeightedSequenceBranch> weightedSequenceBranches
    ) {}

    private static final class ActiveConversation {

        private final UUID entityId;
        private final Entity commandExecutor;
        private final AudienceMode audienceMode;
        private final Set<UUID> recipients;
        private BukkitTask task;
        private boolean finished;

        private ActiveConversation(
            Entity commandExecutor,
            AudienceMode audienceMode,
            Set<UUID> recipients
        ) {
            this.entityId = commandExecutor.getUniqueId();
            this.commandExecutor = commandExecutor;
            this.audienceMode = audienceMode;
            this.recipients = recipients;
        }
    }

    // Dialogue stays tied to the summoned entity UUID
    private static final Map<UUID, EntityDialogue> ENTITY_DIALOGUE =
        new HashMap<>();
    private static final Map<UUID, ActiveConversation> ACTIVE_CONVERSATIONS =
        new HashMap<>();
    private static final Map<UUID, ActiveConversation> PLAYER_CONVERSATIONS =
        new HashMap<>();

    // Hidden incrementing counter so every summon gets a distinct marker tag
    private static final AtomicLong MARKER_COUNTER = new AtomicLong();
    private static final int MAX_SPIRAL_RING_PARTICLES = 1024;
    private static final double SPIRAL_PARTICLE_SPEED = 0.15;

    public boolean particleRectangularSpiral(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.hasPermission("snapshotpve.particlespiral")) {
            sender.sendMessage("You do not have permission to create particle spirals.");
            return true;
        }
        if (args.length < 10 || args.length > 14) {
            sender.sendMessage(
                "Usage: /pveparticlerectangularspiral <particle> <x> <y> <z> " +
                "<width> <length> <horizontalStep> <yStep> <height> <intervalTicks> " +
                "[sound|NONE] [soundTargetSelector] [color=RRGGBB] [angle=degrees]"
            );
            return true;
        }

        try {
            String particleName = args[0].toLowerCase(Locale.ROOT);
            NamespacedKey key = NamespacedKey.fromString(particleName);
            Particle particle = key == null ? null : Registry.PARTICLE_TYPE.get(key);
            if (particle == null) {
                throw new IllegalArgumentException("Unknown particle: " + args[0]);
            }
            if (particle.getDataType() != Void.class && particle != Particle.DUST) {
                throw new IllegalArgumentException(
                    "This particle requires extra data and is not supported: " + args[0]
                );
            }
            Location center = spiralCenter(source, args);
            double width = positiveFinite(args[4], "width");
            double length = positiveFinite(args[5], "length");
            double horizontalStep = positiveFinite(args[6], "horizontalStep");
            double yStep = positiveFinite(args[7], "yStep");
            double height = positiveFinite(args[8], "height");
            double perimeter = 2 * width + 2 * length;
            if (!Double.isFinite(perimeter) ||
                !Double.isFinite(center.getX() - width / 2) ||
                !Double.isFinite(center.getX() + width / 2) ||
                !Double.isFinite(center.getZ() - length / 2) ||
                !Double.isFinite(center.getZ() + length / 2) ||
                !Double.isFinite(center.getY() + height)) {
                throw new IllegalArgumentException("Spiral dimensions and coordinates are too large.");
            }
            int[] sideParticles = spiralSideParticles(width, length, horizontalStep);
            int steps = spiralStepCount(args[8], args[7]);
            long interval;
            try {
                interval = Long.parseLong(args[9]);
                if (interval < 1) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("intervalTicks must be a whole number of at least 1.");
            }
            String soundArgument = null;
            String selector = null;
            Color initialColor = null;
            Double angle = null;
            for (int i = 10; i < args.length; i++) {
                if (args[i].regionMatches(true, 0, "color=", 0, 6)) {
                    if (initialColor != null) {
                        throw new IllegalArgumentException("Specify color= only once.");
                    }
                    initialColor = parseSpiralColor(args[i].substring(6));
                } else if (args[i].regionMatches(true, 0, "angle=", 0, 6)) {
                    if (angle != null) {
                        throw new IllegalArgumentException("Specify angle= only once.");
                    }
                    angle = parseSpiralAngle(args[i].substring(6));
                } else if (soundArgument == null) {
                    soundArgument = args[i];
                } else if (selector == null) {
                    selector = args[i];
                } else {
                    throw new IllegalArgumentException("Too many sound arguments.");
                }
            }
            final double anglePerRing = angle == null ? 0 : angle % 360;
            if (anglePerRing != 0) {
                double radius = Math.hypot(width / 2, length / 2);
                if (!Double.isFinite(center.getX() - radius) ||
                    !Double.isFinite(center.getX() + radius) ||
                    !Double.isFinite(center.getZ() - radius) ||
                    !Double.isFinite(center.getZ() + radius)) {
                    throw new IllegalArgumentException("Rotated spiral coordinates are too large.");
                }
            }
            if (particle == Particle.DUST && initialColor == null) {
                throw new IllegalArgumentException("Dust requires an initial color=RRGGBB.");
            }
            if (particle != Particle.DUST && initialColor != null) {
                throw new IllegalArgumentException("color= is only supported for dust.");
            }
            Sound sound = soundArgument == null ? null : SnapshotPvePlugin.parseSound(soundArgument);
            if (selector != null && sound == null) {
                throw new IllegalArgumentException("A sound target requires a sound.");
            }
            List<UUID> soundTargets = null;
            if (selector != null) {
                if (!selector.startsWith("@")) {
                    throw new IllegalArgumentException("soundTargetSelector must be a Minecraft selector.");
                }
                StringReader reader = new StringReader(selector);
                var resolver = ArgumentTypes.entities().parse(reader);
                if (reader.canRead()) {
                    throw new IllegalArgumentException("Invalid sound target selector: " + selector);
                }
                soundTargets = resolver.resolve(source).stream()
                    .filter(Player.class::isInstance)
                    .map(Entity::getUniqueId)
                    .toList();
            }
            final List<UUID> recipients = soundTargets;
            final World world = center.getWorld();
            final Color dustColor = initialColor;
            final int startCorner = ThreadLocalRandom.current().nextInt(4);
            new BukkitRunnable() {
                private int index;

                @Override
                public void run() {
                    double y = center.getY() + spiralHeight(index, yStep, height);
                    double radians = spiralRotationRadians(anglePerRing, index);
                    double cosine = Math.cos(radians);
                    double sine = Math.sin(radians);
                    Object data = dustColor == null ? null : new Particle.DustOptions(
                        spiralDustColor(dustColor, index, steps), 1.0f
                    );
                    Location point = null;
                    for (int side = 0; side < 4; side++) {
                        int corner = (startCorner + side) % 4;
                        double sideLength = corner % 2 == 0 ? width : length;
                        int count = sideParticles[corner % 2];
                        double cornerDistance = spiralCornerDistance(width, length, corner);
                        for (int i = 0; i < count; i++) {
                            double ringDistance = advanceSpiralDistance(
                                cornerDistance, sideLength * ((double) i / count), perimeter
                            );
                            double[] offset = rectangularSpiralOffset(width, length, ringDistance);
                            offset = rotateSpiralOffset(offset, cosine, sine);
                            Location particleLocation = new Location(
                                world, center.getX() + offset[0], y, center.getZ() + offset[1]
                            );
                            if (point == null) {
                                point = particleLocation;
                            }
                            world.spawnParticle(
                                particle, particleLocation, 0, 0, 1, 0, SPIRAL_PARTICLE_SPEED, data
                            );
                        }
                    }
                    if (sound != null) {
                        if (recipients == null) {
                            world.playSound(point, sound, 1, 1);
                        } else {
                            for (UUID id : recipients) {
                                Player player = Bukkit.getPlayer(id);
                                if (player != null && player.getWorld().equals(world)) {
                                    player.playSound(point, sound, 1, 1);
                                }
                            }
                        }
                    }
                    if (++index >= steps) {
                        cancel();
                        return;
                    }
                }
            }.runTaskTimer(JavaPlugin.getProvidingPlugin(PvePrologue.class), 0L, interval);
        } catch (CommandSyntaxException | IllegalArgumentException exception) {
            sender.sendMessage(Component.text(exception.getMessage(), NamedTextColor.RED));
        }
        return true;
    }

    static Location spiralCenter(CommandSourceStack source, String[] args) {
        Location origin = source.getLocation();
        if (origin == null || origin.getWorld() == null) {
            throw new IllegalArgumentException("The command execution world is not available.");
        }
        return new Location(
            origin.getWorld(),
            parseCoordinate(args[1], "x", origin.getX()),
            parseCoordinate(args[2], "y", origin.getY()),
            parseCoordinate(args[3], "z", origin.getZ())
        );
    }

    private static double positiveFinite(String value, String name) {
        try {
            double parsed = Double.parseDouble(value);
            if (Double.isFinite(parsed) && parsed > 0) {
                return parsed;
            }
        } catch (NumberFormatException exception) {
            // Report the same validation message for all invalid values.
        }
        throw new IllegalArgumentException(name + " must be a finite number greater than zero.");
    }

    static int[] spiralSideParticles(double width, double length, double horizontalStep) {
        double widthCount = Math.max(1, Math.ceil(width / horizontalStep));
        double lengthCount = Math.max(1, Math.ceil(length / horizontalStep));
        if (2 * widthCount + 2 * lengthCount > MAX_SPIRAL_RING_PARTICLES) {
            throw new IllegalArgumentException(
                "horizontalStep is too small; each ring may contain at most " +
                    MAX_SPIRAL_RING_PARTICLES + " particles."
            );
        }
        return new int[] {(int) widthCount, (int) lengthCount};
    }

    static double spiralCornerDistance(double width, double length, int corner) {
        return switch (corner) {
            case 0 -> 0;
            case 1 -> width;
            case 2 -> width + length;
            case 3 -> 2 * width + length;
            default -> throw new IllegalArgumentException("Invalid rectangle corner.");
        };
    }

    private static Color parseSpiralColor(String input) {
        if (!input.matches("(?i)[0-9a-f]{6}")) {
            throw new IllegalArgumentException("color= must be a six-digit RGB hex color, such as color=FF6600.");
        }
        return Color.fromRGB(Integer.parseInt(input, 16));
    }

    static double parseSpiralAngle(String input) {
        try {
            double angle = Double.parseDouble(input);
            if (Double.isFinite(angle)) {
                return angle;
            }
        } catch (NumberFormatException exception) {
            // Report the same validation message for all invalid values.
        }
        throw new IllegalArgumentException("angle= must be a finite number of degrees.");
    }

    static double[] rotateSpiralOffset(double[] offset, double cosine, double sine) {
        return new double[] {
            offset[0] * cosine - offset[1] * sine,
            offset[0] * sine + offset[1] * cosine
        };
    }

    static double spiralRotationRadians(double anglePerRing, int index) {
        return Math.toRadians(((anglePerRing % 360) * index) % 360);
    }

    static Color spiralDustColor(Color start, int index, int steps) {
        double progress = steps == 1 ? 0 : (double) index / (steps - 1);
        return Color.fromRGB(
            (int) Math.round(start.getRed() + (255 - start.getRed()) * progress),
            (int) Math.round(start.getGreen() + (255 - start.getGreen()) * progress),
            (int) Math.round(start.getBlue() + (255 - start.getBlue()) * progress)
        );
    }

    static int spiralStepCount(String height, String yStep) {
        try {
            return new BigDecimal(height)
                .divide(new BigDecimal(yStep), 0, RoundingMode.CEILING)
                .intValueExact();
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IllegalArgumentException("The number of particle steps is too large.", exception);
        }
    }

    static double[] rectangularSpiralOffset(double width, double length, double distance) {
        double x = -width / 2;
        double z = -length / 2;
        if (distance < width) {
            return new double[] {x + distance, z};
        }
        distance -= width;
        if (distance < length) {
            return new double[] {x + width, z + distance};
        }
        distance -= length;
        if (distance < width) {
            return new double[] {x + width - distance, z + length};
        }
        return new double[] {x, z + length - (distance - width)};
    }

    static double advanceSpiralDistance(double distance, double advance, double perimeter) {
        return distance >= perimeter - advance
            ? distance - (perimeter - advance)
            : distance + advance;
    }

    static double spiralHeight(int index, double yStep, double height) {
        return Math.min(height, (index + 1.0) * yStep);
    }

    // Validate the request, let vanilla handle SNBT, then attach the dialogue
    public boolean summon(CommandSender sender, String[] args) {
        if (!sender.hasPermission("snapshotpve.summon")) {
            sender.sendMessage(
                Component.text(
                    "You do not have permission to summon dialogue mobs.",
                    NamedTextColor.RED
                )
            );
            return true;
        }
        if (args.length < 5) {
            sendUsage(sender);
            return true;
        }

        final boolean preventPush = args[4].equalsIgnoreCase("--no-push");
        int tailStart = preventPush ? 5 : 4;

        Location senderLocation = getSenderLocation(sender);
        if (senderLocation == null || senderLocation.getWorld() == null) {
            sender.sendMessage(
                Component.text(
                    "Run this command as a player, entity, or command block so its world is known.",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        EntityType type = parseEntityType(args[0]);
        if (type == null) {
            sender.sendMessage(
                Component.text(
                    "Unknown or unsupported mob type: " + args[0],
                    NamedTextColor.RED
                )
            );
            return true;
        }
        Class<? extends Entity> entityClass = type.getEntityClass();
        if (
            preventPush &&
            (entityClass == null || !LivingEntity.class.isAssignableFrom(entityClass))
        ) {
            sender.sendMessage(
                Component.text(
                    "The --no-push option is only supported for living entities.",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        Location location;
        String nbt;
        EntityDialogue dialogue;
        try {
            location = new Location(
                senderLocation.getWorld(),
                parseCoordinate(args[1], "x", senderLocation.getX()),
                parseCoordinate(args[2], "y", senderLocation.getY()),
                parseCoordinate(args[3], "z", senderLocation.getZ())
            );
            String tail = String.join(
                " ",
                java.util.Arrays.copyOfRange(args, tailStart, args.length)
            ).trim();
            ParsedTail parsedTail = parseTail(tail);
            nbt = parsedTail.nbt();
            dialogue = parseDialogue(parsedTail.dialogueText());
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(
                Component.text(exception.getMessage(), NamedTextColor.RED)
            );
            sendUsage(sender);
            return true;
        }
        if (
            hasConsoleCommands(dialogue) &&
            !sender.hasPermission("snapshotpve.summon.console")
        ) {
            sender.sendMessage(
                Component.text(
                    "You do not have permission to add console commands to dialogue.",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        // Unique marker so only this exact mob is picked up afterwards
        final String marker = "pveprologue_" + MARKER_COUNTER.incrementAndGet();
        nbt = addScoreboardTag(nbt, marker);

        String summonCommand =
            "minecraft:execute in " +
            location.getWorld().getKey() +
            " run minecraft:summon " +
            type.getKey() +
            " " +
            formatCoordinate(location.getX()) +
            " " +
            formatCoordinate(location.getY()) +
            " " +
            formatCoordinate(location.getZ()) +
            (nbt.isEmpty() ? "" : " " + nbt);

        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), summonCommand);

        // Look the entity up on the next tick, once the world has registered it
        final EntityDialogue finalDialogue = dialogue;
        Bukkit.getScheduler().runTask(
            JavaPlugin.getProvidingPlugin(PvePrologue.class),
            () -> {
                UUID entityId = null;
                for (Entity candidate : location.getWorld().getEntities()) {
                    if (candidate.getScoreboardTags().contains(marker)) {
                        entityId = candidate.getUniqueId();
                        candidate.removeScoreboardTag(marker);
                        if (preventPush && candidate instanceof LivingEntity living) {
                            living.setCollidable(false);
                        }
                        break;
                    }
                }
                if (entityId == null) {
                    sender.sendMessage(
                        Component.text(
                            "The summon command did not spawn the requested mob. Check the mob type and SNBT data, and review the server log for command errors.",
                            NamedTextColor.RED
                        )
                    );
                    return;
                }

                ENTITY_DIALOGUE.put(entityId, finalDialogue);
                boolean weightedSequence = !finalDialogue
                    .weightedSequenceBranches()
                    .isEmpty();
                int lineCount = weightedSequence
                    ? finalDialogue.weightedSequenceBranches().size()
                    : finalDialogue.sequenceLines().isEmpty()
                    ? finalDialogue.lines().size()
                    : finalDialogue.sequenceLines().size();
                String dialogueDescription = weightedSequence
                    ? " weighted dialogue branch(es)."
                    : finalDialogue.sequenceLines().isEmpty()
                    ? " weighted dialogue line(s)."
                    : " sequential dialogue line(s).";
                sender.sendMessage(
                    Component.text(
                        "Summoned " +
                            type.getKey() +
                            " at " +
                            formatCoordinate(location.getX()) +
                            ", " +
                            formatCoordinate(location.getY()) +
                            ", " +
                            formatCoordinate(location.getZ()) +
                            " with " +
                            lineCount +
                            dialogueDescription,
                        NamedTextColor.GREEN
                    )
                );
            }
        );
        return true;
    }

    // PlayerInteractAtEntityEvent extends this event, so one handler covers both
    @EventHandler
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Entity entity = event.getRightClicked();
        while (
            entity != null &&
            !ENTITY_DIALOGUE.containsKey(entity.getUniqueId())
        ) {
            entity = entity.getVehicle();
        }
        if (entity == null) {
            return;
        }

        UUID entityId = entity.getUniqueId();
        if (ACTIVE_CONVERSATIONS.containsKey(entityId)) {
            event.setCancelled(true);
            return;
        }
        if (
            PLAYER_CONVERSATIONS.containsKey(
                event.getPlayer().getUniqueId()
            ) &&
            ENTITY_DIALOGUE.containsKey(entityId)
        ) {
            event.setCancelled(true);
            return;
        }
        if (sendEntityDialogue(event.getPlayer(), entity)) {
            event.setCancelled(true);
        }
    }

    private boolean sendEntityDialogue(Player player, Entity entity) {
        EntityDialogue dialogue = ENTITY_DIALOGUE.get(entity.getUniqueId());
        if (dialogue == null) {
            return false;
        }

        if (!dialogue.weightedSequenceBranches().isEmpty()) {
            double roll = ThreadLocalRandom.current().nextDouble(
                dialogue.totalWeight()
            );
            double cumulativeWeight = 0;
            WeightedSequenceBranch selectedBranch = dialogue
                .weightedSequenceBranches()
                .get(dialogue.weightedSequenceBranches().size() - 1);
            for (WeightedSequenceBranch candidate : dialogue.weightedSequenceBranches()) {
                cumulativeWeight += candidate.weight();
                if (roll < cumulativeWeight) {
                    selectedBranch = candidate;
                    break;
                }
            }
            startConversation(
                player,
                entity,
                dialogue.audienceMode(),
                selectedBranch.lines()
            );
            return true;
        }

        if (!dialogue.sequenceLines().isEmpty()) {
            startConversation(
                player,
                entity,
                dialogue.audienceMode(),
                dialogue.sequenceLines()
            );
            return true;
        }

        double roll = ThreadLocalRandom.current().nextDouble(
            dialogue.totalWeight()
        );
        double cumulativeWeight = 0;
        DialogueLine selectedLine = dialogue
            .lines()
            .get(dialogue.lines().size() - 1);
        for (DialogueLine candidate : dialogue.lines()) {
            cumulativeWeight += candidate.weight();
            if (roll < cumulativeWeight) {
                selectedLine = candidate;
                break;
            }
        }
        Component message = Component.text(
            selectedLine.text(),
            selectedLine.color()
        );
        if (selectedLine.style() != null) {
            message = message.decorate(selectedLine.style());
        }
        player.sendMessage(message);
        playSound(player, selectedLine.soundEffect());
        return true;
    }

        private void startConversation(
        Player clicker,
        Entity entity,
        AudienceMode audienceMode,
        List<SequenceLine> sequenceLines
    ) {
        PveLobbyType.PveLobbyInstance lobby =
            PveLobbyType.PveLobbyInstance.forWorld(entity.getWorld());
        List<? extends Player> recipients = audienceMode == AudienceMode.PLAYER
            ? List.of(clicker)
            : lobby == null
                ? Bukkit.getOnlinePlayers()
                      .stream()
                      .filter(player ->
                          player.getScoreboardTags().contains("playingPVE")
                      )
                      .toList()
                : lobby.getPlayers()
                      .stream()
                      .filter(player ->
                          player.getScoreboardTags().contains("playingPVE")
                      )
                      .toList();
        if (recipients.isEmpty()) {
            clicker.sendMessage(
                Component.text(
                    "There are no online players tagged playingPVE " +
                        (lobby == null ? "" : "in this lobby "),
                    NamedTextColor.RED
                )
            );
            return;
        }
        if (
            recipients.stream().anyMatch(recipient ->
                PLAYER_CONVERSATIONS.containsKey(recipient.getUniqueId())
            )
        ) {
            clicker.sendMessage(
                Component.text(
                    "At least one dialogue recipient is already following another NPC.",
                    NamedTextColor.RED
                )
            );
            return;
        }

        Set<UUID> recipientIds = new HashSet<>();
        for (Player recipient : recipients) {
            recipientIds.add(recipient.getUniqueId());
        }
        ActiveConversation conversation = new ActiveConversation(
            entity,
            audienceMode,
            recipientIds
        );
        ACTIVE_CONVERSATIONS.put(entity.getUniqueId(), conversation);
        for (UUID recipientId : recipientIds) {
            PLAYER_CONVERSATIONS.put(recipientId, conversation);
        }
        scheduleSequenceLine(conversation, sequenceLines, 0);
    }

        private void scheduleSequenceLine(
        ActiveConversation conversation,
        List<SequenceLine> sequenceLines,
        int lineIndex
    ) {
        if (!isActive(conversation)) {
            return;
        }
        if (lineIndex >= sequenceLines.size()) {
            finishConversation(conversation);
            return;
        }

        SequenceLine line = sequenceLines.get(lineIndex);
        conversation.task = Bukkit.getScheduler().runTaskLater(
            JavaPlugin.getProvidingPlugin(PvePrologue.class),
            () -> {
                conversation.task = null;
                if (!isActive(conversation)) {
                    return;
                }
                List<Player> recipients = getCurrentRecipients(conversation);
                if (recipients.isEmpty()) {
                    finishConversation(conversation);
                    return;
                }

                Component message = Component.text(
                    line.text(),
                    line.color()
                );
                if (line.style() != null) {
                    message = message.decorate(line.style());
                }
                if (line.appendedLine() != null) {
                    AppendedLine appended = line.appendedLine();
                    Component appendedMessage = Component.text(
                        appended.text(),
                        appended.color()
                    );
                    if (appended.style() != null) {
                        appendedMessage = appendedMessage.decorate(
                            appended.style()
                        );
                    }
                    message = message
                        .append(Component.space())
                        .append(appendedMessage);
                }
                for (Player recipient : recipients) {
                    recipient.sendMessage(message);
                    playSound(recipient, line.soundEffect());
                }
                for (String command : line.entityCommands()) {
                    runEntityCommand(conversation.commandExecutor, command);
                }

                if (line.checkPrompt() == null) {
                    scheduleSequenceLine(
                        conversation,
                        sequenceLines,
                        lineIndex + 1
                    );
                    return;
                }

                Component prompt = PveDialogue.choicePromptWithOptions(
                    line.checkPrompt(),
                    recipients,
                    line.checkOptions(),
                    (clicker, choice) -> {
                        if (!isActive(conversation)) {
                            return;
                        }
                        runChoiceCommand(
                            conversation.commandExecutor,
                            clicker,
                            choice.command()
                        );
                        scheduleSequenceLine(
                            conversation,
                            sequenceLines,
                            lineIndex + 1
                        );
                    }
                );
                for (Player recipient : recipients) {
                    recipient.sendMessage(prompt);
                }
            },
            line.delayTicks()
        );
    }

    private List<Player> getCurrentRecipients(
        ActiveConversation conversation
    ) {
        List<Player> recipients = new java.util.ArrayList<>();
        for (UUID recipientId : List.copyOf(conversation.recipients)) {
            Player recipient = Bukkit.getPlayer(recipientId);
            if (
                recipient == null ||
                !recipient.isOnline() ||
                (conversation.audienceMode == AudienceMode.PLAYING_PVE &&
                    !recipient.getScoreboardTags().contains("playingPVE"))
            ) {
                removeRecipient(conversation, recipientId);
            } else {
                recipients.add(recipient);
            }
        }
        return recipients;
    }

    private void removeRecipient(
        ActiveConversation conversation,
        UUID recipientId
    ) {
        conversation.recipients.remove(recipientId);
        if (PLAYER_CONVERSATIONS.get(recipientId) == conversation) {
            PLAYER_CONVERSATIONS.remove(recipientId);
        }
        Player recipient = Bukkit.getPlayer(recipientId);
        if (recipient != null) {
            PveDialogue.clearPendingChoice(recipient);
        }
        if (conversation.recipients.isEmpty()) {
            finishConversation(conversation);
        }
    }

    private static boolean isActive(ActiveConversation conversation) {
        return (
            !conversation.finished &&
            ACTIVE_CONVERSATIONS.get(conversation.entityId) == conversation
        );
    }

    private void finishConversation(ActiveConversation conversation) {
        if (conversation.finished) {
            return;
        }
        conversation.finished = true;
        if (conversation.task != null) {
            conversation.task.cancel();
            conversation.task = null;
        }
        if (ACTIVE_CONVERSATIONS.get(conversation.entityId) == conversation) {
            ACTIVE_CONVERSATIONS.remove(conversation.entityId);
        }
        for (UUID recipientId : List.copyOf(conversation.recipients)) {
            if (PLAYER_CONVERSATIONS.get(recipientId) == conversation) {
                PLAYER_CONVERSATIONS.remove(recipientId);
            }
            Player recipient = Bukkit.getPlayer(recipientId);
            if (recipient != null) {
                PveDialogue.clearPendingChoice(recipient);
            }
        }
        conversation.recipients.clear();
    }

        private static void runChoiceCommand(
        Entity commandExecutor,
        Player player,
        String command
    ) {
        if (command.equals("-")) {
            return;
        }
        String playerCommand = command.replace("%player%", player.getName());
            // Run as the player who made the choice
            String baseCommand = playerCommand.startsWith("/")
                ? playerCommand.substring(1)
                : playerCommand;
            player.performCommand(baseCommand);
    }

    private static void runEntityCommand(Entity entity, String command) {
        String baseCommand = command.startsWith("/")
            ? command.substring(1)
            : command;
        // Run as console to bypass permissions, but use the entity's identity and location
        String wrappedCommand = String.format(
            "minecraft:execute as %s at @s run %s",
            entity.getUniqueId(),
            baseCommand
        );
        if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), wrappedCommand)) {
            JavaPlugin.getProvidingPlugin(PvePrologue.class)
                .getLogger()
                .warning(
                    "Could not dispatch a pvesummon sequence command: " +
                        wrappedCommand
                );
        }
    }

    private static void playSound(Player player, SoundEffect soundEffect) {
        if (soundEffect != null && soundEffect.sound() != null) {
            player.playSound(
                player.getLocation(),
                soundEffect.sound(),
                soundEffect.volume(),
                soundEffect.pitch()
            );
        }
    }

    // Toss dialogue data when its entity dies
    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        UUID entityId = event.getEntity().getUniqueId();
        ENTITY_DIALOGUE.remove(entityId);
        ActiveConversation conversation = ACTIVE_CONVERSATIONS.get(entityId);
        if (conversation != null) {
            finishConversation(conversation);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        ActiveConversation conversation = PLAYER_CONVERSATIONS.get(playerId);
        if (conversation != null) {
            removeRecipient(conversation, playerId);
        }
        PveDialogue.clearPendingChoice(event.getPlayer());
    }

    // Forget all dialogue on plugin shutdown
    public static void clearEntityDialogue() {
        for (ActiveConversation conversation : List.copyOf(
            ACTIVE_CONVERSATIONS.values()
        )) {
            conversation.finished = true;
            if (conversation.task != null) {
                conversation.task.cancel();
            }
            for (UUID recipientId : conversation.recipients) {
                Player recipient = Bukkit.getPlayer(recipientId);
                if (recipient != null) {
                    PveDialogue.clearPendingChoice(recipient);
                }
            }
        }
        ACTIVE_CONVERSATIONS.clear();
        PLAYER_CONVERSATIONS.clear();
        ENTITY_DIALOGUE.clear();
    }

    private static EntityType parseEntityType(String input) {
        NamespacedKey key = NamespacedKey.fromString(
            input.toLowerCase(Locale.ROOT)
        );
        if (key == null) {
            return null;
        }
        EntityType type = Registry.ENTITY_TYPE.get(key);
        return type != null && type.isSpawnable() ? type : null;
    }

    private record ParsedTail(String nbt, String dialogueText) {}

    private static ParsedTail parseTail(String tail) {
        if (tail.isEmpty()) {
            throw new IllegalArgumentException(
                "Provide at least one dialogue line."
            );
        }
        if (tail.startsWith("{")) {
            int nbtEnd = findCompoundEnd(tail);
            if (nbtEnd < 0) {
                throw new IllegalArgumentException(
                    "SNBT data must be a complete compound surrounded by braces."
                );
            }
            String dialogueText = tail.substring(nbtEnd + 1).trim();
            if (dialogueText.isEmpty()) {
                throw new IllegalArgumentException(
                    "Provide dialogue lines after the SNBT data."
                );
            }
            return new ParsedTail(tail.substring(0, nbtEnd + 1), dialogueText);
        }
        if (tail.equals("-") || tail.startsWith("- ")) {
            String dialogueText = tail.substring(1).trim();
            if (dialogueText.isEmpty()) {
                throw new IllegalArgumentException(
                    "Provide dialogue lines after the - NBT placeholder."
                );
            }
            return new ParsedTail("", dialogueText);
        }
        return new ParsedTail("", tail);
    }

    // Insert a scoreboard tag into the SNBT, merging with any existing Tags list
    private static String addScoreboardTag(String nbt, String tag) {
        String quoted = "\"" + tag + "\"";
        if (nbt.isEmpty()) {
            return "{Tags:[" + quoted + "]}";
        }
        int listStart = findTopLevelTagsList(nbt);
        if (listStart >= 0) {
            int next = listStart + 1;
            while (
                next < nbt.length() && Character.isWhitespace(nbt.charAt(next))
            ) {
                next++;
            }
            boolean emptyList = next < nbt.length() && nbt.charAt(next) == ']';
            return (
                nbt.substring(0, listStart + 1) +
                quoted +
                (emptyList ? "" : ",") +
                nbt.substring(listStart + 1)
            );
        }
        String rest = nbt.substring(1);
        boolean emptyCompound = rest.stripLeading().startsWith("}");
        return "{Tags:[" + quoted + "]" + (emptyCompound ? "" : ",") + rest;
    }

    // Index of the '[' of the top-level Tags list, or -1 if there is none
    private static int findTopLevelTagsList(String nbt) {
        int length = nbt.length();
        int i = 1;
        while (i < length) {
            while (
                i < length &&
                (Character.isWhitespace(nbt.charAt(i)) || nbt.charAt(i) == ',')
            ) {
                i++;
            }
            if (i >= length || nbt.charAt(i) == '}') {
                return -1;
            }
            StringBuilder key = new StringBuilder();
            char first = nbt.charAt(i);
            if (first == '"' || first == '\'') {
                i++;
                while (i < length && nbt.charAt(i) != first) {
                    if (nbt.charAt(i) == '\\' && i + 1 < length) {
                        i++;
                    }
                    key.append(nbt.charAt(i));
                    i++;
                }
                i++;
            } else {
                while (
                    i < length &&
                    nbt.charAt(i) != ':' &&
                    !Character.isWhitespace(nbt.charAt(i))
                ) {
                    key.append(nbt.charAt(i));
                    i++;
                }
            }
            while (i < length && Character.isWhitespace(nbt.charAt(i))) {
                i++;
            }
            if (i >= length || nbt.charAt(i) != ':') {
                return -1;
            }
            i++;
            while (i < length && Character.isWhitespace(nbt.charAt(i))) {
                i++;
            }
            if (
                i < length &&
                key.toString().equals("Tags") &&
                nbt.charAt(i) == '['
            ) {
                return i;
            }
            i = skipValue(nbt, i);
        }
        return -1;
    }

    // Advance to the ',' or closing '}' that ends the value starting at index
    private static int skipValue(String text, int index) {
        int depth = 0;
        char quote = 0;
        boolean escaped = false;
        for (int i = index; i < text.length(); i++) {
            char current = text.charAt(i);
            if (quote != 0) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == quote) {
                    quote = 0;
                }
                continue;
            }
            if (current == '"' || current == '\'') {
                quote = current;
            } else if (current == '{' || current == '[' || current == '(') {
                depth++;
            } else if (current == '}' || current == ']' || current == ')') {
                if (depth == 0) {
                    return i;
                }
                depth--;
            } else if (current == ',' && depth == 0) {
                return i;
            }
        }
        return text.length();
    }

    private static int findCompoundEnd(String text) {
        int depth = 0;
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (quote != 0) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == quote) {
                    quote = 0;
                }
                continue;
            }
            if (current == '"' || current == '\'') {
                quote = current;
            } else if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

        private static EntityDialogue parseDialogue(String input) {
        if (input.regionMatches(true, 0, "sequence=", 0, 9)) {
            int modeEnd = input.indexOf(' ');
            if (modeEnd < 0) {
                throw new IllegalArgumentException(
                    "Sequential dialogue needs a recipient mode and at least one line."
                );
            }
            String fullMode = input.substring(9, modeEnd);
            List<String> modeParts = splitEscaped(fullMode, '|');
            String audienceModeName = modeParts.get(0).toUpperCase(Locale.ROOT);
            SoundEffect defaultSound = null;
            for (int i = 1; i < modeParts.size(); i++) {
                String part = modeParts.get(i);
                if (part.regionMatches(true, 0, "sound=", 0, 6)) {
                    defaultSound = parseSoundEffect(part.substring(6));
                }
            }

            boolean weightedSequence = audienceModeName.startsWith("WEIGHTED_");
            String actualModeName = weightedSequence
                ? audienceModeName.substring("WEIGHTED_".length())
                : audienceModeName;
            AudienceMode audienceMode = switch (actualModeName) {
                case "PLAYER" -> AudienceMode.PLAYER;
                case "PLAYINGPVE" -> AudienceMode.PLAYING_PVE;
                default -> throw new IllegalArgumentException(
                    "Sequential mode must be PLAYER, PLAYINGPVE, WEIGHTED_PLAYER, or WEIGHTED_PLAYINGPVE."
                );
            };
            if (weightedSequence) {
                List<WeightedSequenceBranch> branches =
                    parseWeightedSequenceBranches(
                        input.substring(modeEnd + 1).trim(),
                        defaultSound
                    );
                double totalWeight = branches
                    .stream()
                    .mapToDouble(WeightedSequenceBranch::weight)
                    .sum();
                return new EntityDialogue(
                    List.of(),
                    totalWeight,
                    List.of(),
                    audienceMode,
                    branches
                );
            }
            List<SequenceLine> sequenceLines = parseSequenceLines(
                input.substring(modeEnd + 1).trim(),
                defaultSound
            );
            return new EntityDialogue(
                List.of(),
                0,
                sequenceLines,
                audienceMode,
                List.of()
            );
        }

        List<DialogueLine> lines = parseDialogueLines(input, null);
        double totalWeight = lines
            .stream()
            .mapToDouble(DialogueLine::weight)
            .sum();
        return new EntityDialogue(
            lines,
            totalWeight,
            List.of(),
            null,
            List.of()
        );
    }

        private static boolean hasConsoleCommands(EntityDialogue dialogue) {
        if (
            dialogue.sequenceLines()
                .stream()
                .anyMatch(line -> !line.entityCommands().isEmpty())
        ) {
            return true;
        }
        return dialogue.weightedSequenceBranches()
            .stream()
            .flatMap(branch -> branch.lines().stream())
            .anyMatch(line -> !line.entityCommands().isEmpty());
    }

        private static List<WeightedSequenceBranch> parseWeightedSequenceBranches(
        String input,
        SoundEffect defaultSound
    ) {
        if (input.isEmpty()) {
            throw new IllegalArgumentException(
                "Provide at least one weighted sequence branch."
            );
        }
        List<String> branches = splitEscaped(input, ';');
        List<WeightedSequenceBranch> parsedBranches =
            new java.util.ArrayList<>(branches.size());
        for (String branch : branches) {
            String trimmedBranch = branch.trim();
            int weightEnd = trimmedBranch.indexOf(':');
            if (weightEnd <= 0 || weightEnd == trimmedBranch.length() - 1) {
                throw new IllegalArgumentException(
                    "Weighted sequence branches must look like <weight>:<sequence-lines>, separated by semicolons."
                );
            }

            double weight;
            try {
                weight = Double.parseDouble(
                    trimmedBranch.substring(0, weightEnd)
                );
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(
                    "Weighted sequence branch weights must be numbers greater than 0 and at most 100.",
                    exception
                );
            }
            if (!Double.isFinite(weight) || weight <= 0 || weight > 100) {
                throw new IllegalArgumentException(
                    "Weighted sequence branch weights must be greater than 0 and at most 100."
                );
            }
            List<SequenceLine> lines = parseSequenceLines(
                trimmedBranch.substring(weightEnd + 1).trim(),
                defaultSound
            );
            parsedBranches.add(new WeightedSequenceBranch(weight, lines));
        }
        return List.copyOf(parsedBranches);
    }

    private static List<SequenceLine> parseSequenceLines(
        String input,
        SoundEffect defaultSound
    ) {
        if (input.isEmpty()) {
            throw new IllegalArgumentException(
                "Provide at least one sequential dialogue line."
            );
        }
        List<String> parts = splitEscaped(input, ',');
        List<SequenceLine> lines = new java.util.ArrayList<>(parts.size());
        for (String part : parts) {
            List<String> options = splitEscaped(part, '|');
            String main = options.get(0).trim();
            int colorEnd = main.indexOf('%');
            int styleEnd = colorEnd < 0
                ? -1
                : main.indexOf('%', colorEnd + 1);
            int delayEnd = styleEnd < 0
                ? -1
                : main.indexOf('%', styleEnd + 1);
            if (
                colorEnd <= 0 ||
                styleEnd <= colorEnd + 1 ||
                delayEnd <= styleEnd + 1 ||
                delayEnd == main.length() - 1
            ) {
                throw new IllegalArgumentException(
                    "Each sequence line must look like <color>%<style>%<delayTicks>%<text>."
                );
            }

            NamedTextColor color = parseDialogueColor(
                main.substring(0, colorEnd)
            );
            TextDecoration style = parseDialogueStyle(
                main.substring(colorEnd + 1, styleEnd)
            );
            long delayTicks;
            try {
                delayTicks = Long.parseLong(
                    main.substring(styleEnd + 1, delayEnd)
                );
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(
                    "Sequence line delays must be whole numbers of ticks greater than or equal to 0.",
                    exception
                );
            }
            String text = unescapeDialogueText(
                main.substring(delayEnd + 1).trim()
            );
            if (delayTicks < 0 || text.isEmpty()) {
                throw new IllegalArgumentException(
                    "Sequence line delays must be non-negative and text must not be empty."
                );
            }

            AppendedLine appendedLine = null;
            SoundEffect soundEffect = defaultSound;
            String checkPrompt = null;
            String yesCommand = null;
            String noCommand = null;
            List<PveDialogue.ChoiceOption> checkOptions =
                new java.util.ArrayList<>();
            List<String> entityCommands = new java.util.ArrayList<>();
            for (int i = 1; i < options.size(); i++) {
                String option = options.get(i).trim();
                if (option.regionMatches(true, 0, "append=", 0, 7)) {
                    if (appendedLine != null) {
                        throw new IllegalArgumentException(
                            "Each sequence line can have at most one append option."
                        );
                    }
                    appendedLine = parseAppendedLine(option.substring(7));
                } else if (option.regionMatches(true, 0, "run=", 0, 4)) {
                    String command = unescapeDialogueText(
                        option.substring(4).trim()
                    );
                    if (command.isEmpty()) {
                        throw new IllegalArgumentException(
                            "A run= console command must not be empty."
                        );
                    }
                    entityCommands.add(command);
                } else if (option.regionMatches(true, 0, "sound=", 0, 6)) {
                    soundEffect = parseSoundEffect(option.substring(6));
                } else if (option.regionMatches(true, 0, "check=", 0, 6)) {
                    if (checkPrompt != null) {
                        throw new IllegalArgumentException(
                            "Each sequence line can have at most one check option."
                        );
                    }
                    checkPrompt = unescapeDialogueText(
                        option.substring(6).trim()
                    );
                    if (checkPrompt.isEmpty()) {
                        throw new IllegalArgumentException(
                            "A check prompt must not be empty."
                        );
                    }
                } else if (option.regionMatches(true, 0, "yes=", 0, 4)) {
                    if (yesCommand != null) {
                        throw new IllegalArgumentException(
                            "Each sequence line can have at most one yes command."
                        );
                    }
                    yesCommand = unescapeDialogueText(
                        option.substring(4).trim()
                    );
                    if (yesCommand.isEmpty()) {
                        throw new IllegalArgumentException(
                            "The yes command must not be empty; use - for no action."
                        );
                    }
                                } else if (option.regionMatches(true, 0, "no=", 0, 3)) {
                    if (noCommand != null) {
                        throw new IllegalArgumentException(
                            "Each sequence line can have at most one no command."
                        );
                    }
                    noCommand = unescapeDialogueText(
                        option.substring(3).trim()
                    );
                    if (noCommand.isEmpty()) {
                        throw new IllegalArgumentException(
                            "The no command must not be empty; use - for no action."
                        );
                    }
                } else if (option.regionMatches(true, 0, "sound=", 0, 6)) {
                    if (soundEffect != null) {
                        throw new IllegalArgumentException(
                            "Each sequence line can have at most one sound option."
                        );
                    }
                    soundEffect = parseSoundEffect(option.substring(6));
                } else if (option.regionMatches(true, 0, "option=", 0, 7)) {
                    checkOptions.add(
                        parseSequenceChoiceOption(option.substring(7))
                    );
                } else {
                    throw new IllegalArgumentException(
                        "Sequence options must be append=, run=, sound=, check=, yes=, no=, or option=."
                    );
                }
            }
            if (
                checkPrompt == null &&
                (yesCommand != null || noCommand != null || !checkOptions.isEmpty())
            ) {
                throw new IllegalArgumentException(
                    "Choice options and callbacks require a check prompt."
                );
            }
            if (checkPrompt != null) {
                if (!checkOptions.isEmpty()) {
                    if (yesCommand != null || noCommand != null) {
                        throw new IllegalArgumentException(
                            "Use either option= entries or yes=/no= callbacks for a check, not both."
                        );
                    }
                } else if (yesCommand == null && noCommand == null) {
                    checkOptions.addAll(
                        PveDialogue.defaultYesNoOptions("-", "-")
                    );
                } else if (yesCommand != null && noCommand != null) {
                    checkOptions.addAll(
                        PveDialogue.defaultYesNoOptions(
                            yesCommand,
                            noCommand
                        )
                    );
                } else {
                    throw new IllegalArgumentException(
                        "A check using legacy callbacks requires both yes=<command> and no=<command>."
                    );
                }
            }
                        lines.add(
                new SequenceLine(
                    text,
                    color,
                    style,
                    delayTicks,
                    appendedLine,
                    soundEffect,
                    checkPrompt,
                    List.copyOf(checkOptions),
                    List.copyOf(entityCommands)
                )
            );
        }
        return lines;
    }

    private static List<String> splitEscaped(String input, char delimiter) {
        List<String> parts = new java.util.ArrayList<>();
        StringBuilder part = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char current = input.charAt(i);
            if (
                current == '\\' &&
                i + 1 < input.length() &&
                isEscapableDialogueCharacter(input.charAt(i + 1))
            ) {
                part.append(current).append(input.charAt(++i));
            } else if (current == delimiter) {
                parts.add(part.toString());
                part.setLength(0);
            } else {
                part.append(current);
            }
        }
        parts.add(part.toString());
        return parts;
    }

        private static boolean isEscapableDialogueCharacter(char character) {
        return (
            character == ',' ||
            character == '|' ||
            character == ';' ||
            character == '\\' ||
            character == 'n'
        );
    }

    private static String unescapeDialogueText(String text) {
        StringBuilder unescaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current == '\\' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                if (next == 'n') {
                    unescaped.append('\n');
                    i++;
                } else if (isEscapableDialogueCharacter(next)) {
                    unescaped.append(next);
                    i++;
                } else {
                    unescaped.append(current);
                }
            } else {
                unescaped.append(current);
            }
        }
        return unescaped.toString();
    }

    private static PveDialogue.ChoiceOption parseSequenceChoiceOption(
        String option
    ) {
        int labelEnd = option.indexOf('%');
        int colorEnd = labelEnd < 0
            ? -1
            : option.indexOf('%', labelEnd + 1);
        int styleEnd = colorEnd < 0
            ? -1
            : option.indexOf('%', colorEnd + 1);
        if (
            labelEnd <= 0 ||
            colorEnd <= labelEnd + 1 ||
            styleEnd <= colorEnd + 1 ||
            styleEnd == option.length() - 1
        ) {
            throw new IllegalArgumentException(
                "Check choices must look like option=<label>%<color>%<style|NONE>%<command...>."
            );
        }
        String label = unescapeDialogueText(
            option.substring(0, labelEnd).trim()
        );
        String command = unescapeDialogueText(
            option.substring(styleEnd + 1).trim()
        );
        if (label.isEmpty() || command.isEmpty()) {
            throw new IllegalArgumentException(
                "Check choice labels and commands must not be empty; use - for no action."
            );
        }
        return new PveDialogue.ChoiceOption(
            label,
            parseDialogueColor(option.substring(labelEnd + 1, colorEnd)),
            parseDialogueStyle(option.substring(colorEnd + 1, styleEnd)),
            command
        );
    }

    private static SoundEffect parseSoundEffect(String soundSpec) {
        String[] parts = soundSpec.split("%", -1);
        if (parts.length != 1 && parts.length != 3) {
            throw new IllegalArgumentException(
                "Sound options must look like sound=<sound|NONE> or sound=<sound|NONE>%<volume>%<pitch>."
            );
        }
        Sound sound = SnapshotPvePlugin.parseSound(parts[0]);
        float volume = parts.length == 3
            ? SnapshotPvePlugin.parseSoundSetting(
                  parts[1],
                  "sound volume",
                  true
              )
            : 1.0F;
        float pitch = parts.length == 3
            ? SnapshotPvePlugin.parseSoundSetting(
                  parts[2],
                  "sound pitch",
                  false
              )
            : 1.0F;
        return new SoundEffect(sound, volume, pitch);
    }

    private static AppendedLine parseAppendedLine(String input) {
        int colorEnd = input.indexOf('%');
        int styleEnd = colorEnd < 0
            ? -1
            : input.indexOf('%', colorEnd + 1);
        if (
            colorEnd <= 0 ||
            styleEnd <= colorEnd + 1 ||
            styleEnd == input.length() - 1
        ) {
            throw new IllegalArgumentException(
                "Append options must look like append=<color>%<style>%<text>."
            );
        }
        String text = unescapeDialogueText(
            input.substring(styleEnd + 1).trim()
        );
        if (text.isEmpty()) {
            throw new IllegalArgumentException(
                "Appended dialogue text must not be empty."
            );
        }
        return new AppendedLine(
            text,
            parseDialogueColor(input.substring(0, colorEnd)),
            parseDialogueStyle(input.substring(colorEnd + 1, styleEnd))
        );
    }

    private static NamedTextColor parseDialogueColor(String colorName) {
        NamedTextColor color = colorName.equalsIgnoreCase("DEFAULT")
            ? NamedTextColor.WHITE
            : NamedTextColor.NAMES.value(colorName.toLowerCase(Locale.ROOT));
        if (color == null) {
            throw new IllegalArgumentException(
                "Use a named color such as WHITE, GOLD, or RED, or DEFAULT for WHITE."
            );
        }
        return color;
    }

        private static List<DialogueLine> parseDialogueLines(
        String input,
        SoundEffect defaultSound
    ) {
        List<String> parts = splitEscaped(input, ',');
        List<DialogueLine> lines = new java.util.ArrayList<>(parts.size());
        for (String part : parts) {
            List<String> options = splitEscaped(part, '|');
            String definition = options.get(0).trim();
            int colorEnd = definition.indexOf('%');
            int styleEnd = colorEnd < 0
                ? -1
                : definition.indexOf('%', colorEnd + 1);
            int weightEnd = styleEnd < 0
                ? -1
                : definition.indexOf('%', styleEnd + 1);
            if (
                colorEnd <= 0 ||
                styleEnd <= colorEnd + 1 ||
                weightEnd <= styleEnd + 1 ||
                weightEnd == definition.length() - 1
            ) {
                throw new IllegalArgumentException(
                    "Each dialogue must look like <color>%<style>%<weight>%<text>, with an optional |sound=... setting."
                );
            }
            NamedTextColor color = parseDialogueColor(
                definition.substring(0, colorEnd)
            );

            TextDecoration style = parseDialogueStyle(
                definition.substring(colorEnd + 1, styleEnd)
            );
            double weight;
            try {
                weight = Double.parseDouble(
                    definition.substring(styleEnd + 1, weightEnd)
                );
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(
                    "Dialogue weights must be numbers greater than 0 and at most 100.",
                    exception
                );
            }
            String text = unescapeDialogueText(
                definition.substring(weightEnd + 1).trim()
            );
            if (
                !Double.isFinite(weight) ||
                weight <= 0 ||
                weight > 100 ||
                text.isEmpty()
            ) {
                throw new IllegalArgumentException(
                    "Dialogue weights must be greater than 0 and at most 100, with non-empty text."
                );
            }
            SoundEffect soundEffect = defaultSound;
            for (int i = 1; i < options.size(); i++) {
                String option = options.get(i).trim();
                if (!option.regionMatches(true, 0, "sound=", 0, 6)) {
                    throw new IllegalArgumentException(
                        "Weighted dialogue supports only the optional sound= setting."
                    );
                }
                soundEffect = parseSoundEffect(option.substring(6));
            }
            lines.add(
                new DialogueLine(text, weight, color, style, soundEffect)
            );
        }
        return lines;
    }

    private static TextDecoration parseDialogueStyle(String styleName) {
        return switch (styleName.toLowerCase(Locale.ROOT)) {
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

    static Location getSenderLocation(CommandSender sender) {
        if (sender instanceof Player player) {
            return player.getLocation();
        }
        if (sender instanceof BlockCommandSender blockSender) {
            return blockSender.getBlock().getLocation().add(0.5, 0.5, 0.5);
        }
        if (sender instanceof Entity entity) {
            return entity.getLocation();
        }
        return null;
    }

    static double parseCoordinate(
        String value,
        String axis,
        double senderCoordinate
    ) {
        if (value.startsWith("~")) {
            String offsetText = value.substring(1);
            if (offsetText.isEmpty()) {
                return senderCoordinate;
            }
            try {
                double offset = Double.parseDouble(offsetText);
                double coordinate = senderCoordinate + offset;
                if (Double.isFinite(offset) && Double.isFinite(coordinate)) {
                    return coordinate;
                }
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(
                    "Coordinate " + axis + " must be a number or ~offset.",
                    exception
                );
            }
            throw new IllegalArgumentException(
                "Coordinate " + axis + " must be a finite number or ~offset."
            );
        }
        double coordinate;
        try {
            coordinate = Double.parseDouble(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                "Coordinate " + axis + " must be a finite number.",
                exception
            );
        }
        if (Double.isFinite(coordinate)) {
            return coordinate;
        }
        throw new IllegalArgumentException(
            "Coordinate " + axis + " must be a finite number."
        );
    }

    // Cleaner feedback for whole-number coordinates
    private static String formatCoordinate(double value) {
        return value == Math.rint(value) &&
            value >= Long.MIN_VALUE &&
            value < Long.MAX_VALUE
            ? Long.toString((long) value)
            : new java.math.BigDecimal(value)
                  .setScale(6, java.math.RoundingMode.HALF_UP)
                  .stripTrailingZeros()
                  .toPlainString();
    }

    // One usage string for all bad argument shapes
    private static void sendUsage(CommandSender sender) {
        sender.sendMessage(
            "Usage: /pvesummon <mob> <x> <y> <z> [--no-push] [<snbt>|-] " +
                "[<color>%<style>%<weight>%<text>[|sound=<sound|NONE>[%<volume>%<pitch>]],...|sequence=PLAYER <sequence-lines>|sequence=PLAYINGPVE <sequence-lines>|sequence=WEIGHTED_PLAYER <weighted-branches>|sequence=WEIGHTED_PLAYINGPVE <weighted-branches>]"
        );
    }
}
