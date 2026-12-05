package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import org.bukkit.entity.ZombieHorse;
import org.junit.jupiter.api.Test;

class PveLevelOneHorsebackTest {

    @Test
    void stunRemovesFifteenPercentOfMaximumHealth() {
        assertStunHealth(80.0, 100.0, 65.0);
        assertStunHealth(40.0, 200.0, 10.0);
    }

    @Test
    void stunCanKillHorseWithoutSettingNegativeHealth() {
        assertStunHealth(5.0, 100.0, 0.0);
    }

    private static void assertStunHealth(double health, double maxHealth, double expected) {
        double[] updatedHealth = {-1.0};
        ZombieHorse horse = (ZombieHorse) Proxy.newProxyInstance(
            ZombieHorse.class.getClassLoader(),
            new Class<?>[] {ZombieHorse.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getHealth" -> health;
                case "getMaxHealth" -> maxHealth;
                case "setHealth" -> {
                    updatedHealth[0] = (double) args[0];
                    yield null;
                }
                default -> throw new AssertionError("Unexpected horse method: " + method.getName());
            }
        );
        PveLevelOneHorseback.applyStunDamage(horse);
        assertEquals(expected, updatedHealth[0], 0.000001);
    }
}
