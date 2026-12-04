package com.defspacemine.snapshotpve;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.ZombieHorse;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * Handles the mounted Keyholder boss phase for PVE Level One.
 * When a Zombie (Keyholder) is riding a Zombie Horse and both have the appropriate tags,
 * this listener triggers trample attacks with telegraph, dash, and collision mechanics.
 */
public class PveLevelOneHorseback implements Listener {

    private final SnapshotPvePlugin plugin;
    private final Map<UUID, BossState> activeBosses = new HashMap<>();
    private final PveLevelOneHorsebackConfig config;

    public PveLevelOneHorseback(SnapshotPvePlugin plugin) {
        this.plugin = plugin;
        this.config = new PveLevelOneHorsebackConfig(plugin);
    }

    /**
     * Tracks state for each mounted Keyholder boss.
     */
    private static class BossState {
        UUID bossUUID;
        UUID horseUUID;
        LivingEntity boss;
        ZombieHorse horse;
        long lastAttackTime;
        int telegraphStartTick = -1;
        UUID lastTargetPlayerUUID;
        Vector telegraphVector;
        Vector dashStartPos;
        int dashTicksElapsed;
        boolean isDashing;
        boolean collidedWithWall = false;
        String currentPhase = "cooldown";
        long stunEndTime = 0; // Track when stun phase ends
        BukkitTask mainTask;
        BossBar bossBar;
        long phaseStartTime; // Track when phase started for timer

        BossState(UUID bossUUID, UUID horseUUID, LivingEntity boss, ZombieHorse horse) {
            this.bossUUID = bossUUID;
            this.horseUUID = horseUUID;
            this.boss = boss;
            this.horse = horse;
            this.lastAttackTime = System.currentTimeMillis();
            this.phaseStartTime = System.currentTimeMillis();
        }

        boolean isValid() {
            return boss != null && boss.isValid() && horse != null && horse.isValid();
        }
    }

