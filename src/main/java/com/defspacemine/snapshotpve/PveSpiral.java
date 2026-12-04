package com.defspacemine.snapshotpve;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;

/**
 * Command for creating elliptical spiral particle effects that expand and rise.
 * Ring expands outward (startRadius → endRadius) while rising upward with color gradient.
 * /pvespiral <particle> <x> <y> <z> <startRadius> <endRadius> <height> <tickDuration> [sound|NONE] [startColor=RRGGBB] [endColor=RRGGBB] [size=float]
 */
public class PveSpiral implements CommandExecutor {

    private final SnapshotPvePlugin plugin;
    private final Map<UUID, SpiralTask> activeSprials = new HashMap<>();

    public PveSpiral(SnapshotPvePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(
        @NotNull CommandSender sender,
        @NotNull Command command,
        @NotNull String label,
        @NotNull String[] args
    ) {
        if (!sender.hasPermission("snapshotpve.spiral")) {
            sender.sendMessage("§cYou do not have permission to use this command.");
            return true;
        }

        if (args.length < 8) {
            sender.sendMessage("§cUsage: /pvespiral <particle> <x> <y> <z> <startRadius> <endRadius> <height> <tickDuration> [sound|NONE] [startColor=RRGGBB] [endColor=RRGGBB] [size=float]");
            return true;
        }

        String particleStr = args[0];
        double x, y, z, startRadius, endRadius, height;
        int tickDuration;

        try {
            x = parseCoordinateX(args[1], sender);
            y = parseCoordinateY(args[2], sender);
            z = parseCoordinateZ(args[3], sender);
            startRadius = Double.parseDouble(args[4]);
            endRadius = Double.parseDouble(args[5]);
            height = Double.parseDouble(args[6]);
            tickDuration = Integer.parseInt(args[7]);
        } catch (NumberFormatException e) {
            sender.sendMessage("§cInvalid number format: " + e.getMessage());
            return true;
        }

        if (startRadius < 0 || endRadius < 0 || height <= 0 || tickDuration < 1) {
            sender.sendMessage("§cRadii must be non-negative, height and duration must be positive.");
            return true;
        }

        World world = getWorld(sender);
        if (world == null) {
            sender.sendMessage("§cNo world found.");
            return true;
        }

        String soundName = args.length > 8 ? args[8] : "NONE";
        int startColorRGB = 0x00FF00;
        int endColorRGB = 0xFFFFFF;
        float dustSize = 1.0f;

        // Parse optional parameters
        for (int i = 9; i < args.length; i++) {
            if (args[i].startsWith("startColor=")) {
                try {
                    startColorRGB = (int) Long.parseLong(args[i].substring(11), 16);
                } catch (NumberFormatException e) {
                    sender.sendMessage("§cInvalid startColor format. Use startColor=RRGGBB");
                    return true;
                }
            } else if (args[i].startsWith("endColor=")) {
                try {
                    endColorRGB = (int) Long.parseLong(args[i].substring(9), 16);
                } catch (NumberFormatException e) {
                    sender.sendMessage("§cInvalid endColor format. Use endColor=RRGGBB");
                    return true;
                }
            } else if (args[i].startsWith("size=")) {
                try {
                    dustSize = Float.parseFloat(args[i].substring(5));
                    if (dustSize <= 0) {
                        sender.sendMessage("§cDust size must be positive.");
                        return true;
                    }
                } catch (NumberFormatException e) {
                    sender.sendMessage("§cInvalid size format. Use size=float");
                    return true;
                }
            }
        }

        // Start spiral animation
        UUID spiralId = UUID.randomUUID();
        SpiralTask task = new SpiralTask(plugin, world, particleStr, x, y, z, startRadius, endRadius, height, tickDuration, soundName, startColorRGB, endColorRGB, dustSize, spiralId);
        activeSprials.put(spiralId, task);
        task.runTaskTimer(plugin, 0, 1);
        sender.sendMessage("§aSpiral animation spawned! Duration: " + tickDuration + " ticks. ID: " + spiralId);
        return true;
    }

    /**
     * Parse an X coordinate that may be absolute or relative (~).
     */
    private double parseCoordinateX(String coord, CommandSender sender) {
        if (coord.startsWith("~")) {
            if (!(sender instanceof Player)) {
                throw new NumberFormatException("Cannot use ~ without a player position");
            }
            Player player = (Player) sender;
            if (coord.equals("~")) {
                return player.getLocation().getX();
            }
            double offset = Double.parseDouble(coord.substring(1));
            return player.getLocation().getX() + offset;
        }
        return Double.parseDouble(coord);
    }

    /**
     * Parse a Y coordinate that may be absolute or relative (~).
     */
    private double parseCoordinateY(String coord, CommandSender sender) {
        if (coord.startsWith("~")) {
            if (!(sender instanceof Player)) {
                throw new NumberFormatException("Cannot use ~ without a player position");
            }
            Player player = (Player) sender;
            if (coord.equals("~")) {
                return player.getLocation().getY();
            }
            double offset = Double.parseDouble(coord.substring(1));
            return player.getLocation().getY() + offset;
        }
        return Double.parseDouble(coord);
    }

    /**
     * Parse a Z coordinate that may be absolute or relative (~).
     */
    private double parseCoordinateZ(String coord, CommandSender sender) {
        if (coord.startsWith("~")) {
            if (!(sender instanceof Player)) {
                throw new NumberFormatException("Cannot use ~ without a player position");
            }
            Player player = (Player) sender;
            if (coord.equals("~")) {
                return player.getLocation().getZ();
            }
            double offset = Double.parseDouble(coord.substring(1));
            return player.getLocation().getZ() + offset;
        }
        return Double.parseDouble(coord);
    }

    /**
     * Get the world for the sender.
     */
    private World getWorld(CommandSender sender) {
        if (sender instanceof Player) {
            return ((Player) sender).getWorld();
        }
        if (sender instanceof BlockCommandSender) {
            return ((BlockCommandSender) sender).getBlock().getWorld();
        }
        return Bukkit.getWorlds().get(0);
    }

    /**
     * Task that animates the spiral expanding and rising over its duration.
     */
    private class SpiralTask extends BukkitRunnable {

        private final World world;
        private final String particleStr;
        private final double centerX, centerY, centerZ;
        private final double startRadius, endRadius, height;
        private final String soundName;
        private final int startColorRGB, endColorRGB;
        private final float dustSize;
        private final UUID spiralId;
        private final int tickDuration;
        private int elapsedTicks = 0;

        SpiralTask(
            SnapshotPvePlugin plugin,
            World world,
            String particleStr,
            double centerX,
            double centerY,
            double centerZ,
            double startRadius,
            double endRadius,
            double height,
            int tickDuration,
            String soundName,
            int startColorRGB,
            int endColorRGB,
            float dustSize,
            UUID spiralId
        ) {
            this.world = world;
            this.particleStr = particleStr;
            this.centerX = centerX;
            this.centerY = centerY;
            this.centerZ = centerZ;
            this.startRadius = startRadius;
            this.endRadius = endRadius;
            this.height = height;
            this.soundName = soundName;
            this.startColorRGB = startColorRGB;
            this.endColorRGB = endColorRGB;
            this.dustSize = dustSize;
            this.spiralId = spiralId;
            this.tickDuration = tickDuration;
        }

        @Override
        public void run() {
            // Check if duration exceeded
            if (elapsedTicks >= tickDuration) {
                cancel();
                activeSprials.remove(spiralId);
                return;
            }

            Particle particle;
            try {
                particle = Particle.valueOf(particleStr.toUpperCase());
            } catch (IllegalArgumentException e) {
                cancel();
                activeSprials.remove(spiralId);
                return;
            }

            // Calculate progress (0 to 1) through the animation
            double progress = (double) elapsedTicks / tickDuration;

            // Ring expands outward: lerp from startRadius to endRadius
            double currentRadius = startRadius + (endRadius - startRadius) * progress;

            // Spiral around with many points to create a continuous ring
            int pointCount = 32;
            for (int i = 0; i < pointCount; i++) {
                // Angle around the circle
                double angle = (2 * Math.PI * i) / pointCount;

                // Parametric position on the expanding ring
                double px = centerX + currentRadius * Math.cos(angle);
                double pz = centerZ + currentRadius * Math.sin(angle);

                // Particle position (rises upward, wrapping as it rises)
                // Multiple spirals stacked vertically for visual continuity
                double verticalPhase = (progress + (double) i / pointCount) % 1.0;
                double py = centerY + height * verticalPhase;

                Location particleLoc = new Location(world, px, py, pz);

                // Color gradient based on height (vertical progress)
                Color particleColor = lerpColor(startColorRGB, endColorRGB, verticalPhase);

                // Spawn particle
                if (particle == Particle.DUST) {
                    world.spawnParticle(particle, particleLoc, 1, 0, 0, 0, 0,
                        new Particle.DustOptions(particleColor, dustSize));
                } else {
                    world.spawnParticle(particle, particleLoc, 1, 0, 0, 0, 0);
                }
            }

            // Play sound periodically
            if (!soundName.equals("NONE") && elapsedTicks % 10 == 0) {
                try {
                    Sound sound = Sound.valueOf(soundName.toUpperCase());
                    world.playSound(new Location(world, centerX, centerY, centerZ), sound, 1.0f, 1.0f);
                } catch (IllegalArgumentException e) {
                    // Invalid sound name, skip
                }
            }

            elapsedTicks++;
        }

        /**
         * Linearly interpolate between two RGB colors.
         */
        private Color lerpColor(int colorA, int colorB, double t) {
            int rA = (colorA >> 16) & 0xFF;
            int gA = (colorA >> 8) & 0xFF;
            int bA = colorA & 0xFF;

            int rB = (colorB >> 16) & 0xFF;
            int gB = (colorB >> 8) & 0xFF;
            int bB = colorB & 0xFF;

            int r = (int) (rA + (rB - rA) * t);
            int g = (int) (gA + (gB - gA) * t);
            int b = (int) (bA + (bB - bA) * t);

            return Color.fromRGB(r, g, b);
        }
    }
}
