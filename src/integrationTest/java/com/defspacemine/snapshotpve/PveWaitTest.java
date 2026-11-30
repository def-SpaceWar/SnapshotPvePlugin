package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Test;

class PveWaitTest {
    private static final class Scheduled {
        final Runnable runnable;
        boolean cancelled;
        final BukkitTask handle = proxy(BukkitTask.class, (method, args) -> {
            if (method.equals("cancel")) {
                cancelled = true;
                return null;
            }
            throw new AssertionError("Unexpected task method: " + method);
        });

        Scheduled(Runnable runnable) {
            this.runnable = runnable;
        }
    }

    private static final class Fixture {
        Runnable task;
        final List<Scheduled> scheduled = new ArrayList<>();
        long delay;
        boolean permitted = true;
        boolean dispatchResult = true;
        CommandSender dispatchedSender;
        String dispatchedCommand;
        final List<String> messages = new ArrayList<>();
        final Map<World, PveWait.LobbyScope> lobbies = new IdentityHashMap<>();

        final CommandSender sender = proxy(CommandSender.class, (method, args) -> {
            if (method.equals("hasPermission")) {
                return permitted;
            }
            if (method.equals("sendMessage")) {
                messages.add((String) args[0]);
                return null;
            }
            throw new AssertionError("Unexpected sender method: " + method);
        });

        final BukkitScheduler scheduler = proxy(BukkitScheduler.class, (method, args) -> {
            if (method.equals("runTaskLater")) {
                task = (Runnable) args[1];
                delay = (long) args[2];
                Scheduled entry = new Scheduled(task);
                scheduled.add(entry);
                return entry.handle;
            }
            throw new AssertionError("Unexpected scheduler method: " + method);
        });

        final Server server = proxy(Server.class, (method, args) -> {
            if (method.equals("getScheduler")) {
                return scheduler;
            }
            if (method.equals("dispatchCommand")) {
                dispatchedSender = (CommandSender) args[0];
                dispatchedCommand = (String) args[1];
                return dispatchResult;
            }
            throw new AssertionError("Unexpected server method: " + method);
        });

        final Plugin plugin = proxy(Plugin.class, (method, args) -> {
            if (method.equals("getServer")) {
                return server;
            }
            if (method.equals("getLogger")) {
                return Logger.getLogger("PveWaitTest");
            }
            throw new AssertionError("Unexpected plugin method: " + method);
        });

        final PveWait command = new PveWait(plugin, lobbies::get);
    }

    @FunctionalInterface
    private interface Handler {
        Object invoke(String method, Object[] args);
    }

