package com.defspacemine.snapshotpve;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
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

    static final double HORSE_RESISTANCE_DAMAGE_MULTIPLIER = 5.0;

    private final SnapshotPvePlugin plugin;
    private final Map<UUID, BossState> activeBosses = new HashMap<>();
    private final PveLevelOneHorsebackConfig config;
    private boolean ignoreNextDismountEvent = false;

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
        UUID lastTargetPlayerUUID;
        Vector chargingDirection; // Direction to shoot during trample
        Vector trampleStartPos; // Position when trample starts
        Vector lastTramplePos; // Last position during trample (for detecting if moved)
        String currentPhase = "cooldown"; // charging, trample, stunned, recovering, cooldown
        String lastBossBarPhase = null; // Track which phase the bossbar is for
        long phaseStartTime;
        boolean hitPlayerThisTrample = false; // Did trample hit a player?
        Set<UUID> playersHitThisTrample = new HashSet<>(); // Track players already damaged this trample
        int ticksWithoutMovement = 0; // Count ticks where horse hasn't moved far
        boolean chargingBellPlayed = false; // Track if charging bell sound was played
        BukkitTask mainTask;
        BossBar bossBar;

        BossState(UUID bossUUID, UUID horseUUID, LivingEntity boss, ZombieHorse horse) {
            this.bossUUID = bossUUID;
            this.horseUUID = horseUUID;
            this.boss = boss;
            this.horse = horse;
            this.lastAttackTime = System.currentTimeMillis();
            this.phaseStartTime = System.currentTimeMillis();
            this.chargingDirection = new Vector(1, 0, 0);
        }

        boolean isValid() {
            return boss != null && boss.isValid() && horse != null && horse.isValid();
        }
    }

    /**
     * Check if an entity is a valid mounted Keyholder boss on spawn.
     * DISABLED: Use onEntityMount instead to avoid duplicate detection.
     */
    /*
    @EventHandler
    public void onEntitySpawn(org.bukkit.event.entity.CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof ZombieHorse horse)) {
            return;
        }

        // Check if horse has a passenger that is the Keyholder
        checkAndActivateBossIfMounted(horse);
    }
    */

    /**
     * Check when entity mounts (for summoned entities that bypass CreatureSpawnEvent).
     */
    @EventHandler
    public void onEntityMount(org.bukkit.event.entity.EntityMountEvent event) {
        if (!(event.getMount() instanceof ZombieHorse horse)) {
            return;
        }

        // Check if horse already has an active boss
        if (activeBosses.values().stream().anyMatch(state -> state.horseUUID.equals(horse.getUniqueId()))) {
            return;
        }

        // Check immediately
        boolean found = checkAndActivateBossIfMounted(horse);
        
        // If not found immediately, try again on next tick (passenger list might not be updated yet)
        if (!found) {
            Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, () -> {
                if (!activeBosses.values().stream().anyMatch(state -> state.horseUUID.equals(horse.getUniqueId()))) {
                    checkAndActivateBossIfMounted(horse);
                }
            }, 1L);
        }
    }

    /**
     * Check if a horse has a valid mounted Keyholder and activate the phase.
     */
    private boolean checkAndActivateBossIfMounted(ZombieHorse horse) {
        // Check if horse already has an active boss state
        UUID horseUUID = horse.getUniqueId();
        if (activeBosses.values().stream().anyMatch(state -> state.horseUUID.equals(horseUUID))) {
            plugin.getLogger().info("DEBUG: Horse already has active boss, skipping");
            return true;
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
            UUID bossUUID = boss.getUniqueId();
            
            // Double-check we haven't already activated this exact boss
            if (activeBosses.containsKey(bossUUID)) {
                plugin.getLogger().info("DEBUG: This boss UUID already registered, skipping");
                return true;
            }
            
            BossState state = new BossState(bossUUID, horseUUID, boss, horse);
            activeBosses.put(bossUUID, state);
            startMainTask(state);
            plugin.getLogger().info("BOSS ACTIVATED: Keyholder detected on horse. Total active bosses: " + activeBosses.size());
            return true;
        }
        
        return false;
    }

    /**
     * Clean up boss state when the boss dies.
     */
    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        Entity entity = event.getEntity();
        
        // Check if a boss entity died
        BossState state = activeBosses.remove(entity.getUniqueId());
        if (state != null) {
            if (state.mainTask != null) {
                state.mainTask.cancel();
            }
            if (state.bossBar != null) {
                state.bossBar.removeAll();
            }
            return;
        }
        
        // Check if a horse died - clean up the boss that was riding it
        if (entity instanceof ZombieHorse) {
            activeBosses.entrySet().removeIf(entry -> {
                BossState s = entry.getValue();
                if (s.horse.getUniqueId().equals(entity.getUniqueId())) {
                    if (s.mainTask != null) {
                        s.mainTask.cancel();
                    }
                    if (s.bossBar != null) {
                        s.bossBar.removeAll();
                    }
                    return true;
                }
                return false;
            });
        }
    }

    /**
     * Clean up boss state when dismounted or removed.
     */
    @EventHandler
    public void onEntityDismount(EntityDismountEvent event) {
        // Ignore temporary dismounts during trample velocity application
        if (ignoreNextDismountEvent) {
            ignoreNextDismountEvent = false;
            return;
        }
        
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
        Player deadPlayer = event.getEntity();
        
        // Remove only the dead player from all bossbars
        for (BossState state : activeBosses.values()) {
            if (state.bossBar != null && state.bossBar.getPlayers().contains(deadPlayer)) {
                state.bossBar.removePlayer(deadPlayer);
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
        int configCooldown = config.getAttackCooldownTicks() * 50; // Convert ticks to ms

        switch (state.currentPhase) {
            case "cooldown":
                // Check if cooldown is over, start charging
                if (timeSinceLastAttack >= configCooldown) {
                    startCharging(state);
                } else if (timeSinceLastAttack >= configCooldown - 500) { // 10 ticks = 500ms before charge
                    // Play bell sound about 10 ticks before charging starts
                    if (!state.chargingBellPlayed) {
                        playChargingBellSound(state);
                        state.chargingBellPlayed = true;
                    }
                }
                break;

            case "charging":
                // Show particle line and wait for charge time
                tickCharging(state);
                break;

            case "trample":
                // Horse is shooting forward
                tickTramp(state);
                break;

            case "stunned":
                // Horse is stunned after missing
                tickStunned(state);
                break;

            case "recovering":
                // After attack, transition back to cooldown
                state.currentPhase = "cooldown";
                state.lastAttackTime = System.currentTimeMillis();
                break;
        }

        // Update bossbar every tick
        updateBossBar(state, state.currentPhase);
    }

    /**
     * Start the dash phase directly (no telegraph).
     */
    /**
     * Start charging phase - display particle line to target.
     */
    private void startCharging(BossState state) {
        state.currentPhase = "charging";
        state.phaseStartTime = System.currentTimeMillis();
        state.chargingBellPlayed = false; // Reset for next cooldown cycle
        
        // Find nearest playingPVE player
        Player targetPlayer = findNearestPlayingPVEPlayer(state.horse);
        if (targetPlayer != null) {
            state.lastTargetPlayerUUID = targetPlayer.getUniqueId();
            Vector horseEye = state.horse.getLocation().toVector().add(new Vector(0, 1, 0));
            Vector playerEye = targetPlayer.getLocation().toVector().add(new Vector(0, 1.6, 0));
            state.chargingDirection = playerEye.subtract(horseEye).normalize();
            plugin.getLogger().info("CHARGING START: Target player found, direction = " + state.chargingDirection);
        } else {
            // No player found, default direction
            state.chargingDirection = new Vector(1, 0, 0);
            plugin.getLogger().info("CHARGING START: No player found, using default direction");
        }
        
        // Play charging phase sound
        playPhaseSound(state, "charging");
    }

    /**
     * Handle charging phase - display particle line.
     */
    private void tickCharging(BossState state) {
        int chargingDurationTicks = config.getTelegraphDurationTicks();
        long elapsedMs = System.currentTimeMillis() - state.phaseStartTime;
        long chargingMs = chargingDurationTicks * 50L;

        // Spawn particle line from horse to distant point
        Vector lineStart = state.horse.getLocation().toVector().add(new Vector(0, 1, 0));
        for (double dist = 0.5; dist <= 15.0; dist += 0.5) {
            Vector particlePos = lineStart.clone().add(state.chargingDirection.clone().multiply(dist));
            state.horse.getWorld().spawnParticle(
                org.bukkit.Particle.END_ROD,
                particlePos.getX(),
                particlePos.getY(),
                particlePos.getZ(),
                0,
                0, 0, 0
            );
        }

        // Check if charging phase is done
        if (elapsedMs >= chargingMs) {
            startTrample(state);
        }
    }

    /**
     * Start trample phase - shoot forward.
     */
    private void startTrample(BossState state) {
        state.currentPhase = "trample";
        state.phaseStartTime = System.currentTimeMillis();
        state.trampleStartPos = state.horse.getLocation().toVector();
        state.lastTramplePos = null;
        state.ticksWithoutMovement = 0;
        state.hitPlayerThisTrample = false;
        state.playersHitThisTrample.clear();

        plugin.getLogger().info("TRAMPLE START: Charging direction = " + state.chargingDirection);

        // Temporarily remove the boss so velocity applies properly
        ignoreNextDismountEvent = true;
        state.horse.removePassenger(state.boss);
        
        // Apply horizontal velocity in charging direction with minimal upward motion
        Vector direction = state.chargingDirection.clone().normalize();
        double speed = config.getDashSpeed();
        Vector velocity = new Vector(
            direction.getX() * speed,
            -0.2,
            direction.getZ() * speed
        );
        state.horse.setVelocity(velocity);
        
        plugin.getLogger().info("TRAMPLE VELOCITY SET: " + velocity);
        
        // Remount the boss
        state.horse.addPassenger(state.boss);
        
        // Play trample phase sound
        playPhaseSound(state, "trample");
    }

    /**
     * Handle trample phase - check for player hits and velocity drops (wall hits).
     */
    private void tickTramp(BossState state) {
        // Keep applying velocity to maintain forward momentum
        Vector direction = state.chargingDirection.clone().normalize();
        double speed = config.getDashSpeed();
        Vector velocity = new Vector(
            direction.getX() * speed,
            -0.2,
            direction.getZ() * speed
        );
        
        state.horse.setVelocity(velocity);

        // Check for player hits
        double hitRadius = config.getAttackRadius();
        for (Player player : state.horse.getWorld().getPlayers()) {
            if (!player.getScoreboardTags().contains("playingPVE")) {
                continue;
            }
            double distance = player.getLocation().distance(state.horse.getLocation());
            if (distance < hitRadius) {
                // Only damage each player once per trample
                if (!state.playersHitThisTrample.contains(player.getUniqueId())) {
                    state.playersHitThisTrample.add(player.getUniqueId());
                    state.hitPlayerThisTrample = true;
                    applyTrampleDamageToPlayer(player, state);
                }
            }
        }

        // Check if horse has moved this tick
        Vector currentPos = state.horse.getLocation().toVector();
        if (state.lastTramplePos == null) {
            state.lastTramplePos = currentPos.clone();
            state.ticksWithoutMovement = 0;
        } else {
            double distMoved = currentPos.distance(state.lastTramplePos);
            if (distMoved < 0.05) {
                // Horse barely moved this tick, increment counter
                state.ticksWithoutMovement++;
            } else {
                // Horse moved, reset counter
                state.ticksWithoutMovement = 0;
            }
            state.lastTramplePos = currentPos.clone();
        }
        
        long elapsedMs = System.currentTimeMillis() - state.phaseStartTime;
        
        // Log every 5 ticks for debugging
        if (elapsedMs % 250 < 50) {
            plugin.getLogger().info("TRAMPLE: ticksWithoutMovement=" + state.ticksWithoutMovement + ", hitPlayer=" + state.hitPlayerThisTrample + ", elapsed=" + elapsedMs + "ms");
        }
        
        // If horse hasn't moved for 3+ ticks, it hit a wall
        if (state.ticksWithoutMovement >= 3 && elapsedMs > 100) {
            plugin.getLogger().info("TRAMPLE END: No movement for " + state.ticksWithoutMovement + " ticks, hitPlayer=" + state.hitPlayerThisTrample);
            endTrample(state);
        }
    }

    /**
     * End trample and transition to next phase.
     */
    private void endTrample(BossState state) {
        state.horse.setVelocity(new Vector(0, 0, 0));
        state.boss.setVelocity(new Vector(0, 0, 0));
        state.horse.setAI(true);
        state.boss.setAI(true);

        if (state.hitPlayerThisTrample) {
            // Hit a player - go straight to recovering
            state.currentPhase = "recovering";
            state.lastAttackTime = System.currentTimeMillis();
            state.phaseStartTime = System.currentTimeMillis();
            playPhaseSound(state, "recovering");
        } else {
            // Missed - go to stunned first
            startStunned(state);
        }
    }

    /**
     * Apply damage and slowness to player hit by trample.
     * Damage scales with difficulty tags (difficulty0-4).
     */
    private void applyTrampleDamageToPlayer(Player player, BossState state) {
        // Base damage: 2, scales to 8 at difficulty4
        double baseDamage = 2.0;
        
        // Scale damage based on difficulty tag
        double damageMultiplier = 1.0;
        for (int i = 0; i <= 4; i++) {
            if (player.getScoreboardTags().contains("difficulty" + i)) {
                damageMultiplier = 1.0 + (i * 0.75); // difficulty0 = 2.0, difficulty4 = 8.0
                break;
            }
        }
        
        double damage = baseDamage * damageMultiplier;
        
        // Cap damage at half of player's max health to prevent one-shot
        double maxHealth = player.getMaxHealth();
        double cappedDamage = Math.min(damage, maxHealth * 0.5);
        
        player.damage(cappedDamage, state.horse);
        
        int slownessDurationTicks = 160; // 8 seconds
        player.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, slownessDurationTicks, 1, false, false)
        );
        
        // Play hit sound at horse location so it's audible to all nearby players
        playHitSound(state.horse.getLocation());
        
        // Spawn block particles around player
        spawnHitParticles(player.getLocation());
    }

    /**
     * Start stunned phase after missing.
     */
    private void startStunned(BossState state) {
        state.currentPhase = "stunned";
        state.phaseStartTime = System.currentTimeMillis();

        applyStunDamage(state.horse);
        if (state.horse.isDead() || !state.horse.isValid()) {
            return;
        }

        // Apply slowness to horse and boss
        int slownessDurationTicks = 160; // 8 seconds
        state.horse.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, slownessDurationTicks, 1, false, false)
        );
        state.horse.setGlowing(true);
        state.boss.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, slownessDurationTicks, 1, false, false)
        );
        state.boss.setGlowing(true);

        // Schedule removal of visual effects
        Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, () -> {
            if (state.isValid()) {
                state.horse.setGlowing(false);
                state.boss.setGlowing(false);
            }
        }, slownessDurationTicks);
        
        // Play stunned phase sound
        playPhaseSound(state, "stunned");
    }

    static void applyStunDamage(ZombieHorse horse) {
        // A fixed health penalty bypasses resistance and recent-hit immunity.
        double remainingHealth = horse.getHealth() - horse.getMaxHealth() * 0.15;
        horse.setHealth(Math.max(0.0, remainingHealth));
    }

    /**
     * Handle stunned phase - wait for duration then go to recovering.
     */
    private void tickStunned(BossState state) {
        int stunDurationTicks = 160; // 8 seconds
        long elapsedMs = System.currentTimeMillis() - state.phaseStartTime;
        long stunMs = stunDurationTicks * 50L;

        if (elapsedMs >= stunMs) {
            // Stun is over, go to recovering
            state.currentPhase = "recovering";
            state.lastAttackTime = System.currentTimeMillis();
            state.phaseStartTime = System.currentTimeMillis();
            playPhaseSound(state, "recovering");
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

        // Check if the horse still exists and is alive
        if (state.horse == null || state.horse.isDead()) {
            if (state.bossBar != null) {
                state.bossBar.removeAll();
            }
            return;
        }

        // Create bossbar only once
        if (state.bossBar == null) {
            String phaseText = config.getBossBarPhaseText(phase);
            org.bukkit.boss.BarFlag[] flags = config.isBossBarCreateFog()
                ? new org.bukkit.boss.BarFlag[] { org.bukkit.boss.BarFlag.CREATE_FOG }
                : new org.bukkit.boss.BarFlag[] { };
            state.bossBar = Bukkit.createBossBar(
                phaseText,
                config.getBossBarColor(),
                config.getBossBarStyle(),
                flags
            );
            state.lastBossBarPhase = phase;
        }

        // Update title if phase changed
        if (!phase.equals(state.lastBossBarPhase)) {
            state.lastBossBarPhase = phase;
            String phaseText = config.getBossBarPhaseText(phase);
            state.bossBar.setTitle(phaseText);
        }

        // Calculate progress based on elapsed time in phase
        long elapsedMs = System.currentTimeMillis() - state.phaseStartTime;
        double phaseDuration = getPhaseMaxDuration(phase);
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
            case "charging":
                return config.getTelegraphDurationTicks();
            case "trample":
                // Use a reasonable estimate: at least 1 second, but could be longer if max distance requires it
                double estimatedTicks = (config.getMaxDashDistance() / config.getDashSpeed()) * 20.0;
                return Math.max(20.0, Math.min(estimatedTicks, 100.0)); // Between 1-5 seconds
            case "stunned":
                return config.getStunDurationTicks();
            case "recovering":
                return config.getAttackCooldownTicks();
            case "cooldown":
                return config.getAttackCooldownTicks();
            default:
                return 100;
        }
    }

    /**
     * Play the sound for a phase transition.
     */
    private void playPhaseSound(BossState state, String phase) {
        String soundName = config.getPhaseSound(phase);
        if (soundName == null || soundName.isEmpty()) {
            return;
        }

        try {
            Sound sound = Sound.valueOf(soundName);
            Location soundLocation = state.horse.getLocation();
            
            // Play sound only to players with playingPVE tag
            for (Player player : state.horse.getWorld().getPlayers()) {
                if (player.getScoreboardTags().contains("playingPVE")) {
                    player.playSound(soundLocation, sound, 1.0f, 1.0f);
                }
            }
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown sound: " + soundName);
        }
    }

    /**
     * Play the hit sound at a location.
     */
    private void playHitSound(Location location) {
        String soundName = config.getHitSound();
        if (soundName == null || soundName.isEmpty()) {
            return;
        }

        try {
            Sound sound = Sound.valueOf(soundName);
            World world = location.getWorld();
            if (world == null) {
                return;
            }
            
            // Play sound only to players with playingPVE tag
            for (Player player : world.getPlayers()) {
                if (player.getScoreboardTags().contains("playingPVE")) {
                    player.playSound(location, sound, 1.0f, 1.0f);
                }
            }
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown hit sound: " + soundName);
        }
    }

    /**
     * Play the charging bell sound to warn players about incoming charge.
     */
    private void playChargingBellSound(BossState state) {
        try {
            Sound sound = Sound.valueOf("BLOCK_BELL_RESONATE");
            Location soundLocation = state.horse.getLocation();
            
            // Play sound only to players with playingPVE tag
            for (Player player : state.horse.getWorld().getPlayers()) {
                if (player.getScoreboardTags().contains("playingPVE")) {
                    player.playSound(soundLocation, sound, 1.0f, 1.0f);
                }
            }
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown charging bell sound");
        }
    }

    /**
     * Spawn block particles at a location by detecting nearby blocks.
     */
    private void spawnHitParticles(Location location) {
        int particleCount = config.getHitParticleCount();
        if (particleCount <= 0) {
            return;
        }

        World world = location.getWorld();
        if (world == null) {
            return;
        }

        // Get nearby blocks (3x3x3 cube around the player)
        java.util.Set<Material> nearbyBlockMaterials = new java.util.HashSet<>();
        int range = 1;
        for (int x = -range; x <= range; x++) {
            for (int y = -range; y <= range; y++) {
                for (int z = -range; z <= range; z++) {
                    Block block = location.clone().add(x, y, z).getBlock();
                    if (!block.getType().equals(Material.AIR)
                        && !block.getType().equals(Material.CAVE_AIR)
                        && !block.getType().equals(Material.VOID_AIR)) {
                        nearbyBlockMaterials.add(block.getType());
                    }
                }
            }
        }

        // If no nearby blocks found, use stone as fallback
        if (nearbyBlockMaterials.isEmpty()) {
            nearbyBlockMaterials.add(Material.STONE);
        }

        // Spawn particles for each nearby block material
        for (Material material : nearbyBlockMaterials) {
            if (material.isBlock()) {
                for (int i = 0; i < particleCount / Math.max(1, nearbyBlockMaterials.size()); i++) {
                    // Random offset for particle spread
                    double offsetX = (Math.random() - 0.5) * 2;
                    double offsetY = Math.random();
                    double offsetZ = (Math.random() - 0.5) * 2;

                    Location particleLocation = location.clone().add(offsetX, offsetY, offsetZ);
                    world.spawnParticle(
                        Particle.BLOCK,
                        particleLocation,
                        1,
                        0,
                        0,
                        0,
                        0.1,
                        material.createBlockData()
                    );
                }
            }
        }
    }
}
