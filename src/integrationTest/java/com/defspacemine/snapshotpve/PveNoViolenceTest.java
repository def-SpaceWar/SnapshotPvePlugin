package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.Test;

class PveNoViolenceTest {

    @Test
    void deathDisablesAndRestoresOnlyThePlayersWorld() {
        BukkitScheduler scheduler = proxy(BukkitScheduler.class, (method, args) -> {
            if (method.equals("runTaskTimer")) {
                return null;
            }
            throw new AssertionError("Unexpected scheduler method: " + method);
        });
        Server server = proxy(Server.class, (method, args) -> switch (method) {
            case "getOnlinePlayers" -> List.of();
            case "getScheduler" -> scheduler;
            default -> throw new AssertionError("Unexpected server method: " + method);
        });
        Plugin plugin = proxy(Plugin.class, (method, args) -> switch (method) {
            case "getName" -> "SnapshotPvePlugin";
            case "namespace" -> "snapshotpveplugin";
            case "getServer" -> server;
            default -> throw new AssertionError("Unexpected plugin method: " + method);
        });
        PveNoViolence restriction = new PveNoViolence(plugin);
        Fixture first = new Fixture();
        Fixture second = new Fixture();
        Fixture outside = new Fixture();

        restriction.setEnabled(first.world, true);
        restriction.setEnabled(second.world, true);
        assertEquals(1, first.inventoryUpdates);
        assertEquals(1, second.inventoryUpdates);

        restriction.onPlayerDeath(outside.death());
        assertEquals(0, outside.inventoryUpdates);
        restriction.onPlayerDeath(first.death());
        assertEquals(2, first.inventoryUpdates);
        assertEquals(1, second.inventoryUpdates);
        restriction.onPlayerDeath(first.death());
        assertEquals(2, first.inventoryUpdates);
        restriction.onPlayerDeath(second.death());
        assertEquals(2, second.inventoryUpdates);
    }

    private static final class Fixture {
        int inventoryUpdates;
        final PlayerInventory inventory = proxy(PlayerInventory.class, (method, args) -> switch (method) {
            case "getStorageContents" -> new ItemStack[0];
            case "getItemInOffHand" -> null;
            case "setItemInOffHand" -> {
                inventoryUpdates++;
                yield null;
            }
            default -> throw new AssertionError("Unexpected inventory method: " + method);
        });
        final World world = proxy(World.class, (method, args) -> {
            if (method.equals("getPlayers")) {
                return List.of(this.player);
            }
            throw new AssertionError("Unexpected world method: " + method);
        });
        final Player player = proxy(Player.class, (method, args) -> switch (method) {
            case "getWorld" -> world;
            case "getInventory" -> inventory;
            case "getItemOnCursor", "setItemOnCursor" -> null;
            default -> throw new AssertionError("Unexpected player method: " + method);
        });

        PlayerDeathEvent death() {
            return new PlayerDeathEvent(player, null, new ArrayList<>(), 0, null, true);
        }
    }

    @FunctionalInterface
    private interface Handler {
        Object invoke(String method, Object[] args);
    }

    private static <T> T proxy(Class<T> type, Handler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
            (instance, method, args) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(instance);
                case "equals" -> instance == args[0];
                default -> handler.invoke(method.getName(), args);
            }
        ));
    }
}
