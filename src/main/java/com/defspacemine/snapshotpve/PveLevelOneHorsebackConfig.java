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
     * Duration of charging phase in ticks. Default: 30 (1.5 seconds)
     */
    public int getTelegraphDurationTicks() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.telegraph_duration_ticks",
            30
        );
    }

    /**
     * Duration of stunned phase in ticks. Default: 160 (8 seconds)
     */
    public int getStunDurationTicks() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.stun_duration_ticks",
            160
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
     * Maximum trample distance in blocks. Default: 25.0
     */
    public double getMaxDashDistance() {
        return plugin.getConfig().getDouble(
            "keyholder-mounted.max_dash_distance",
            25.0
        );
    }

    /**
     * Sound played when the horse successfully hits a player. Default: ENTITY_MACE_SMASH
     */
    public String getHitSound() {
        return plugin.getConfig().getString(
            "keyholder-mounted.hit_sound",
            "ENTITY_MACE_SMASH"
        );
    }

    /**
     * Number of block particles to spawn on hit. Default: 20
     */
    public int getHitParticleCount() {
        return plugin.getConfig().getInt(
            "keyholder-mounted.hit_particle_count",
            20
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
        // Build config path with phase name
        String configPath = "keyholder-mounted.bossbar.phases." + phase + ".text";
        String text = plugin.getConfig().getString(configPath);
        
        // Return text if found, otherwise use fallback
        if (text != null && !text.isEmpty()) {
            return text;
        }
        
        // Fallback defaults for each phase
        switch (phase) {
            case "charging":
                return "§c 👁 AIMING 👁";
            case "trample":
                return "§4⚔ CHARGING ⚔";
            case "stunned":
                return "§7𐂃 STUNNED 𐂃";
            case "recovering":
            case "cooldown":
                return "§6❤ RECOVERING ❤";
            default:
                return "§6❤ RECOVERING ❤";
        }
    }

    /**
     * Get the sound for a specific phase.
     */
    public String getPhaseSound(String phase) {
        String configPath = "keyholder-mounted.bossbar.phases." + phase + ".sound";
        String sound = plugin.getConfig().getString(configPath);
        
        // Return sound if found, otherwise use fallback
        if (sound != null && !sound.isEmpty()) {
            return sound;
        }
        
        // Fallback defaults for each phase
        switch (phase) {
            case "charging":
                return "ENTITY_EVOKER_PREPARE_SUMMON";
            case "trample":
                return "ENTITY_WARDEN_STEP";
            case "stunned":
                return "BLOCK_ANVIL_LAND";
            case "recovering":
            case "cooldown":
                return "BLOCK_BEACON_POWER_SELECT";
            default:
                return null;
        }
    }
}
