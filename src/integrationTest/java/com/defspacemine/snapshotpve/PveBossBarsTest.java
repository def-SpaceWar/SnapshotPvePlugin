package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Test;

class PveBossBarsTest {
    private static final class FakeBar {
        final List<Player> players = new ArrayList<>();
        final List<String> events;
        final String name;
        String title;
        double progress;
        int removals;
        final BossBar bar;

        FakeBar() {
            this(new ArrayList<>(), "");
        }

        FakeBar(List<String> events, String name) {
            this.events = events;
            this.name = name;
            bar = (BossBar) Proxy.newProxyInstance(
            BossBar.class.getClassLoader(), new Class<?>[] {BossBar.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "setTitle" -> {
                    title = (String) args[0];
                    yield null;
                }
                case "setProgress" -> {
                    progress = (double) args[0];
                    yield null;
                }
                case "getPlayers" -> List.copyOf(players);
                case "addPlayer" -> {
                    players.add((Player) args[0]);
                    events.add("add " + name);
                    yield null;
                }
                case "removePlayer" -> {
                    players.remove(args[0]);
                    events.add("remove " + name);
                    yield null;
                }
                case "removeAll" -> {
                    players.clear();
                    removals++;
                    yield null;
                }
                case "setVisible" -> null;
                default -> throw new AssertionError("Unexpected boss bar method: " + method.getName());
            }
            );
        }
    }

