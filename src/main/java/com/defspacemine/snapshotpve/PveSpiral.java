package com.defspacemine.snapshotpve;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Command for creating elliptical spiral particle effects.
 * /pvespiral <particle> <x> <y> <z> <majorAxis> <minorAxis> <horizontalStep> <yStep> <height> <intervalTicks> [sound|NONE] [soundTargetSelector] [color=RRGGBB] [angle=degrees]
 */
public class PveSpiral implements CommandExecutor {

    private final SnapshotPvePlugin plugin;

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
        if (args.length < 10) {
            sender.sendMessage("§cUsage: /pvespiral <particle> <x> <y> <z> <majorAxis> <minorAxis> <horizontalStep> <yStep> <height> <intervalTicks> [sound|NONE] [soundTargetSelector] [color=RRGGBB] [angle=degrees]");
            return true;
        }

        String particleStr = args[0];
        double x, y, z, majorAxis, minorAxis, horizontalStep, yStep, height;
        int intervalTicks;

        try {
            x = parseCoordinate(args[1], sender);
            y = parseCoordinate(args[2], sender);
            z = parseCoordinate(args[3], sender);
            majorAxis = Double.parseDouble(args[4]);
            minorAxis = Double.parseDouble(args[5]);
            horizontalStep = Double.parseDouble(args[6]);
            yStep = Double.parseDouble(args[7]);
            height = Double.parseDouble(args[8]);
            intervalTicks = Integer.parseInt(args[9]);
        } catch (NumberFormatException e) {
            sender.sendMessage("§cInvalid number format: " + e.getMessage());
            return true;
        }

        if (majorAxis <= 0 || minorAxis <= 0 || horizontalStep <= 0 || yStep <= 0 || height <= 0 || intervalTicks < 1) {
            sender.sendMessage("§cDimensions, steps, and interval must be positive.");
            return true;
        }

        World world = getWorld(sender);
        if (world == null) {
            sender.sendMessage("§cNo world found.");
            return true;
        }

        String soundName = args.length > 10 ? args[10] : "NONE";
        String soundTargetSelector = args.length > 11 ? args[11] : "";
        int colorRGB = 0xFFFFFF;
        double anglePerStep = 0;

        // Parse optional parameters
        for (int i = 12; i < args.length; i++) {
            if (args[i].startsWith("color=")) {
                try {
                    colorRGB = (int) Long.parseLong(args[i].substring(6), 16);
                } catch (NumberFormatException e) {
                    sender.sendMessage("§cInvalid color format. Use color=RRGGBB");
                    return true;
                }
            } else if (args[i].startsWith("angle=")) {
                try {
                    anglePerStep = Double.parseDouble(args[i].substring(6));
                } catch (NumberFormatException e) {
                    sender.sendMessage("§cInvalid angle format.");
                    return true;
                }
            }
        }

        // Spawn the spiral
        spawnSpiral(world, particleStr, x, y, z, majorAxis, minorAxis, horizontalStep, yStep, height, intervalTicks, soundName, soundTargetSelector, colorRGB, anglePerStep);
        sender.sendMessage("§aSpiral spawned!");
        return true;
    }

    /**
     * Parse a coordinate that may be absolute or relative (~).
     */
    private double parseCoordinate(String coord, CommandSender sender) {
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
     * Get the world for the sender.
     */
    private World getWorld(CommandSender sender) {
        if (sender instanceof Player) {
            return ((Player) sender).getWorld();
        }
        return Bukkit.getWorlds().get(0);
    }

    /**
     * Spawn the elliptical spiral.
     */
    private void spawnSpiral(
        World world,
        String particleStr,
        double centerX,
        double centerY,
        double centerZ,
        double majorAxis,
        double minorAxis,
        double horizontalStep,
        double yStep,
        double height,
        int intervalTicks,
        String soundName,
        String soundTargetSelector,
        int colorRGB,
        double anglePerStep
    ) {
        Particle particle;
        try {
            particle = Particle.valueOf(particleStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            return;
        }

        int numRings = (int) Math.ceil(height / yStep);

        for (int ring = 0; ring < numRings; ring++) {
            double currentHeight = centerY + (ring * yStep);
            if (currentHeight - centerY > height) {
                break;
            }

            // Calculate perimeter circumference for this ellipse
            double a = majorAxis;
            double b = minorAxis;
            double perimeter = Math.PI * (a + b) * (1 + 3 * Math.pow(a - b, 2) / (Math.pow(a + b, 2) * (10 + Math.sqrt(4 - 3 * Math.pow((a - b) / (a + b), 2)))));

            int particlesPerRing = Math.max(1, (int) Math.ceil(perimeter / horizontalStep));
            if (particlesPerRing > 1024) {
                return; // Too many particles
            }

            for (int i = 0; i < particlesPerRing; i++) {
                double theta = (2 * Math.PI * i) / particlesPerRing;

                // Apply rotation per ring
                double rotatedTheta = theta + Math.toRadians(anglePerStep * ring);

                // Ellipse parametric equations
                double px = centerX + majorAxis * Math.cos(rotatedTheta);
                double pz = centerZ + minorAxis * Math.sin(rotatedTheta);

                Location particleLoc = new Location(world, px, currentHeight, pz);

                // Spawn particle with proper handling for dust
                if (particle == Particle.DUST) {
                    float r = ((colorRGB >> 16) & 0xFF) / 255.0f;
                    float g = ((colorRGB >> 8) & 0xFF) / 255.0f;
                    float blue = (colorRGB & 0xFF) / 255.0f;
                    world.spawnParticle(particle, particleLoc, 0, new Particle.DustOptions(
                        org.bukkit.Color.fromRGB(colorRGB),
                        1.0f
                    ));
                } else {
                    world.spawnParticle(particle, particleLoc, 0, 0.0, 0.0, 0.0, 0.0);
                }
            }

            // Play sound once per ring
            if (!soundName.equals("NONE")) {
                try {
                    Sound sound = Sound.valueOf(soundName.toUpperCase());
                    if (soundTargetSelector.isEmpty()) {
                        world.playSound(new Location(world, centerX, currentHeight, centerZ), sound, 1.0f, 1.0f);
                    } else {
                        // Would need to parse selector, skip for now
                        world.playSound(new Location(world, centerX, currentHeight, centerZ), sound, 1.0f, 1.0f);
                    }
                } catch (IllegalArgumentException e) {
                    // Invalid sound name, skip
                }
            }
        }
    }
}
