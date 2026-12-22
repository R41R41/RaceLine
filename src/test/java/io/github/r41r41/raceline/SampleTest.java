package io.github.r41r41.raceline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SampleTest {
    @Test
    void modIdIsStable() {
        assertEquals("raceline", RaceLineMod.MOD_ID);
    }
}
