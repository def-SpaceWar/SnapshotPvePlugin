package com.defspacemine.snapshotpve;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * Animates entity size changes over time with configurable easing functions.
 * Syntax: /pvesize <selector> <startSize> <endSize> <ticks> <linear|exponential|sinusoidal>
 */
public class PveSize implements CommandExecutor {

    private final Plugin plugin;
    private final Map<Entity, SizeAnimator> activeAnimations = new HashMap<>();

    public PveSize(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 5) {
            sender.sendMessage(
                Component.text(
                    "Usage: /pvesize <selector> <startSize> <endSize> <ticks> <linear|exponential|sinusoidal>",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        String selector = args[0];
        double startSize;
        double endSize;
        int ticks;
        String easingType;

        try {
            startSize = Double.parseDouble(args[1]);
            endSize = Double.parseDouble(args[2]);
            ticks = Integer.parseInt(args[3]);
            easingType = args[4].toLowerCase(Locale.ROOT);
        } catch (NumberFormatException e) {
            sender.sendMessage(Component.text("Invalid parameters.", NamedTextColor.RED));
            return true;
        }

        if (ticks <= 0) {
            sender.sendMessage(Component.text("Ticks must be positive.", NamedTextColor.RED));
            return true;
        }

        if (!easingType.matches("linear|exponential|sinusoidal")) {
            sender.sendMessage(
                Component.text(
                    "Easing type must be linear, exponential, or sinusoidal.",
                    NamedTextColor.RED
                )
            );
            return true;
        }

        // Execute selector
        String fullCommand = String.format(
            "minecraft:execute as %s run data merge entity @s {}",
            selector
        );

        List<Entity> entities = new ArrayList<>();
        for (String selectorPart : selector.split(",")) {
            try {
                List<Entity> selected = Bukkit.selectEntities(sender, selectorPart.trim());
                entities.addAll(selected);
            } catch (IllegalArgumentException e) {
                sender.sendMessage(
                    Component.text(
                        "Invalid selector: " + selectorPart,
                        NamedTextColor.RED
                    )
                );
                return true;
            }
        }

        if (entities.isEmpty()) {
            sender.sendMessage(Component.text("No entities matched the selector.", NamedTextColor.YELLOW));
            return true;
        }

        int animatedCount = 0;
        for (Entity entity : entities) {
            if (entity instanceof LivingEntity living) {
                // Cancel existing animation for this entity if any
                if (activeAnimations.containsKey(entity)) {
                    activeAnimations.get(entity).cancel();
                }

                SizeAnimator animator = new SizeAnimator(living, startSize, endSize, ticks, easingType);
                animator.start();
                activeAnimations.put(entity, animator);
                animatedCount++;
            }
        }

        sender.sendMessage(
            Component.text(
                "Started size animation for " + animatedCount + " entity(ies).",
                NamedTextColor.GREEN
            )
        );
        return true;
    }

    private class SizeAnimator {
        private final LivingEntity entity;
        private final double startSize;
        private final double endSize;
        private final int totalTicks;
        private final String easingType;
        private int elapsedTicks = 0;
        private BukkitTask task;

        SizeAnimator(LivingEntity entity, double startSize, double endSize, int ticks, String easingType) {
            this.entity = entity;
            this.startSize = startSize;
            this.endSize = endSize;
            this.totalTicks = ticks;
            this.easingType = easingType;
        }

        void start() {
            task = Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::tick,
                0L,
                1L
            );
        }

        void tick() {
            if (!entity.isValid()) {
                cancel();
                activeAnimations.remove(entity);
                return;
            }

            double progress = (double) elapsedTicks / totalTicks;
            double eased = easeValue(progress, easingType);
            double currentSize = startSize + (endSize - startSize) * eased;

            AttributeInstance sizeAttr = entity.getAttribute(Attribute.SCALE);
            if (sizeAttr != null) {
                sizeAttr.setBaseValue(currentSize);
            }

            elapsedTicks++;
            if (elapsedTicks > totalTicks) {
                cancel();
                activeAnimations.remove(entity);
            }
        }

        void cancel() {
            if (task != null) {
                task.cancel();
                task = null;
            }
        }
    }

    private double easeValue(double progress, String easingType) {
        return switch (easingType) {
            case "linear" -> progress;
            case "exponential" -> easeExponential(progress);
            case "sinusoidal" -> easeSinusoidal(progress);
            default -> progress;
        };
    }

    private double easeExponential(double t) {
        if (t == 0) return 0;
        if (t == 1) return 1;
        return t < 0.5 ? Math.pow(2, 20 * t - 10) / 2 : (2 - Math.pow(2, -20 * t + 10)) / 2;
    }

    private double easeSinusoidal(double t) {
        return -(Math.cos(Math.PI * t) - 1) / 2;
    }
}