    private static <T> T proxy(Class<T> type, Handler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
            (instance, method, args) -> handler.invoke(method.getName(), args)));
    }

    @Test
    void schedulesFunctionAndRunsWithOriginalSender() {
        Fixture fixture = new Fixture();
        assertTrue(fixture.command.onCommand(fixture.sender, null, "pvewait",
            new String[] {"40", "story:open_gate"}));
        assertEquals(40, fixture.delay);
        assertNull(fixture.dispatchedCommand);
        fixture.task.run();
        assertSame(fixture.sender, fixture.dispatchedSender);
        assertEquals("minecraft:function story:open_gate", fixture.dispatchedCommand);
    }

    @Test
    void supportsZeroDelayAndFunctionTags() {
        Fixture fixture = new Fixture();
        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"0", "#story:wave"});
        assertEquals(0, fixture.delay);
        fixture.task.run();
        assertEquals("minecraft:function #story:wave", fixture.dispatchedCommand);
    }

    @Test
    void schedulesRegularCommandsWithOrWithoutASlash() {
        for (String commandName : new String[] {"say", "/say"}) {
            Fixture fixture = new Fixture();
            fixture.command.onCommand(fixture.sender, null, "pvewait",
                new String[] {"20", "run", commandName, "Hello", "@a"});
            assertEquals(20, fixture.delay);
            assertNull(fixture.dispatchedCommand);
            fixture.task.run();
            assertSame(fixture.sender, fixture.dispatchedSender);
            assertEquals("say Hello @a", fixture.dispatchedCommand);
        }
        Fixture fixture = new Fixture();
        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"1", "run", "save-all"});
        fixture.task.run();
        assertEquals("save-all", fixture.dispatchedCommand);

        Fixture nested = new Fixture();
        nested.command.onCommand(nested.sender, null, "pvewait",
            new String[] {"1", "run", "execute", "as", "@a", "run", "say", "hello"});
        nested.task.run();
        assertEquals("execute as @a run say hello", nested.dispatchedCommand);
    }

    @Test
    void preservesFunctionNamedRun() {
        Fixture fixture = new Fixture();
        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"1", "run"});
        fixture.task.run();
        assertEquals("minecraft:function run", fixture.dispatchedCommand);
    }

    @Test
    void rejectsInvalidInputAndUnauthorizedSenders() {
        for (String[] args : new String[][] {
            {}, {"-1", "story:test"}, {"2147483648", "story:test"},
            {"NaN", "story:test"}, {"1", "#"}, {"1", "BAD NAME"}, {"1", "story:test", "extra"},
            {"1", "run", "/"}, {"1", "run", ""}
        }) {
            Fixture fixture = new Fixture();
            fixture.command.onCommand(fixture.sender, null, "pvewait", args);
            assertNull(fixture.task);
            assertTrue(!fixture.messages.isEmpty());
        }
        Fixture fixture = new Fixture();
        fixture.permitted = false;
        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"1", "story:test"});
        assertNull(fixture.task);
        assertTrue(!fixture.messages.isEmpty());
    }

    @Test
    void reportsDispatchFailure() {
        Fixture fixture = new Fixture();
        fixture.dispatchResult = false;
        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"1", "story:missing"});
        fixture.task.run();
        assertTrue(fixture.messages.get(0).contains("story:missing"));
    }

    @Test
    void playerDeathCancelsOnlyWaitsFromItsActiveLobby() {
        Fixture fixture = new Fixture();
        World lobbyWorld = proxy(World.class, (method, args) -> {
            throw new AssertionError("Unexpected world method: " + method);
        });
        World dimension = proxy(World.class, (method, args) -> {
            throw new AssertionError("Unexpected world method: " + method);
        });
        World otherLobbyWorld = proxy(World.class, (method, args) -> {
            throw new AssertionError("Unexpected world method: " + method);
        });
        World outside = proxy(World.class, (method, args) -> {
            throw new AssertionError("Unexpected world method: " + method);
        });
        Object lobby = new Object();
        Object otherLobby = new Object();
        fixture.lobbies.put(lobbyWorld, new PveWait.LobbyScope(lobby, false));
        fixture.lobbies.put(dimension, new PveWait.LobbyScope(lobby, false));
        fixture.lobbies.put(otherLobbyWorld, new PveWait.LobbyScope(otherLobby, true));

        World[] senderWorld = {lobbyWorld};
        Player sender = player(senderWorld);
        Block block = proxy(Block.class, (method, args) -> {
            if (method.equals("getWorld")) {
                return dimension;
            }
            throw new AssertionError("Unexpected block method: " + method);
        });
        BlockCommandSender blockSender = proxy(BlockCommandSender.class, (method, args) -> {
            if (method.equals("getBlock")) {
                return block;
            }
            if (method.equals("hasPermission")) {
                return true;
            }
            throw new AssertionError("Unexpected block sender method: " + method);
        });
        ProxiedCommandSender proxiedSender = proxy(ProxiedCommandSender.class, (method, args) -> {
            if (method.equals("getCallee")) {
                return blockSender;
            }
            if (method.equals("hasPermission")) {
                return true;
            }
            throw new AssertionError("Unexpected proxied sender method: " + method);
        });

        fixture.command.onCommand(sender, null, "pvewait", new String[] {"1", "story:done"});
        Scheduled completed = fixture.scheduled.get(0);
        completed.runnable.run();
        fixture.dispatchedCommand = null;
        fixture.command.onCommand(sender, null, "pvewait", new String[] {"20", "story:cancel"});
        fixture.command.onCommand(proxiedSender, null, "pvewait", new String[] {"30", "run", "say", "cancel"});
        fixture.command.onCommand(player(new World[] {otherLobbyWorld}), null, "pvewait",
            new String[] {"30", "story:other"});
        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"30", "story:console"});
        Scheduled first = fixture.scheduled.get(1);
        Scheduled second = fixture.scheduled.get(2);
        Scheduled other = fixture.scheduled.get(3);
        Scheduled console = fixture.scheduled.get(4);
        senderWorld[0] = otherLobbyWorld;

        fixture.command.onPlayerDeath(death(outside));
        fixture.command.onPlayerDeath(death(dimension));
        assertFalse(first.cancelled);
        assertFalse(second.cancelled);

        fixture.lobbies.put(dimension, new PveWait.LobbyScope(lobby, true));
        fixture.command.onPlayerDeath(death(dimension));
        assertTrue(first.cancelled);
        assertTrue(second.cancelled);
        assertFalse(completed.cancelled);
        assertFalse(other.cancelled);
        assertFalse(console.cancelled);
        first.runnable.run();
        second.runnable.run();
        assertNull(fixture.dispatchedCommand);

        fixture.command.onCommand(fixture.sender, null, "pvewait", new String[] {"1", "story:after"});
        fixture.task.run();
        assertEquals("minecraft:function story:after", fixture.dispatchedCommand);
        other.runnable.run();
        assertEquals("minecraft:function story:other", fixture.dispatchedCommand);
        console.runnable.run();
        assertEquals("minecraft:function story:console", fixture.dispatchedCommand);
    }

    private static Player player(World[] world) {
        return proxy(Player.class, (method, args) -> switch (method) {
            case "getWorld" -> world[0];
            case "hasPermission" -> true;
            default -> throw new AssertionError("Unexpected player method: " + method);
        });
    }

    private static PlayerDeathEvent death(World world) {
        return new PlayerDeathEvent(player(new World[] {world}), null, new ArrayList<>(), 0, null, true);
    }
}
