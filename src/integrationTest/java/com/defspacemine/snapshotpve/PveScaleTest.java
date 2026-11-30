package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PveScaleTest {

    @Test
    void totalsRoundDownPerPlayerCount() {
        assertEquals(10, 10 + PveScale.extraMobs(10, 1));
        assertEquals(16, 10 + PveScale.extraMobs(10, 2));
        assertEquals(15, 7 + PveScale.extraMobs(7, 3));
        assertEquals(19, 7 + PveScale.extraMobs(7, 4));
        assertEquals(21, 7 + PveScale.extraMobs(7, 5));
        assertEquals(24, 7 + PveScale.extraMobs(7, 6));
        assertEquals(24, 7 + PveScale.extraMobs(7, 9));
    }
}
