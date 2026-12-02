package com.defspacemine.snapshotpve;

import com.defspacemine.snapshotpvp.SnapshotPvpPlugin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

final class PveBossBars implements CommandExecutor, Listener {
    private static final String STANDARD_USAGE =
        "Usage: /pvestandardbossbar [add] <bar-color> <bar-style> <text-color> "
            + "<text-style|NONE> [world=<world>] <title...> OR "
            + "/pvestandardbossbar [add] health <selector> <show|hide> <bar-color> <bar-style> "
            + "<text-color> <text-style|NONE> [world=<world>] [title...]";
    private static final String TIMER_USAGE =
        "Usage: /pvetimerbossbar [add] <ticks> <up|down> <bar-color> <bar-style> "
            + "<text-color> <text-style|NONE> [world=<world>] <title...>";

    private final Plugin plugin;
    private final Predicate<Entity> isHunter;
    private final ToDoubleFunction<LivingEntity> maximumHealth;
    private final Map<World, List<BarSession>> hunterBars = new LinkedHashMap<>();
    private final Map<World, List<TimerBar>> timerBars = new LinkedHashMap<>();
    private final Map<Object, LevelTimer> levelTimers = new LinkedHashMap<>();
    private BukkitTask ticker;

    PveBossBars(Plugin plugin) {
        this(plugin, entity -> {
            var team = SnapshotPvpPlugin.getTeamG(entity);
            return team != null && team.getName().equals("hunter");
        });
    }

    PveBossBars(Plugin plugin, Predicate<Entity> isHunter) {
        this(plugin, isHunter, PveBossBars::maximumHealth);
    }

    PveBossBars(
        Plugin plugin, Predicate<Entity> isHunter, ToDoubleFunction<LivingEntity> maximumHealth
    ) {
        this.plugin = plugin;
        this.isHunter = isHunter;
        this.maximumHealth = maximumHealth;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("snapshotpve.bossbar")) {
            sender.sendMessage("You do not have permission to create PVE boss bars.");
            return true;
        }
        boolean timer = command.getName().equalsIgnoreCase("pvetimerbossbar");
        boolean add = args.length > 0 && args[0].equalsIgnoreCase("add");
        int commandOffset = add ? 1 : 0;
        boolean health = !timer && args.length > commandOffset
            && args[commandOffset].equalsIgnoreCase("health");
        if (health) {
            startHealthBar(sender, args, commandOffset, add);
            return true;
        }
        int settingsOffset = commandOffset + (timer ? 2 : 0);
        if (args.length < settingsOffset + 5) {
            sender.sendMessage(timer ? TIMER_USAGE : STANDARD_USAGE);
            return true;
        }

