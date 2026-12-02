package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.Team;
import org.junit.jupiter.api.Test;

class PveScaleTest {
    private static final NamespacedKey KEY = new NamespacedKey("snapshotpve", "pvescale_test");

    @Test
    void totalsRoundDownPerPlayerCount() {
        assertEquals(10, 10 + PveScale.extraMobs(10, 1));
        assertEquals(16, 10 + PveScale.extraMobs(10, 2));
        assertEquals(15, 7 + PveScale.extraMobs(7, 3));
        assertEquals(19, 7 + PveScale.extraMobs(7, 4));
        assertEquals(21, 7 + PveScale.extraMobs(7, 5));
        assertEquals(24, 7 + PveScale.extraMobs(7, 6));
        assertEquals(24, 7 + PveScale.extraMobs(7, 9));
        assertThrows(IllegalArgumentException.class, () -> PveScale.extraMobs(Integer.MAX_VALUE, 6));
    }

    @Test
    void scalesEachNewHunterWaveOnlyOnce() {
        Team hunter = team("hunter");
        Team other = team("other");
        List<Mob> world = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            world.add(mob(EntityType.ZOMBIE, true, false));
        }
        Mob unteamed = mob(EntityType.ZOMBIE, true, false);
        Mob wrongTeam = mob(EntityType.ZOMBIE, true, false);
        Mob wrongType = mob(EntityType.SKELETON, true, false);
        Mob dead = mob(EntityType.ZOMBIE, true, true);
        assertFalse(PveScale.isEligible(unteamed, EntityType.ZOMBIE, KEY, null));
        assertFalse(PveScale.isEligible(wrongTeam, EntityType.ZOMBIE, KEY, other));
        assertFalse(PveScale.isEligible(wrongType, EntityType.ZOMBIE, KEY, hunter));
        assertFalse(PveScale.isEligible(dead, EntityType.ZOMBIE, KEY, hunter));

        assertEquals(3, scale(world, hunter, 2));
        assertEquals(9, world.size());
        assertEquals(0, scale(world, hunter, 2));
        for (int i = 0; i < 6; i++) {
            world.add(mob(EntityType.ZOMBIE, true, false));
        }
        assertEquals(3, scale(world, hunter, 2));
        assertEquals(18, world.size());
    }

    @Test
    void failedBatchRemovesCopiesAndAllowsRetry() {
        Team hunter = team("hunter");
        List<Mob> originals = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            originals.add(mob(EntityType.ZOMBIE, true, false));
        }
        List<Mob> copies = new ArrayList<>();
        assertThrows(IllegalStateException.class, () -> PveScale.scaleBatch(originals, 2, KEY, original -> {
            if (!copies.isEmpty()) {
                throw new IllegalStateException("spawn cancelled");
            }
            Mob copy = mob(EntityType.ZOMBIE, true, false);
            copies.add(copy);
            return copy;
        }, copies::remove));
        assertTrue(copies.isEmpty());
        for (Mob original : originals) {
            assertTrue(PveScale.isEligible(original, EntityType.ZOMBIE, KEY, hunter));
        }
        assertEquals(3, scale(originals, hunter, 2));
    }

    @Test
    void singlePlayerMobsAreStillMarkedProcessed() {
        Team hunter = team("hunter");
        List<Mob> world = new ArrayList<>(List.of(mob(EntityType.ZOMBIE, true, false)));
        assertEquals(0, scale(world, hunter, 1));
        assertEquals(0, scale(world, hunter, 4));
    }

    @Test
    void copiedPassengersAreDetachedBeforeSpawning() {
        Entity passenger = (Entity) Proxy.newProxyInstance(Entity.class.getClassLoader(),
            new Class<?>[] {Entity.class}, (proxy, method, args) -> {
                throw new AssertionError("Unexpected passenger method: " + method.getName());
            });
        List<Entity> copiedPassengers = new ArrayList<>(List.of(passenger));
        Entity copy = (Entity) Proxy.newProxyInstance(Entity.class.getClassLoader(),
            new Class<?>[] {Entity.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getPassengers" -> List.copyOf(copiedPassengers);
                case "removePassenger" -> {
                    if (args[0] != passenger) {
                        throw new AssertionError("Wrong passenger");
                    }
                    copiedPassengers.clear();
                    yield true;
                }
                default -> throw new AssertionError("Unexpected copied entity method: " + method.getName());
            });
        List<Entity> discarded = new ArrayList<>();
        PveScale.detachPassengers(copy, discarded::add);
        assertTrue(copiedPassengers.isEmpty());
        assertEquals(1, discarded.size());
        assertTrue(discarded.get(0) == passenger);
    }

    private static int scale(List<Mob> world, Team hunter, int players) {
        List<Mob> eligible = world.stream()
            .filter(mob -> PveScale.isEligible(mob, EntityType.ZOMBIE, KEY, hunter))
            .toList();
        return PveScale.scaleBatch(eligible, players, KEY, original -> {
            Mob copy = mob(EntityType.ZOMBIE, true, false);
            copy.getPersistentDataContainer().set(KEY, PersistentDataType.BYTE, (byte) 1);
            world.add(copy);
            return copy;
        }, world::remove);
    }

    private static Mob mob(EntityType type, boolean valid, boolean dead) {
        Set<NamespacedKey> keys = new HashSet<>();
        PersistentDataContainer data = (PersistentDataContainer) Proxy.newProxyInstance(
            PersistentDataContainer.class.getClassLoader(), new Class<?>[] {PersistentDataContainer.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "has" -> keys.contains(args[0]);
                case "set" -> {
                    keys.add((NamespacedKey) args[0]);
                    yield null;
                }
                case "remove" -> {
                    keys.remove(args[0]);
                    yield null;
                }
                default -> throw new AssertionError("Unexpected data method: " + method.getName());
            }
        );
        return (Mob) Proxy.newProxyInstance(Mob.class.getClassLoader(), new Class<?>[] {Mob.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "isValid" -> valid;
                case "isDead" -> dead;
                case "getType" -> type;
                case "getPersistentDataContainer" -> data;
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> throw new AssertionError("Unexpected mob method: " + method.getName());
            });
    }

    private static Team team(String name) {
        return (Team) Proxy.newProxyInstance(Team.class.getClassLoader(), new Class<?>[] {Team.class},
            (proxy, method, args) -> {
                if (method.getName().equals("getName")) {
                    return name;
                }
                throw new AssertionError("Unexpected team method: " + method.getName());
            });
    }
}