    /**
     * Check if an entity is a valid mounted Keyholder boss on spawn.
     */
    @EventHandler
    public void onEntitySpawn(org.bukkit.event.entity.CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof ZombieHorse horse)) {
            return;
        }

        // Check if horse has a passenger that is the Keyholder
        checkAndActivateBossIfMounted(horse);
    }

    /**
     * Check when entity mounts (for summoned entities that bypass CreatureSpawnEvent).
     */
    @EventHandler
    public void onEntityMount(org.bukkit.event.entity.EntityMountEvent event) {
        if (!(event.getMount() instanceof ZombieHorse horse)) {
            return;
        }

        // Check immediately
        checkAndActivateBossIfMounted(horse);

        // Also check on next tick in case passenger list hasn't updated yet
        Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, () -> {
            checkAndActivateBossIfMounted(horse);
        }, 1L);
    }

    /**
     * Check if a horse has a valid mounted Keyholder and activate the phase.
     */
    private void checkAndActivateBossIfMounted(ZombieHorse horse) {
        // Check if horse already has an active boss state
        if (activeBosses.values().stream().anyMatch(state -> state.horseUUID.equals(horse.getUniqueId()))) {
            return;
        }

        // Check if horse has a passenger that is the Keyholder
        for (Entity passenger : horse.getPassengers()) {
            if (!(passenger instanceof Zombie boss)) {
                continue;
            }

            Set<String> bossTags = boss.getScoreboardTags();
            if (!bossTags.contains("keyholder") || !bossTags.contains("pvehorsebackrider")) {
                continue;
            }

            // Found a valid mounted Keyholder boss
            BossState state = new BossState(boss.getUniqueId(), horse.getUniqueId(), boss, horse);
            activeBosses.put(boss.getUniqueId(), state);
            startMainTask(state);
            break;
        }
    }

    /**
     * Clean up boss state when the boss dies.
     */
    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        BossState state = activeBosses.remove(event.getEntity().getUniqueId());
        if (state != null) {
            if (state.mainTask != null) {
                state.mainTask.cancel();
            }
            if (state.bossBar != null) {
                state.bossBar.removeAll();
            }
        }
    }

    /**
     * Clean up boss state when dismounted or removed.
     */
    @EventHandler
    public void onEntityDismount(EntityDismountEvent event) {
        BossState state = activeBosses.get(event.getEntity().getUniqueId());
        if (state != null) {
            if (state.mainTask != null) {
                state.mainTask.cancel();
            }
            if (state.bossBar != null) {
                state.bossBar.removeAll();
            }
            activeBosses.remove(event.getEntity().getUniqueId());
        }
    }

    @EventHandler
    public void onEntityRemove(EntityRemoveEvent event) {
        BossState state = activeBosses.get(event.getEntity().getUniqueId());
        if (state != null) {
            if (state.mainTask != null) {
                state.mainTask.cancel();
            }
            if (state.bossBar != null) {
                state.bossBar.removeAll();
            }
            activeBosses.remove(event.getEntity().getUniqueId());
        }
    }

    /**
     * Clean up boss state when a player dies.
     */
    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        for (BossState state : activeBosses.values()) {
            if (state.bossBar != null) {
                state.bossBar.removeAll();
            }
        }
    }

    /**
     * Start the main control task for a boss.
     */
    private void startMainTask(BossState state) {
        state.mainTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!state.isValid()) {
                    activeBosses.remove(state.bossUUID);
                    this.cancel();
                    return;
                }

                tickBoss(state);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /**
     * Main tick logic for a boss.
     */
    private void tickBoss(BossState state) {
        long currentTime = System.currentTimeMillis();
        long timeSinceLastAttack = currentTime - state.lastAttackTime;
        int configCooldown = config.getAttackCooldownTicks() * 50; // Convert ticks to ms (1 tick = 50ms)

        // Check if stun phase is active
        if (state.stunEndTime > 0 && currentTime < state.stunEndTime) {
            state.currentPhase = "stun";
        } else if (state.stunEndTime > 0 && currentTime >= state.stunEndTime) {
            // Stun phase just ended
            state.stunEndTime = 0;
            state.currentPhase = "cooldown";
            state.phaseStartTime = currentTime;
        }

        // Check if we should start a dash (no telegraph phase, only if not in stun)
        if (!state.isDashing && state.stunEndTime == 0 && timeSinceLastAttack >= configCooldown) {
            startDash(state);
        }

        // Handle dash phase
        if (state.isDashing) {
            tickDash(state);
            state.currentPhase = "dash";
        } else if (state.stunEndTime == 0) {
            state.currentPhase = "cooldown";
        }

        // Update bossbar every tick to show timer progress
        updateBossBar(state, state.currentPhase);
    }

    /**
     * Start the dash phase directly (no telegraph).
     */
    private void startDash(BossState state) {
        state.isDashing = true;
        state.dashTicksElapsed = 0;
        state.collidedWithWall = false;
        state.currentPhase = "dash";
        state.phaseStartTime = System.currentTimeMillis();
        state.dashStartPos = state.horse.getLocation().toVector();

        // Find target player: nearest playingPVE player
        Player targetPlayer = findNearestPlayingPVEPlayer(state.horse);
        if (targetPlayer != null) {
            state.lastTargetPlayerUUID = targetPlayer.getUniqueId();
        }

        // Find dash direction via raycast from horse through target player
        Vector horsePos = state.horse.getLocation().toVector().add(new Vector(0, 1, 0));
        Vector direction;
        
        if (targetPlayer != null) {
            Vector targetPos = targetPlayer.getLocation().toVector().add(new Vector(0, 0.5, 0));
            direction = targetPos.subtract(horsePos).normalize();
        } else {
            direction = new Vector(1, 0, 0);
        }

        // Store the direction for the dash (keep only XZ, ignore Y)
        state.telegraphVector = new Vector(direction.getX(), 0, direction.getZ()).normalize();

        // Disable AI and apply dash velocity
        state.horse.setAI(false);
        state.boss.setAI(false);
        
        // Apply dash velocity with significant upward trajectory to get over obstacles
        Vector dashVel = state.telegraphVector.multiply(config.getDashSpeed()).add(new Vector(0, 1.0, 0));
        state.horse.setVelocity(dashVel);
        state.boss.setVelocity(new Vector(0, 0.5, 0));

        // Update bossbar for dash phase
        updateBossBar(state, "dash");
    }

    /**
     * Handle dash phase ticking.
     */
    private void tickDash(BossState state) {
        state.dashTicksElapsed++;

        // Keep velocity going in dash direction with upward trajectory
        Vector dashVel = state.telegraphVector.multiply(config.getDashSpeed()).add(new Vector(0, 1.0, 0));
        state.horse.setVelocity(dashVel);
        state.boss.setVelocity(new Vector(0, 0.5, 0));

        // Check collision (skip first 5 ticks to avoid false positives from starting position)
        if (state.dashTicksElapsed > 5) {
            if (hasCollisionAhead(state.horse)) {
                state.collidedWithWall = true;
                endDashApplyStun(state);
                return;
            }
        }

        // Check if max distance reached (based on actual position change)
        if (state.dashStartPos != null) {
            Vector delta = state.horse.getLocation().toVector().subtract(state.dashStartPos);
            // Only XZ distance (ignore Y)
            double distanceTraveled = Math.sqrt(delta.getX() * delta.getX() + delta.getZ() * delta.getZ());
            
            if (distanceTraveled >= config.getMaxDashDistance()) {
                endDashApplyStun(state);
                return;
            }
        }

        // Apply damage and effects to nearby players
        applyDashDamage(state);

        // Spawn particles around horse
        spawnDashParticles(state.horse);
    }

    /**
     * Check if horse will collide with solid blocks ahead.
     */
    private boolean hasCollisionAhead(ZombieHorse horse) {
        Vector vel = horse.getVelocity();
        double velocityMagnitude = vel.length();
        
        // Only check if horse is actually moving
        if (velocityMagnitude < 0.1) {
            return false;
        }

        Vector direction = vel.normalize();
        Vector checkPos = horse.getLocation().toVector().add(direction.multiply(0.5));

        try {
            // Check blocks ahead with increased distance
            RayTraceResult result = horse.getWorld().rayTraceBlocks(
                checkPos.toLocation(horse.getWorld()),
                direction,
                2.5  // Increased from 1.0 to detect collision sooner
            );

            return result != null && result.getHitBlock() != null;
        } catch (IllegalArgumentException e) {
            // Direction is invalid (magnitude 0), skip collision check
            return false;
        }
    }

    /**
     * End dash and apply stun if collided with wall.
     */
    private void endDashApplyStun(BossState state) {
        state.isDashing = false;
        state.lastAttackTime = System.currentTimeMillis();
        state.phaseStartTime = System.currentTimeMillis();

        // Stop movement and re-enable AI
        state.horse.setVelocity(new Vector(0, 0, 0));
        state.boss.setVelocity(new Vector(0, 0, 0));
        state.horse.setAI(true);
        state.boss.setAI(true);

        // Only apply effects if collision occurred
        if (state.collidedWithWall) {
            state.currentPhase = "stun";
            int stunDurationTicks = config.getStunDurationTicks();
            int stunDurationMs = stunDurationTicks * 50; // Convert ticks to ms (1 tick = 50ms)
            state.stunEndTime = System.currentTimeMillis() + stunDurationMs;

            // Play collision sounds
            state.horse.getWorld().playSound(
                state.horse.getLocation(),
                Sound.ENTITY_IRON_GOLEM_HURT,
                1.0f,
                1.0f
            );
            state.horse.getWorld().playSound(
                state.horse.getLocation(),
                Sound.BLOCK_ANVIL_LAND,
                1.0f,
                1.0f
            );

            // Spawn flashy collision particles
            spawnCollisionParticles(state.horse);

            // Apply self-damage to horse
            double selfDamage = state.horse.getMaxHealth() * (config.getSelfDamagePercentage() / 100.0);
            state.horse.damage(selfDamage);

            // Apply stun (Slowness 10)
            state.horse.addPotionEffect(
                new PotionEffect(PotionEffectType.SLOWNESS, stunDurationTicks, 9, false, false)
            );
            state.horse.setGlowing(true);
            state.boss.addPotionEffect(
                new PotionEffect(PotionEffectType.SLOWNESS, stunDurationTicks, 9, false, false)
            );
            state.boss.setGlowing(true);

            // Update bossbar for stun phase
            updateBossBar(state, "stun");

            // Schedule end of stun to remove visual effects and clear potion effects
            Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, () -> {
                if (state.isValid()) {
                    state.horse.setGlowing(false);
                    state.boss.setGlowing(false);
                    state.horse.removePotionEffect(PotionEffectType.SLOWNESS);
                    state.boss.removePotionEffect(PotionEffectType.SLOWNESS);
                }
            }, stunDurationTicks);
        } else {
            // No collision - just go to cooldown
            state.currentPhase = "cooldown";
            state.stunEndTime = 0;
            updateBossBar(state, "cooldown");
        }
    }

    /**
     * Apply damage and effects to players in dash radius.
     */
    private void applyDashDamage(BossState state) {
        double radius = config.getAttackRadius();
        double damage = config.getDashDamage();
        int slownessDurationTicks = config.getSlownessDurationTicks();
        double knockbackStrength = config.getKnockbackStrength();

        for (Player player : state.horse.getWorld().getPlayers()) {
            if (!player.getScoreboardTags().contains("playingPVE")) {
                continue;
            }

            double distance = player.getLocation().distance(state.horse.getLocation());
            if (distance > radius) {
                continue;
            }

            // Apply damage
            player.damage(damage);

            // Apply knockback perpendicular to dash direction
            Vector dashDir = state.telegraphVector.normalize();
            Vector perpendicular = new Vector(-dashDir.getZ(), 0, dashDir.getX()).normalize();
            Vector knockback = perpendicular.multiply(knockbackStrength).add(new Vector(0, 0.3, 0));
            player.setVelocity(player.getVelocity().add(knockback));

            // Apply Slowness II
            player.addPotionEffect(
                new PotionEffect(PotionEffectType.SLOWNESS, slownessDurationTicks, 1, false, false)
            );
        }
    }

    /**
     * Spawn particles around horse during dash.
     */
    private void spawnDashParticles(ZombieHorse horse) {
        double radius = config.getAttackRadius();
        org.bukkit.Location loc = horse.getLocation();
        Vector vel = horse.getVelocity();

        // Circular particle burst
        for (int i = 0; i < 12; i++) {
            double angle = (Math.PI * 2 * i) / 12;
            double x = loc.getX() + Math.cos(angle) * radius;
            double z = loc.getZ() + Math.sin(angle) * radius;

            horse.getWorld().spawnParticle(
                org.bukkit.Particle.CRIT,
                x,
                loc.getY() + 0.5,
                z,
                3,
                0.2,
                0.2,
                0.2
            );
        }

        // Trailing particles behind the horse
        if (vel.length() > 0.1) {
            Vector trailDir = vel.normalize().multiply(-0.5);
            Vector trailPos = loc.clone().add(trailDir).toVector();

            for (int i = 0; i < 6; i++) {
                double offsetAngle = Math.random() * Math.PI * 2;
                double offsetDist = Math.random() * 0.3;
                double x = trailPos.getX() + Math.cos(offsetAngle) * offsetDist;
                double z = trailPos.getZ() + Math.sin(offsetAngle) * offsetDist;

                horse.getWorld().spawnParticle(
                    org.bukkit.Particle.CRIT,
                    x,
                    trailPos.getY() + 0.5,
                    z,
                    2,
                    0.1,
                    0.1,
                    0.1
                );
            }
        }
    }

    /**
     * Spawn flashy collision particles.
     */
    private void spawnCollisionParticles(ZombieHorse horse) {
        org.bukkit.Location loc = horse.getLocation();
        org.bukkit.World world = horse.getWorld();

        // Large explosion burst with CRIT
        for (int i = 0; i < 40; i++) {
            double angle = Math.random() * Math.PI * 2;
            double distance = Math.random() * 2.5;
            double x = loc.getX() + Math.cos(angle) * distance;
            double z = loc.getZ() + Math.sin(angle) * distance;
            double y = loc.getY() + (Math.random() * 2.0);

            world.spawnParticle(
                org.bukkit.Particle.CRIT,
                x,
                y,
                z,
                2,
                Math.random() * 0.3,
                Math.random() * 0.3,
                Math.random() * 0.3
            );
        }
    }

    /**
     * Find the nearest playingPVE player.
     */
    private Player findNearestPlayingPVEPlayer(ZombieHorse horse) {
        double nearestDistance = Double.MAX_VALUE;
        Player nearest = null;

        for (Player player : horse.getWorld().getPlayers()) {
            if (!player.getScoreboardTags().contains("playingPVE")) {
                continue;
            }

            double distance = player.getLocation().distance(horse.getLocation());
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = player;
            }
        }

        return nearest;
    }

    /**
     * Update the boss bar for the current phase.
     */
    private void updateBossBar(BossState state, String phase) {
        if (!config.isBossBarEnabled()) {
            return;
        }

        // Get configuration values for this phase
        String phaseText = config.getBossBarPhaseText(phase);
        double phaseDuration = getPhaseMaxDuration(phase);

        // Create or update bossbar
        if (state.bossBar == null) {
            org.bukkit.boss.BarFlag[] flags = config.isBossBarCreateFog()
                ? new org.bukkit.boss.BarFlag[] { org.bukkit.boss.BarFlag.CREATE_FOG }
                : new org.bukkit.boss.BarFlag[] { };
            state.bossBar = Bukkit.createBossBar(
                phaseText,
                config.getBossBarColor(),
                config.getBossBarStyle(),
                flags
            );
        } else {
            state.bossBar.setTitle(phaseText);
        }

        // Calculate progress based on elapsed time in phase
        long elapsedMs = System.currentTimeMillis() - state.phaseStartTime;
        double phaseProgressMs = phaseDuration * 50.0; // Convert ticks to ms (1 tick = 50ms)
        double progress = Math.min(1.0, Math.max(0.0, 1.0 - (elapsedMs / phaseProgressMs)));
        state.bossBar.setProgress(progress);

        // Add nearby players to bossbar
        for (Player player : state.horse.getWorld().getPlayers()) {
            if (!player.getScoreboardTags().contains("playingPVE")) {
                continue;
            }

            double distance = player.getLocation().distance(state.horse.getLocation());
            if (distance < 100) { // 100-block visibility range
                if (!state.bossBar.getPlayers().contains(player)) {
                    state.bossBar.addPlayer(player);
                }
            }
        }
    }

    /**
     * Get the max duration of a phase in ticks.
     */
    private double getPhaseMaxDuration(String phase) {
        switch (phase) {
            case "telegraph":
                return config.getTelegraphDurationTicks();
            case "dash":
                // Use a reasonable estimate: at least 1 second, but could be longer if max distance requires it
                double estimatedTicks = (config.getMaxDashDistance() / config.getDashSpeed()) * 20.0;
                return Math.max(20.0, Math.min(estimatedTicks, 100.0)); // Between 1-5 seconds
            case "stun":
                return config.getStunDurationTicks();
            case "cooldown":
                return config.getAttackCooldownTicks();
            default:
                return 100;
        }
    }
}