        try {
            long duration = timer ? parseDuration(args[commandOffset]) : 0;
            boolean countUp = timer && parseDirection(args[commandOffset + 1]);
            Settings settings = parseSettings(args, settingsOffset);
            World world = resolveWorld(sender, settings.worldName());
            if (timer) {
                BossBar bar = createBar(settings);
                TimerBar session = new TimerBar(bar, settings.title(), duration, countUp);
                startBar(timerBars, world, session, add);
                session.syncPlayers(world.getPlayers());
            } else {
                Set<UUID> hunters = findHunters(world, isHunter);
                if (hunters.isEmpty()) {
                    sender.sendMessage("There are no living hunters in the selected world.");
                    return true;
                }
                BossBar bar = createBar(settings);
                HunterBar session = new HunterBar(bar, settings.title(), hunters);
                startBar(hunterBars, world, session, add);
                session.syncPlayers(world.getPlayers());
            }
            ensureTicker();
        } catch (IllegalArgumentException exception) {
            sender.sendMessage("PVE boss bar error: " + exception.getMessage());
        }
        return true;
    }

    private void startHealthBar(CommandSender sender, String[] args, int offset, boolean add) {
        if (args.length < offset + 7) {
            sender.sendMessage(STANDARD_USAGE);
            return;
        }
        try {
            String selector = args[offset + 1];
            boolean showHealth = switch (args[offset + 2].toLowerCase(Locale.ROOT)) {
                case "show" -> true;
                case "hide" -> false;
                default -> throw new IllegalArgumentException("Health visibility must be show or hide.");
            };
            Settings settings = parseSettings(args, offset + 3, "Health");
            World world = resolveWorld(sender, settings.worldName());
            Supplier<HealthTotals> select = () -> healthTotals(
                plugin.getServer().selectEntities(sender, selector), world, maximumHealth
            );
            HealthTotals initial = select.get();
            if (initial.maximum() <= 0 || initial.health() <= 0) {
                sender.sendMessage("There are no living entities with health in the selected world.");
                return;
            }
            BossBar bar = createBar(settings);
            HealthBar session = new HealthBar(bar, settings.title(), showHealth, select, initial, message -> {
                plugin.getLogger().warning("PVE health boss bar stopped: " + message);
                sender.sendMessage("PVE health boss bar stopped: " + message);
            });
            startBar(hunterBars, world, session, add);
            session.syncPlayers(world.getPlayers());
            ensureTicker();
        } catch (IllegalArgumentException exception) {
            sender.sendMessage("PVE boss bar error: " + exception.getMessage());
        }
    }

    private BossBar createBar(Settings settings) {
        BossBar bar = plugin.getServer().createBossBar(
            settings.title(), settings.color(), settings.style()
        );
        bar.setVisible(true);
        return bar;
    }

    static long parseDuration(String input) {
        try {
            long ticks = Long.parseLong(input);
            if (ticks >= 1 && ticks <= Integer.MAX_VALUE) {
                return ticks;
            }
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Duration must be a whole number of ticks.", exception);
        }
        throw new IllegalArgumentException("Duration must be from 1 to 2147483647 ticks.");
    }

    static boolean parseDirection(String input) {
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "up" -> true;
            case "down" -> false;
            default -> throw new IllegalArgumentException("Direction must be up or down.");
        };
    }

    static Settings parseSettings(String[] args, int offset) {
        return parseSettings(args, offset, null);
    }

    static Settings parseSettings(String[] args, int offset, String defaultTitle) {
        BarColor color;
        BarStyle style;
        ChatColor textColor;
        ChatColor textStyle = null;
        try {
            color = BarColor.valueOf(args[offset].toUpperCase(Locale.ROOT));
            style = BarStyle.valueOf(args[offset + 1].toUpperCase(Locale.ROOT));
            textColor = ChatColor.valueOf(args[offset + 2].toUpperCase(Locale.ROOT));
            if (!args[offset + 3].equalsIgnoreCase("none")) {
                String styleName = args[offset + 3].toUpperCase(Locale.ROOT);
                textStyle = switch (styleName) {
                    case "UNDERLINED" -> ChatColor.UNDERLINE;
                    case "OBFUSCATED" -> ChatColor.MAGIC;
                    default -> ChatColor.valueOf(styleName);
                };
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid bar color, bar style, text color, or text style.", exception);
        }
        if (!textColor.isColor() || (textStyle != null && !textStyle.isFormat())) {
            throw new IllegalArgumentException("Choose a text color and a text style or NONE.");
        }
        int titleIndex = offset + 4;
        String worldName = null;
        if (titleIndex < args.length && args[titleIndex].regionMatches(true, 0, "world=", 0, 6)) {
            worldName = args[titleIndex].substring(6);
            if (worldName.isBlank()) {
                throw new IllegalArgumentException("Provide a world name after world=.");
            }
            titleIndex++;
        }
        if (titleIndex >= args.length) {
            if (defaultTitle == null) {
                throw new IllegalArgumentException("Provide a boss bar title.");
            }
            return new Settings(
                color, style, textColor.toString() + (textStyle == null ? "" : textStyle) + defaultTitle,
                worldName
            );
        }
        String title = String.join(" ", Arrays.copyOfRange(args, titleIndex, args.length)).trim();
        if (title.isEmpty()) {
            throw new IllegalArgumentException("Provide a boss bar title.");
        }
        return new Settings(
            color, style, textColor.toString() + (textStyle == null ? "" : textStyle) + title,
            worldName
        );
    }

    World resolveWorld(CommandSender sender, String worldName) {
        World world;
        if (worldName != null) {
            world = plugin.getServer().getWorld(worldName);
            if (world == null) {
                throw new IllegalArgumentException("That world is not loaded.");
            }
        } else {
            Location origin = PvePrologue.getSenderLocation(sender);
            if (origin == null || origin.getWorld() == null) {
                throw new IllegalArgumentException("Specify world=<world> without a sender location.");
            }
            world = origin.getWorld();
        }
        return world;
    }

    static Set<UUID> findHunters(World world, Predicate<Entity> isHunter) {
        Set<UUID> hunters = new HashSet<>();
        for (Entity entity : world.getEntities()) {
            if (
                entity instanceof LivingEntity living &&
                !living.isDead() &&
                entity.getType() != EntityType.CREAKING &&
                isHunter.test(entity)
            ) {
                hunters.add(entity.getUniqueId());
            }
        }
        return hunters;
    }

    static HealthTotals healthTotals(
        List<Entity> selected, World world, ToDoubleFunction<LivingEntity> maximumHealth
    ) {
        double health = 0;
        double maximum = 0;
        for (Entity entity : selected) {
            if (!(entity instanceof LivingEntity living) || living.isDead() || !world.equals(entity.getWorld())) {
                continue;
            }
            health += living.getHealth();
            maximum += maximumHealth.applyAsDouble(living);
        }
        return new HealthTotals(health, maximum);
    }

    private static double maximumHealth(LivingEntity living) {
        AttributeInstance attribute = living.getAttribute(Attribute.MAX_HEALTH);
        if (attribute == null) {
            throw new IllegalArgumentException("A selected living entity has no maximum health attribute.");
        }
        return attribute.getValue();
    }

    static <K, T extends BarSession> void startBar(
        Map<K, List<T>> sessions,
        K world,
        T session,
        boolean add
    ) {
        List<T> active = sessions.computeIfAbsent(world, ignored -> new ArrayList<>());
        if (!add) {
            active.forEach(BarSession::close);
            active.clear();
        }
        active.add(session);
    }

    private void ensureTicker() {
        if (ticker == null) {
            ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    void startLevelTimer(Object lobby, Supplier<List<Player>> players) {
        stopLevelTimer(lobby);
        BossBar bar = createBar(new Settings(
            BarColor.YELLOW, BarStyle.SOLID, ChatColor.GREEN + "Time", null
        ));
        LevelTimer timer = new LevelTimer(bar, players);
        levelTimers.put(lobby, timer);
        syncLevelTimer(timer);
        ensureTicker();
    }

    void stopLevelTimer(Object lobby) {
        LevelTimer timer = levelTimers.remove(lobby);
        if (timer != null) {
            timer.close();
        }
        stopTickerIfIdle();
    }

    private void syncLevelTimer(LevelTimer timer) {
        for (Player player : timer.syncPlayers(timer.players.get())) {
            moveBelowTimer(hunterBars, player);
            moveBelowTimer(timerBars, player);
        }
    }

    private static <T extends BarSession> void moveBelowTimer(
        Map<World, List<T>> sessions, Player player
    ) {
        for (List<T> active : sessions.values()) {
            for (T session : active) {
                if (session.bar.getPlayers().contains(player)) {
                    session.bar.removePlayer(player);
                    session.bar.addPlayer(player);
                }
            }
        }
    }

    void tick() {
        tickSessions(hunterBars);
        tickSessions(timerBars);
        for (LevelTimer timer : levelTimers.values()) {
            syncLevelTimer(timer);
            timer.tick();
        }
        stopTickerIfIdle();
    }

    private static <T extends BarSession> void tickSessions(
        Map<World, List<T>> sessions
    ) {
        Iterator<Map.Entry<World, List<T>>> iterator = sessions.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<World, List<T>> entry = iterator.next();
            List<Player> players = entry.getKey().getPlayers();
            Iterator<T> active = entry.getValue().iterator();
            while (active.hasNext()) {
                T session = active.next();
                session.syncPlayers(players);
                session.tick();
                if (session.closed()) {
                    active.remove();
                }
            }
            if (entry.getValue().isEmpty()) {
                iterator.remove();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        UUID entityId = event.getEntity().getUniqueId();
        Iterator<List<BarSession>> iterator = hunterBars.values().iterator();
        while (iterator.hasNext()) {
            List<BarSession> sessions = iterator.next();
            Iterator<BarSession> active = sessions.iterator();
            while (active.hasNext()) {
                BarSession session = active.next();
                if (session instanceof HunterBar hunter) {
                    hunter.onDeath(entityId);
                }
                if (session.closed()) {
                    active.remove();
                }
            }
            if (sessions.isEmpty()) {
                iterator.remove();
            }
        }
        stopTickerIfIdle();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        stopCommandBars(event.getWorld()::equals);
    }

    void stopCommandBars(Predicate<World> worldFilter) {
        stopMatching(hunterBars, worldFilter);
        stopMatching(timerBars, worldFilter);
        stopTickerIfIdle();
    }

    private static <T extends BarSession> void stopMatching(
        Map<World, List<T>> sessions, Predicate<World> worldFilter
    ) {
        Iterator<Map.Entry<World, List<T>>> iterator = sessions.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<World, List<T>> entry = iterator.next();
            if (worldFilter.test(entry.getKey())) {
                entry.getValue().forEach(BarSession::close);
                iterator.remove();
            }
        }
    }

    void stopAll() {
        hunterBars.values().forEach(sessions -> sessions.forEach(BarSession::close));
        timerBars.values().forEach(sessions -> sessions.forEach(BarSession::close));
        levelTimers.values().forEach(BarSession::close);
        hunterBars.clear();
        timerBars.clear();
        levelTimers.clear();
        stopTickerIfIdle();
    }

    private void stopTickerIfIdle() {
        if (ticker != null && hunterBars.isEmpty() && timerBars.isEmpty() && levelTimers.isEmpty()) {
            ticker.cancel();
            ticker = null;
        }
    }

    record Settings(BarColor color, BarStyle style, String title, String worldName) {}

    record HealthTotals(double health, double maximum) {}

    abstract static class BarSession {
        final BossBar bar;
        final String title;
        private boolean closed;

        BarSession(BossBar bar, String title) {
            this.bar = bar;
            this.title = title;
        }

        List<Player> syncPlayers(List<Player> players) {
            Set<Player> desired = new HashSet<>(players);
            for (Player player : new ArrayList<>(bar.getPlayers())) {
                if (!desired.contains(player)) {
                    bar.removePlayer(player);
                }
            }
            Set<Player> existing = new HashSet<>(bar.getPlayers());
            List<Player> added = new ArrayList<>();
            for (Player player : desired) {
                if (!existing.contains(player)) {
                    bar.addPlayer(player);
                    added.add(player);
                }
            }
            return added;
        }

        void tick() {}

        boolean closed() {
            return closed;
        }

        void close() {
            if (!closed) {
                closed = true;
                bar.removeAll();
            }
        }
    }

    static final class LevelTimer extends BarSession {
        private final Supplier<List<Player>> players;
        private long elapsed;

        LevelTimer(BossBar bar, Supplier<List<Player>> players) {
            super(bar, ChatColor.GREEN + "Time");
            this.players = players;
            bar.setProgress(1.0);
            update();
        }

        @Override
        void tick() {
            elapsed++;
            if (elapsed % 20 == 0) {
                update();
            }
        }

        private void update() {
            long seconds = elapsed / 20;
            bar.setTitle(title + " (" + String.format(
                Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60
            ) + ")");
        }
    }

    static final class HunterBar extends BarSession {
        private final Set<UUID> remaining;
        private final int total;

        HunterBar(BossBar bar, String title, Set<UUID> hunters) {
            super(bar, title);
            if (hunters.isEmpty()) {
                throw new IllegalArgumentException("A hunter bar needs at least one hunter.");
            }
            this.remaining = new HashSet<>(hunters);
            this.total = remaining.size();
            update();
        }

        void onDeath(UUID entityId) {
            if (!closed() && remaining.remove(entityId)) {
                if (remaining.isEmpty()) {
                    close();
                } else {
                    update();
                }
            }
        }

        private void update() {
            bar.setTitle(title + " (" + remaining.size() + "/" + total + ")");
            bar.setProgress((double) remaining.size() / total);
        }
    }

    static final class HealthBar extends BarSession {
        private final boolean showHealth;
        private final Supplier<HealthTotals> select;
        private final Consumer<String> reportError;

        HealthBar(
            BossBar bar, String title, boolean showHealth, Supplier<HealthTotals> select,
            HealthTotals initial, Consumer<String> reportError
        ) {
            super(bar, title);
            this.showHealth = showHealth;
            this.select = select;
            this.reportError = reportError;
            update(initial);
        }

        @Override
        void tick() {
            if (closed()) {
                return;
            }
            try {
                HealthTotals totals = select.get();
                if (totals.maximum() <= 0 || totals.health() <= 0) {
                    close();
                } else {
                    update(totals);
                }
            } catch (IllegalArgumentException exception) {
                close();
                reportError.accept(exception.getMessage());
            }
        }

        private void update(HealthTotals totals) {
            bar.setTitle(showHealth
                ? title + String.format(Locale.ROOT, " (%.1f/%.1f HP)", totals.health(), totals.maximum())
                : title);
            bar.setProgress(Math.max(0, Math.min(1, totals.health() / totals.maximum())));
        }
    }

    static final class TimerBar extends BarSession {
        private final long duration;
        private final boolean countUp;
        private long elapsed;

        TimerBar(BossBar bar, String title, long duration, boolean countUp) {
            super(bar, title);
            if (duration < 1) {
                throw new IllegalArgumentException("Timer duration must be positive.");
            }
            this.duration = duration;
            this.countUp = countUp;
            update();
        }

        @Override
        void tick() {
            if (closed()) {
                return;
            }
            elapsed++;
            if (elapsed >= duration) {
                close();
            } else {
                update();
            }
        }

        private void update() {
            long ticks = countUp ? elapsed : duration - elapsed;
            long seconds = countUp ? ticks / 20 : (ticks + 19) / 20;
            String clock = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
            bar.setTitle(title + " (" + clock + ")");
            double progress = (double) elapsed / duration;
            bar.setProgress(countUp ? progress : 1 - progress);
        }
    }
}