    @Test
    void levelTimerPrecedesPluginBarsAndSurvivesCommandReplacement() {
        List<Player> players = new ArrayList<>();
        World world = world(List.of(livingEntity(UUID.randomUUID(), false)), players);
        Player player = sender(world);
        players.add(player);
        List<String> events = new ArrayList<>();
        List<FakeBar> created = new ArrayList<>();
        List<BarColor> colors = new ArrayList<>();
        List<BarStyle> styles = new ArrayList<>();
        BukkitTask task = (BukkitTask) Proxy.newProxyInstance(BukkitTask.class.getClassLoader(),
            new Class<?>[] {BukkitTask.class}, (proxy, method, args) -> {
                if (method.getName().equals("cancel")) {
                    return null;
                }
                throw new AssertionError("Unexpected task method: " + method.getName());
            });
        BukkitScheduler scheduler = (BukkitScheduler) Proxy.newProxyInstance(
            BukkitScheduler.class.getClassLoader(), new Class<?>[] {BukkitScheduler.class},
            (proxy, method, args) -> {
                if (method.getName().equals("runTaskTimer")) {
                    return task;
                }
                throw new AssertionError("Unexpected scheduler method: " + method.getName());
            });
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(),
            new Class<?>[] {Server.class}, (proxy, method, args) -> switch (method.getName()) {
                case "createBossBar" -> {
                    colors.add((BarColor) args[1]);
                    styles.add((BarStyle) args[2]);
                    FakeBar fake = new FakeBar(events, Integer.toString(created.size()));
                    created.add(fake);
                    yield fake.bar;
                }
                case "getScheduler" -> scheduler;
                default -> throw new AssertionError("Unexpected server method: " + method.getName());
            });
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[] {Plugin.class}, (proxy, method, args) -> {
                if (method.getName().equals("getServer")) {
                    return server;
                }
                throw new AssertionError("Unexpected plugin method: " + method.getName());
            });
        PveBossBars bars = new PveBossBars(plugin, entity -> true);
        Command standard = command("pvestandardbossbar");
        Command timer = command("pvetimerbossbar");
        String[] standardArgs = {"RED", "SOLID", "WHITE", "NONE", "Hunters"};
        String[] timerArgs = {"100", "down", "BLUE", "SOLID", "WHITE", "NONE", "Timer"};
        bars.onCommand(player, standard, "pvestandardbossbar", standardArgs);
        bars.onCommand(player, timer, "pvetimerbossbar", timerArgs);
        Object lobby = new Object();
        events.clear();
        bars.startLevelTimer(lobby, () -> players);
        assertEquals(List.of("add 2", "remove 0", "add 0", "remove 1", "add 1"), events);
        assertEquals(BarColor.YELLOW, colors.get(2));
        assertEquals(BarStyle.SOLID, styles.get(2));
        assertEquals(ChatColor.GREEN + "Time (00:00)", created.get(2).title);
        assertEquals(1.0, created.get(2).progress);
        for (int tick = 0; tick < 20; tick++) {
            bars.tick();
        }
        assertEquals(ChatColor.GREEN + "Time (00:01)", created.get(2).title);

        bars.onCommand(player, standard, "pvestandardbossbar", standardArgs);
        bars.onCommand(player, timer, "pvetimerbossbar", timerArgs);
        assertEquals(1, created.get(0).removals);
        assertEquals(1, created.get(1).removals);
        assertEquals(0, created.get(2).removals);
        players.clear();
        bars.tick();
        players.add(player);
        events.clear();
        bars.tick();
        assertEquals(List.of("add 3", "add 4", "add 2", "remove 3", "add 3",
            "remove 4", "add 4"), events);

        bars.stopLevelTimer(lobby);
        assertEquals(1, created.get(2).removals);
        assertEquals(List.of(player), created.get(3).players);
        assertEquals(List.of(player), created.get(4).players);
        bars.startLevelTimer(lobby, () -> players);
        assertEquals(ChatColor.GREEN + "Time (00:00)", created.get(5).title);
        bars.stopAll();
        assertEquals(1, created.get(5).removals);
    }

    private static Player player() {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
            new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new AssertionError("Unexpected player method: " + method.getName());
            });
    }

    private static LivingEntity livingEntity(UUID id, boolean dead) {
        return livingEntity(id, dead, EntityType.ZOMBIE);
    }

    private static LivingEntity livingEntity(UUID id, boolean dead, EntityType type) {
        return (LivingEntity) Proxy.newProxyInstance(LivingEntity.class.getClassLoader(),
            new Class<?>[] {LivingEntity.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getUniqueId" -> id;
                case "isDead" -> dead;
                case "getType" -> type;
                default -> throw new AssertionError("Unexpected entity method: " + method.getName());
            });
    }

    private static World world(List<Entity> entities) {
        return world(entities, new ArrayList<>());
    }

    private static World world(List<Entity> entities, List<Player> players) {
        return (World) Proxy.newProxyInstance(World.class.getClassLoader(),
            new Class<?>[] {World.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getEntities" -> entities;
                case "getPlayers" -> players;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new AssertionError("Unexpected world method: " + method.getName());
            });
    }

    private static Player sender(World world) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
            new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getLocation" -> new Location(world, 0, 64, 0);
                case "hasPermission" -> true;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new AssertionError("Unexpected sender method: " + method.getName());
            });
    }

    private static Command command(String name) {
        return new Command(name) {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                throw new AssertionError("Command executor should not be called");
            }
        };
    }

    @Test
    void commandsScopeViewersAndCleanupIndependentlyInAnyWorld() {
        List<Player> firstPlayers = new ArrayList<>();
        List<Player> secondPlayers = new ArrayList<>();
        LivingEntity firstHunter = livingEntity(UUID.randomUUID(), false);
        World firstWorld = world(List.of(firstHunter), firstPlayers);
        World secondWorld = world(List.of(livingEntity(UUID.randomUUID(), false)), secondPlayers);
        Player first = sender(firstWorld);
        Player second = sender(secondWorld);
        firstPlayers.add(first);
        secondPlayers.add(second);
        List<FakeBar> created = new ArrayList<>();
        int[] cancellations = {0};
        BukkitTask task = (BukkitTask) Proxy.newProxyInstance(BukkitTask.class.getClassLoader(),
            new Class<?>[] {BukkitTask.class}, (proxy, method, args) -> {
                if (method.getName().equals("cancel")) {
                    cancellations[0]++;
                    return null;
                }
                throw new AssertionError("Unexpected task method: " + method.getName());
            });
        BukkitScheduler scheduler = (BukkitScheduler) Proxy.newProxyInstance(
            BukkitScheduler.class.getClassLoader(), new Class<?>[] {BukkitScheduler.class},
            (proxy, method, args) -> {
                if (method.getName().equals("runTaskTimer")) {
                    return task;
                }
                throw new AssertionError("Unexpected scheduler method: " + method.getName());
            });
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(),
            new Class<?>[] {Server.class}, (proxy, method, args) -> switch (method.getName()) {
                case "createBossBar" -> {
                    FakeBar fake = new FakeBar();
                    created.add(fake);
                    yield fake.bar;
                }
                case "getScheduler" -> scheduler;
                default -> throw new AssertionError("Unexpected server method: " + method.getName());
            });
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[] {Plugin.class}, (proxy, method, args) -> {
                if (method.getName().equals("getServer")) {
                    return server;
                }
                throw new AssertionError("Unexpected plugin method: " + method.getName());
            });
        PveBossBars bars = new PveBossBars(plugin, entity -> true);
        Command standard = command("pvestandardbossbar");
        Command timer = command("pvetimerbossbar");
        String[] standardArgs = {"RED", "SOLID", "WHITE", "NONE", "Hunters"};
        String[] timerArgs = {"100", "down", "BLUE", "SOLID", "WHITE", "NONE", "Timer"};
        bars.onCommand(first, standard, "pvestandardbossbar", standardArgs);
        bars.onCommand(first, timer, "pvetimerbossbar", timerArgs);
        bars.onCommand(second, standard, "pvestandardbossbar", standardArgs);
        bars.onCommand(second, timer, "pvetimerbossbar", timerArgs);
        bars.onCommand(first, standard, "pvestandardbossbar",
            new String[] {"add", "PURPLE", "SOLID", "WHITE", "NONE", "Extra hunters"});
        bars.onCommand(first, timer, "pvetimerbossbar",
            new String[] {"add", "1", "up", "GREEN", "SOLID", "WHITE", "NONE", "Extra timer"});
        bars.onCommand(first, timer, "pvetimerbossbar",
            new String[] {"add", "99", "up", "GREEN", "SOLID", "WHITE", "NONE", "Long timer"});
        assertEquals(7, created.size());
        assertEquals(List.of(first), created.get(0).players);
        assertEquals(List.of(first), created.get(1).players);
        assertEquals(List.of(second), created.get(2).players);
        assertEquals(List.of(second), created.get(3).players);
        assertEquals(List.of(first), created.get(4).players);
        assertEquals(List.of(first), created.get(5).players);
        assertEquals(List.of(first), created.get(6).players);
        assertEquals(0, created.get(0).removals);
        assertEquals(0, created.get(1).removals);

        firstPlayers.clear();
        secondPlayers.add(first);
        bars.tick();
        assertTrue(created.get(0).players.isEmpty());
        assertTrue(created.get(1).players.isEmpty());
        assertEquals(Set.of(first, second), Set.copyOf(created.get(2).players));
        assertEquals(Set.of(first, second), Set.copyOf(created.get(3).players));
        assertTrue(created.get(4).players.isEmpty());
        assertEquals(1, created.get(5).removals);
        assertEquals(0, created.get(1).removals);
        assertEquals(0, created.get(6).removals);
        bars.onEntityDeath(new EntityDeathEvent(firstHunter, null, new ArrayList<>()));
        assertEquals(1, created.get(0).removals);
        assertEquals(1, created.get(4).removals);
        assertEquals(0, created.get(2).removals);
        bars.onWorldUnload(new WorldUnloadEvent(firstWorld));
        assertEquals(1, created.get(0).removals);
        assertEquals(1, created.get(1).removals);
        assertEquals(1, created.get(6).removals);
        assertEquals(0, created.get(2).removals);
        assertEquals(0, cancellations[0]);

        World thirdWorld = world(List.of(livingEntity(UUID.randomUUID(), false)));
        Player third = sender(thirdWorld);
        bars.onCommand(first, standard, "pvestandardbossbar", standardArgs);
        bars.onCommand(first, timer, "pvetimerbossbar", timerArgs);
        bars.onCommand(third, standard, "pvestandardbossbar", standardArgs);
        bars.onCommand(third, timer, "pvetimerbossbar", timerArgs);
        Object lobby = new Object();
        bars.startLevelTimer(lobby, () -> firstPlayers);
        bars.stopCommandBars(world -> world == firstWorld || world == thirdWorld);
        bars.stopCommandBars(world -> world == firstWorld || world == thirdWorld);
        for (int i = 7; i <= 10; i++) {
            assertEquals(1, created.get(i).removals);
        }
        assertEquals(0, created.get(2).removals);
        assertEquals(0, created.get(3).removals);
        assertEquals(0, created.get(11).removals);
        bars.tick();
        assertEquals(0, cancellations[0]);
        bars.stopAll();
        assertEquals(1, created.get(2).removals);
        assertEquals(1, created.get(3).removals);
        assertEquals(1, created.get(11).removals);
        assertEquals(1, cancellations[0]);
    }

    @Test
    void hunterSnapshotUsesOnlyTheSenderOrExplicitWorld() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        UUID deadId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        World senderWorld = world(List.of(
            livingEntity(firstId, false), livingEntity(deadId, true), livingEntity(otherId, false)
        ));
        World otherWorld = world(List.of(livingEntity(secondId, false)));
        Player sender = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
            new Class<?>[] {Player.class}, (proxy, method, args) -> {
                if (method.getName().equals("getLocation")) {
                    return new Location(senderWorld, 0, 64, 0);
                }
                throw new AssertionError("Unexpected sender method: " + method.getName());
            });
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(),
            new Class<?>[] {Server.class}, (proxy, method, args) -> {
                if (method.getName().equals("getWorld")) {
                    return args[0].equals("other") ? otherWorld : null;
                }
                throw new AssertionError("Unexpected server method: " + method.getName());
            });
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[] {Plugin.class}, (proxy, method, args) -> {
                if (method.getName().equals("getServer")) {
                    return server;
                }
                throw new AssertionError("Unexpected plugin method: " + method.getName());
            });
        PveBossBars bars = new PveBossBars(plugin);
        Set<UUID> team = Set.of(firstId, secondId, deadId);
        World selected = bars.resolveWorld(sender, null);
        assertSame(senderWorld, selected);
        assertEquals(Set.of(firstId),
            PveBossBars.findHunters(selected, entity -> team.contains(entity.getUniqueId())));
        selected = bars.resolveWorld(sender, "other");
        assertSame(otherWorld, selected);
        assertEquals(Set.of(secondId),
            PveBossBars.findHunters(selected, entity -> team.contains(entity.getUniqueId())));
    }

    @Test
    void hunterSnapshotExcludesCreakings() {
        UUID hunterId = UUID.randomUUID();
        UUID creakingId = UUID.randomUUID();
        World world = world(List.of(
            livingEntity(hunterId, false),
            livingEntity(creakingId, false, EntityType.CREAKING)
        ));

        assertEquals(
            Set.of(hunterId),
            PveBossBars.findHunters(world, entity -> true)
        );
    }

    @Test
    void hunterBarTracksOnlyInitialDeathsAndUpdatesViewers() {
        FakeBar fake = new FakeBar();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        PveBossBars.HunterBar bar = new PveBossBars.HunterBar(
            fake.bar, "Hunters", Set.of(first, second, third)
        );
        Player one = player();
        Player two = player();
        bar.syncPlayers(List.of(one));
        assertEquals("Hunters (3/3)", fake.title);
        assertEquals(1.0, fake.progress);
        bar.onDeath(UUID.randomUUID());
        bar.onDeath(first);
        bar.onDeath(first);
        assertEquals("Hunters (2/3)", fake.title);
        assertEquals(2.0 / 3.0, fake.progress, 0.000001);
        bar.syncPlayers(List.of(two));
        assertEquals(List.of(two), fake.players);
        bar.onDeath(second);
        assertEquals("Hunters (1/3)", fake.title);
        bar.onDeath(third);
        assertTrue(bar.closed());
        assertTrue(fake.players.isEmpty());
        bar.close();
        assertEquals(1, fake.removals);
    }

    @Test
    void healthBarsReevaluateSelectionAndShareStandardBarLifecycle() {
        List<Player> players = new ArrayList<>();
        World world = world(List.of(livingEntity(UUID.randomUUID(), false)), players);
        World otherWorld = world(List.of());
        Player player = sender(world);
        players.add(player);
        double[] firstHealth = {10, 20};
        double[] secondHealth = {30, 40};
        LivingEntity first = healthEntity(world, firstHealth);
        LivingEntity second = healthEntity(world, secondHealth);
        LivingEntity foreign = healthEntity(otherWorld, new double[] {100, 100});
        Map<LivingEntity, double[]> healthValues = Map.of(first, firstHealth, second, secondHealth);
        List<Entity> selected = new ArrayList<>(List.of(first, second, foreign));
        List<FakeBar> created = new ArrayList<>();
        int[] cancellations = {0};
        BukkitTask task = (BukkitTask) Proxy.newProxyInstance(BukkitTask.class.getClassLoader(),
            new Class<?>[] {BukkitTask.class}, (proxy, method, args) -> {
                if (method.getName().equals("cancel")) {
                    cancellations[0]++;
                    return null;
                }
                throw new AssertionError(method.getName());
            });
        BukkitScheduler scheduler = (BukkitScheduler) Proxy.newProxyInstance(
            BukkitScheduler.class.getClassLoader(), new Class<?>[] {BukkitScheduler.class},
            (proxy, method, args) -> {
                if (method.getName().equals("runTaskTimer")) {
                    return task;
                }
                throw new AssertionError(method.getName());
            });
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(),
            new Class<?>[] {Server.class}, (proxy, method, args) -> switch (method.getName()) {
                case "selectEntities" -> {
                    assertSame(player, args[0]);
                    assertEquals("@e[tag=boss]", args[1]);
                    yield List.copyOf(selected);
                }
                case "createBossBar" -> {
                    FakeBar fake = new FakeBar();
                    created.add(fake);
                    yield fake.bar;
                }
                case "getScheduler" -> scheduler;
                default -> throw new AssertionError(method.getName());
            });
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[] {Plugin.class}, (proxy, method, args) -> {
                if (method.getName().equals("getServer")) {
                    return server;
                }
                throw new AssertionError(method.getName());
            });
        PveBossBars bars = new PveBossBars(plugin, entity -> true, entity -> healthValues.get(entity)[1]);
        Command standard = command("pvestandardbossbar");
        bars.onCommand(player, standard, "pvestandardbossbar",
            new String[] {"health", "@e[tag=boss]", "show", "RED", "SOLID", "WHITE", "NONE", "Boss"});
        FakeBar shown = created.get(0);
        assertEquals(ChatColor.WHITE + "Boss (40.0/60.0 HP)", shown.title);
        assertEquals(40.0 / 60, shown.progress, 0.000001);
        assertEquals(List.of(player), shown.players);

        firstHealth[0] = 20;
        secondHealth[0] = 10;
        bars.tick();
        assertEquals(ChatColor.WHITE + "Boss (30.0/60.0 HP)", shown.title);
        assertEquals(0.5, shown.progress, 0.000001);
        selected.remove(first);
        bars.tick();
        assertEquals(ChatColor.WHITE + "Boss (10.0/40.0 HP)", shown.title);
        assertEquals(0.25, shown.progress, 0.000001);
        secondHealth[1] = 20;
        bars.tick();
        assertEquals(0.5, shown.progress, 0.000001);

        bars.onCommand(player, standard, "pvestandardbossbar",
            new String[] {"add", "health", "@e[tag=boss]", "hide", "PURPLE", "SOLID", "WHITE", "NONE"});
        FakeBar hidden = created.get(1);
        assertEquals(ChatColor.WHITE + "Health", hidden.title);
        assertEquals(0.5, hidden.progress, 0.000001);
        bars.onCommand(player, standard, "pvestandardbossbar",
            new String[] {"RED", "SOLID", "WHITE", "NONE", "Hunters"});
        assertEquals(1, shown.removals);
        assertEquals(1, hidden.removals);
        bars.onCommand(player, standard, "pvestandardbossbar",
            new String[] {"health", "@e[tag=boss]", "show", "RED", "SOLID", "WHITE", "NONE"});
        assertEquals(1, created.get(2).removals);
        selected.clear();
        bars.tick();
        assertEquals(1, created.get(3).removals);
        assertEquals(1, cancellations[0]);
        selected.add(second);
        bars.onCommand(player, standard, "pvestandardbossbar",
            new String[] {"health", "@e[tag=boss]", "show", "RED", "SOLID", "WHITE", "NONE"});
        bars.stopCommandBars(world::equals);
        assertEquals(1, created.get(4).removals);
        bars.onCommand(player, standard, "pvestandardbossbar",
            new String[] {"health", "@e[tag=boss]", "show", "RED", "SOLID", "WHITE", "NONE"});
        bars.onWorldUnload(new WorldUnloadEvent(world));
        assertEquals(1, created.get(5).removals);
    }

    @Test
    void healthBarsCloseAtZeroAndReportSelectorFailures() {
        FakeBar zero = new FakeBar();
        PveBossBars.HealthBar empty = new PveBossBars.HealthBar(
            zero.bar, "Boss", true, () -> new PveBossBars.HealthTotals(0, 20),
            new PveBossBars.HealthTotals(10, 20), message -> {
                throw new AssertionError(message);
            }
        );
        empty.tick();
        assertTrue(empty.closed());
        assertEquals(1, zero.removals);

        FakeBar failed = new FakeBar();
        List<String> errors = new ArrayList<>();
        PveBossBars.HealthBar invalid = new PveBossBars.HealthBar(
            failed.bar, "Boss", false, () -> {
                throw new IllegalArgumentException("Invalid selector");
            }, new PveBossBars.HealthTotals(10, 20), errors::add
        );
        invalid.tick();
        assertTrue(invalid.closed());
        assertEquals(List.of("Invalid selector"), errors);
        assertEquals(1, failed.removals);
    }

    private static LivingEntity healthEntity(World world, double[] values) {
        return (LivingEntity) Proxy.newProxyInstance(LivingEntity.class.getClassLoader(),
            new Class<?>[] {LivingEntity.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getWorld" -> world;
                case "isDead" -> false;
                case "getHealth" -> values[0];
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> throw new AssertionError(method.getName());
            });
    }

    @Test
    void timersCountInBothDirectionsAndCloseAtTheRequestedTick() {
        FakeBar upFake = new FakeBar();
        FakeBar downFake = new FakeBar();
        PveBossBars.TimerBar up = new PveBossBars.TimerBar(upFake.bar, "Up", 41, true);
        PveBossBars.TimerBar down = new PveBossBars.TimerBar(downFake.bar, "Down", 41, false);
        assertEquals("Up (00:00)", upFake.title);
        assertEquals("Down (00:03)", downFake.title);
        assertEquals(0, upFake.progress);
        assertEquals(1, downFake.progress);
        for (int tick = 0; tick < 20; tick++) {
            up.tick();
            down.tick();
        }
        assertEquals("Up (00:01)", upFake.title);
        assertEquals("Down (00:02)", downFake.title);
        assertEquals(20.0 / 41, upFake.progress, 0.000001);
        assertEquals(21.0 / 41, downFake.progress, 0.000001);
        for (int tick = 20; tick < 40; tick++) {
            up.tick();
            down.tick();
        }
        assertFalse(up.closed());
        assertFalse(down.closed());
        up.tick();
        down.tick();
        assertTrue(up.closed());
        assertTrue(down.closed());
        assertEquals(1, upFake.removals);
        assertEquals(1, downFake.removals);
    }

    @Test
    void appearanceAndTimerArgumentsAreValidated() {
        PveBossBars.Settings settings = PveBossBars.parseSettings(
            new String[] {"red", "segmented_10", "gold", "bold", "world=pve0", "Boss", "Wave"},
            0
        );
        assertEquals(BarColor.RED, settings.color());
        assertEquals(BarStyle.SEGMENTED_10, settings.style());
        assertEquals("pve0", settings.worldName());
        assertTrue(settings.title().endsWith("Boss Wave"));
        assertTrue(PveBossBars.parseSettings(
            new String[] {"red", "solid", "white", "UNDERLINED", "Title"}, 0
        ).title().endsWith("Title"));
        assertEquals(41, PveBossBars.parseDuration("41"));
        assertTrue(PveBossBars.parseDirection("UP"));
        assertFalse(PveBossBars.parseDirection("down"));
        assertThrows(IllegalArgumentException.class, () -> PveBossBars.parseDuration("0"));
        assertThrows(IllegalArgumentException.class, () -> PveBossBars.parseDirection("sideways"));
        assertThrows(IllegalArgumentException.class, () -> PveBossBars.parseSettings(
            new String[] {"red", "solid", "bold", "none", "Title"}, 0
        ));
        assertThrows(IllegalArgumentException.class, () -> PveBossBars.parseSettings(
            new String[] {"red", "solid", "white", "none", "world=pve0"}, 0
        ));
    }

    @Test
    void replacementRemovesOnlyThePreviousBarForThatWorld() {
        FakeBar first = new FakeBar();
        FakeBar other = new FakeBar();
        FakeBar replacement = new FakeBar();
        PveBossBars.TimerBar originalSession = new PveBossBars.TimerBar(first.bar, "A", 20, false);
        PveBossBars.TimerBar otherSession = new PveBossBars.TimerBar(other.bar, "B", 20, false);
        PveBossBars.TimerBar replacementSession =
            new PveBossBars.TimerBar(replacement.bar, "New", 20, false);
        FakeBar added = new FakeBar();
        PveBossBars.TimerBar addedSession = new PveBossBars.TimerBar(added.bar, "Added", 20, false);
        Map<String, List<PveBossBars.TimerBar>> sessions = new HashMap<>();
        PveBossBars.startBar(sessions, "one", originalSession, false);
        PveBossBars.startBar(sessions, "one", addedSession, true);
        PveBossBars.startBar(sessions, "two", otherSession, false);
        assertFalse(originalSession.closed());
        assertEquals(List.of(originalSession, addedSession), sessions.get("one"));
        PveBossBars.startBar(sessions, "one", replacementSession, false);
        assertTrue(originalSession.closed());
        assertTrue(addedSession.closed());
        assertFalse(otherSession.closed());
        assertFalse(replacementSession.closed());
        assertEquals(List.of(replacementSession), sessions.get("one"));
        assertEquals(List.of(otherSession), sessions.get("two"));
        assertEquals(1, first.removals);
        assertEquals(1, added.removals);
    }
}
