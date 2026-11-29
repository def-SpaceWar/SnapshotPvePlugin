package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Lectern;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class PveReadTest {
    private static final class Fixture {
        final List<String> messages = new ArrayList<>();
        final List<String> commands = new ArrayList<>();
        int page;
        boolean hasBook = true;
        boolean hasLectern = true;
        boolean permitted = true;
        boolean dispatchResult = true;
        List<Integer> checkedPosition;
        CommandSender dispatchedSender;

        final Inventory inventory = proxy(Inventory.class, (method, args) -> {
            if (method.equals("isEmpty")) {
                return !hasBook;
            }
            throw new AssertionError("Unexpected inventory method: " + method);
        });
        final Lectern lectern = proxy(Lectern.class, (method, args) -> {
            return switch (method) {
                case "getSnapshotInventory" -> inventory;
                case "getPage" -> page;
                default -> throw new AssertionError("Unexpected lectern method: " + method);
            };
        });
        final Block block = proxy(Block.class, (method, args) -> {
            if (method.equals("getState")) {
                return hasLectern ? lectern : null;
            }
            throw new AssertionError("Unexpected block method: " + method);
        });
        final World world = proxy(World.class, (method, args) -> {
            if (method.equals("getBlockAt")) {
                checkedPosition = List.of((int) args[0], (int) args[1], (int) args[2]);
                return block;
            }
            throw new AssertionError("Unexpected world method: " + method);
        });
        final Player sender = proxy(Player.class, (method, args) -> {
            return switch (method) {
                case "hasPermission" -> permitted;
                case "getLocation" -> new Location(world, -0.5, 65.5, 30.2);
                case "sendMessage" -> {
                    messages.add((String) args[0]);
                    yield null;
                }
                default -> throw new AssertionError("Unexpected sender method: " + method);
            };
        });
        final Block commandBlock = proxy(Block.class, (method, args) -> {
            if (method.equals("getLocation")) {
                return new Location(world, 100, 64, 200);
            }
            throw new AssertionError("Unexpected command block method: " + method);
        });
        final BlockCommandSender blockSender = proxy(BlockCommandSender.class, (method, args) -> {
            return switch (method) {
                case "hasPermission" -> permitted;
                case "getBlock" -> commandBlock;
                case "sendMessage" -> {
                    messages.add((String) args[0]);
                    yield null;
                }
                default -> throw new AssertionError("Unexpected block sender method: " + method);
            };
        });
        final Server server = proxy(Server.class, (method, args) -> {
            if (method.equals("dispatchCommand")) {
                dispatchedSender = (CommandSender) args[0];
                commands.add((String) args[1]);
                return dispatchResult;
            }
            throw new AssertionError("Unexpected server method: " + method);
        });
        final Plugin plugin = proxy(Plugin.class, (method, args) -> {
            return switch (method) {
                case "getServer" -> server;
                case "getLogger" -> Logger.getLogger("PveReadTest");
                default -> throw new AssertionError("Unexpected plugin method: " + method);
            };
        });
        final PveRead executor = new PveRead(plugin);

        void run(String condition, String range) {
            executor.onCommand(sender, null, "pveread", new String[] {
                "~", "~1", "~-2", condition, "page", "matches", range,
                "run", "/say", "hello"
            });
        }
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
    void matchesDisplayedPagesAndDispatchesAsOriginalSender() {
        Fixture fixture = new Fixture();
        fixture.run("if", "1");
        assertEquals(List.of("say hello"), fixture.commands);
        assertSame(fixture.sender, fixture.dispatchedSender);
        assertEquals(List.of(-1, 66, 28), fixture.checkedPosition);
        fixture.page = 1;
        fixture.run("if", "1");
        fixture.run("unless", "1");
        fixture.run("if", "2..");
        fixture.run("if", "..2");
        fixture.run("if", "1..2");
        fixture.run("unless", "1..2");
        assertEquals(5, fixture.commands.size());
        assertTrue(fixture.messages.isEmpty());
    }

    @Test
    void preservesCommandBlockContextForNestedCommand() {
        Fixture fixture = new Fixture();
        fixture.executor.onCommand(fixture.blockSender, null, "pveread",
            new String[] {"~", "~1", "~-2", "if", "page", "matches", "..1",
                "run", "setblock", "~", "~1", "~", "air"});
        assertEquals(List.of(100, 65, 198), fixture.checkedPosition);
        assertSame(fixture.blockSender, fixture.dispatchedSender);
        assertEquals(List.of("setblock ~ ~1 ~ air"), fixture.commands);
    }

    @Test
    void rejectsInvalidRangesAndMissingBooksWithoutRunningUnless() {
        Fixture fixture = new Fixture();
        for (String invalid : List.of("0", "..", "3..2", "1..2..3", "-1", "2147483648")) {
            fixture.run("unless", invalid);
        }
        fixture.hasBook = false;
        fixture.run("unless", "1");
        fixture.hasLectern = false;
        fixture.run("unless", "1");
        assertTrue(fixture.commands.isEmpty());
        assertEquals(8, fixture.messages.size());
    }

    @Test
    void rejectsMalformedCommandsAndReportsDispatchFailures() {
        Fixture fixture = new Fixture();
        fixture.executor.onCommand(fixture.sender, null, "pveread",
            new String[] {"1", "2", "3", "if", "page", "matches", "1", "run"});
        fixture.permitted = false;
        fixture.run("if", "1");
        fixture.permitted = true;
        fixture.dispatchResult = false;
        fixture.run("if", "1");
        assertEquals(1, fixture.commands.size());
        assertEquals(3, fixture.messages.size());
        assertTrue(fixture.messages.get(2).contains("Could not run command"));
    }
}
