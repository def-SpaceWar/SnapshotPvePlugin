package com.defspacemine.snapshotpve;

import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.plugin.Plugin;

/**
 * Configuration handler for PveLevelOneHorseback.
 * Loads all configurable values from the main config.yml under the keyholder-mounted section.
 */
public class PveLevelOneHorsebackConfig {

    private final Plugin plugin;

    public PveLevelOneHorsebackConfig(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Speed multiplier for dash velocity. Default: 1.8
     */
    public double getDashSpeed() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.dash_speed",
            1.8
        );
    }

    /**
     * Cooldown between attacks in ticks. Default: 200 (10 seconds at 20 TPS)
     */
    public int getAttackCooldownTicks() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.attack_cooldown_ticks",
            200
        );
    }

    /**
     * Duration of stun effect in ticks. Default: 70 (3.5 seconds)
     */
    public int getStunDurationTicks() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.stun_duration_ticks",
            70
        );
    }

    /**
     * Radius for attack damage in blocks. Default: 1.0
     */
    public double getAttackRadius() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.attack_radius",
            1.0
        );
    }

    /**
     * Self-damage percentage of horse's max HP on collision. Default: 15.0
     */
    public double getSelfDamagePercentage() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.self_damage_percentage",
            15.0
        );
    }

    /**
     * Duration of telegraph phase in ticks. Default: 30 (1.5 seconds)
     */
    public int getTelegraphDurationTicks() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.telegraph_duration_ticks",
            30
        );
    }

    /**
     * Knockback strength multiplier. Default: 0.5
     */
    public double getKnockbackStrength() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.knockback_strength",
            0.5
        );
    }

    /**
     * Maximum dash distance in blocks. Default: 25.0
     */
    public double getMaxDashDistance() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.max_dash_distance",
            25.0
        );
    }

    /**
     * Damage dealt to players in dash radius. Default: 8.0 (4 hearts)
     */
    public double getDashDamage() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.dash_damage",
            8.0
        );
    }

    /**
     * Duration of Slowness II effect on hit players in ticks. Default: 40 (2 seconds)
     */
    public int getSlownessDurationTicks() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.slowness_duration_ticks",
            40
        );
    }

    // Boss bar configuration methods

    /**
     * Whether to enable the boss bar. Default: true
     */
    public boolean isBossBarEnabled() {
        return plugin.getConfig().getBoolean(
            "keyholder-mounted.bossbar.enabled",
            true
        );
    }

    /**
     * Boss bar color. Default: RED
     */
    public BarColor getBossBarColor() {
        try {
            String colorStr = plugin.getConfig().getString(
                "keyholder-mounted.bossbar.color",
                "RED"
            );
            return BarColor.valueOf(colorStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            return BarColor.RED;
        }
    }

    /**
     * Boss bar style. Default: SEGMENTED_10
     */
    public BarStyle getBossBarStyle() {
        try {
            String styleStr = plugin.getConfig().getString(
                "keyholder-mounted.bossbar.style",
                "SEGMENTED_10"
            );
            return BarStyle.valueOf(styleStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            return BarStyle.SEGMENTED_10;
        }
    }

    /**
     * Whether to create fog effect. Default: false
     */
    public boolean isBossBarCreateFog() {
        return plugin.getConfig().getBoolean(
            "keyholder-mounted.bossbar.create_fog",
            false
        );
    }

    /**
     * Get the boss bar text for a specific phase.
     */
    public String getBossBarPhaseText(String phase) {
        // Reload config to ensure fresh values
        plugin.reloadConfig();
        
        // Build config path with phase name
        String configPath = "keyholder-mounted.bossbar.phases." + phase + ".text";
        String text = plugin.getConfig().getString(configPath);
        
        // Return text or generic default if not found
        if (text != null && !text.isEmpty()) {
            return text;
        }
        
        // Fallback defaults for each phase
        switch (phase) {
            case "dash":
                return "§4⚔ CHARGING ⚔";
            case "stun":
                return "§7𐂃 STUNNED 𐂃";
            case "cooldown":
                return "§6❤ RECOVERING ❤";
            default:
                return "§c⚡ PHASE ⚡";
        }
    }

    /**
     * Get the boss bar progress for a specific phase.
     */
    public double getBossBarPhaseProgress(String phase) {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.bossbar.phases." + phase + ".progress",
            0.33
        );
    }
}
