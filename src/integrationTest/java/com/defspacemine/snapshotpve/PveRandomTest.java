package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class PveRandomTest {
    private static final class Fixture {
        boolean permitted = true;
        boolean dispatchResult = true;
        boolean dispatchThrows;
        long result;
        long lower;
        long upperExclusive;
        int draws;
        CommandSender dispatchedSender;
        String dispatchedCommand;
        final List<String> messages = new ArrayList<>();

        final CommandSender sender = proxy(CommandSender.class, (method, args) -> switch (method) {
            case "hasPermission" -> permitted;
            case "sendMessage" -> {
                messages.add((String) args[0]);
                yield null;
            }
            default -> throw new AssertionError("Unexpected sender method: " + method);
        });
        final Server server = proxy(Server.class, (method, args) -> {
            if (method.equals("dispatchCommand")) {
                if (dispatchThrows) {
                    throw new CommandException("dispatch failed");
                }
                dispatchedSender = (CommandSender) args[0];
                dispatchedCommand = (String) args[1];
                return dispatchResult;
            }
            throw new AssertionError("Unexpected server method: " + method);
        });
        final Plugin plugin = proxy(Plugin.class, (method, args) -> switch (method) {
            case "getServer" -> server;
            case "getLogger" -> Logger.getLogger("PveRandomTest");
            default -> throw new AssertionError("Unexpected plugin method: " + method);
        });
        final PveRandom command = new PveRandom(plugin, (min, max) -> {
            draws++;
            lower = min;
            upperExclusive = max;
            return result;
        });

        void run(String arguments) {
            command.onCommand(sender, null, "pverandom", arguments.split(" ", -1));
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
    void selectsQuotedCommandAndPreservesSenderAndInnerQuotes() {
        Fixture fixture = new Fixture();
        fixture.result = 2;
        fixture.run("1 3 1 \"say One\" 2 \"/tellraw @a {\\\"text\\\":\\\"Hello world\\\"}\" 3 \"say Three\"");
        assertEquals(1, fixture.lower);
        assertEquals(4, fixture.upperExclusive);
        assertEquals("tellraw @a {\"text\":\"Hello world\"}", fixture.dispatchedCommand);
        assertSame(fixture.sender, fixture.dispatchedSender);
        assertTrue(fixture.messages.isEmpty());
    }

    @Test
    void supportsInclusiveIntegerExtremesAndUnmappedDraws() {
        Fixture fixture = new Fixture();
        fixture.result = Integer.MAX_VALUE;
        fixture.run("-2147483648 2147483647 -2147483648 \"say low\" 2147483647 \"say high\"");
        assertEquals(Integer.MIN_VALUE, fixture.lower);
        assertEquals(2147483648L, fixture.upperExclusive);
        assertEquals("say high", fixture.dispatchedCommand);

        Fixture missing = new Fixture();
        missing.result = 2;
        missing.run("1 3 1 \"say One\" 3 \"say Three\"");
        assertNull(missing.dispatchedCommand);
        assertTrue(missing.messages.isEmpty());

        Fixture single = new Fixture();
        single.result = -5;
        single.run("-5 -5 -5 \"say only\"");
        assertEquals("say only", single.dispatchedCommand);
        assertEquals(-4, single.upperExclusive);
    }

    @Test
    void rejectsInvalidMappingsBeforeDrawing() {
        for (String input : List.of(
            "3 1 1 \"say invalid\"", "1 3 4 \"say outside\"",
            "1 3 1 \"say first\" 1 \"say duplicate\"", "1 3 1 say",
            "1 3 1 \"unfinished", "1 3 1 \"\"",
            "1 3 1 \"/\"", "1 3 1 \"say hi\"junk",
            "1 3 1 \"say hi\" 2", "2147483648 2147483648 1 \"say hi\""
        )) {
            Fixture fixture = new Fixture();
            fixture.run(input);
            assertEquals(0, fixture.draws, input);
            assertNull(fixture.dispatchedCommand, input);
            assertFalse(fixture.messages.isEmpty(), input);
        }
        Fixture unauthorized = new Fixture();
        unauthorized.permitted = false;
        unauthorized.run("1 1 1 \"say hi\"");
        assertEquals(0, unauthorized.draws);
        assertFalse(unauthorized.messages.isEmpty());
    }

    @Test
    void reportsDispatchFailures() {
        for (boolean throwsException : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.result = 1;
            fixture.dispatchResult = false;
            fixture.dispatchThrows = throwsException;
            fixture.run("1 1 1 \"say test\"");
            assertTrue(fixture.messages.get(0).contains("say test"));
        }
    }
}
