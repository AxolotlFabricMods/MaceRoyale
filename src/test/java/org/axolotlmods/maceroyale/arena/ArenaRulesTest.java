package org.axolotlmods.maceroyale.arena;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ArenaRulesTest {
    private static final double TOLERANCE = 1.0e-9;

    @Test
    void halfOpenRectangleUsesBlockEdges() {
        var rectangle = new ArenaRules.Bounds(-10, -20, 90, 20);
        assertTrue(rectangle.contains(-10, -20));
        assertTrue(rectangle.contains(89.999, 19.999));
        assertFalse(rectangle.contains(90, 0));
        assertFalse(rectangle.contains(0, 20));
        assertFalse(rectangle.contains(-10.001, 0));
    }

    @Test
    void lootDistanceNormalizesEachSideOfOffCenterRectangle() {
        var bounds = new ArenaRules.Bounds(-10, -20, 90, 20);
        assertEquals(0.0, bounds.distance(10, 0, 10, 0));
        assertEquals(0.5, bounds.distance(10, 0, 0, 10), TOLERANCE);
        assertEquals(0.5, bounds.distance(10, 0, 50, -10), TOLERANCE);
        assertEquals(1.0, bounds.distance(10, 0, 90, 0));
        var settings = ArenaRules.Settings.defaults();
        assertEquals(2, settings.chestTier(settings.coreThreshold()));
        assertEquals(1, settings.chestTier(Math.nextUp(settings.coreThreshold())));
        assertEquals(1, settings.chestTier(settings.middleThreshold()));
        assertEquals(0, settings.chestTier(Math.nextUp(settings.middleThreshold())));
    }

    @Test
    void zoneHoldsThenInterpolatesAndStaysFinal() {
        var settings = new ArenaRules.Settings(4, 8, 5, List.of(0.60, 0.20), 1, 2, 0.2, 0.6, 55);
        assertEquals(new ArenaRules.Zone(1, 0, ArenaRules.Mode.HOLDING, 1), settings.zoneAt(79));
        assertEquals(new ArenaRules.Zone(1, 1, ArenaRules.Mode.SHRINKING, 160), settings.zoneAt(80));
        assertEquals(0.8, settings.zoneAt(160).scale(), TOLERANCE);
        assertEquals(new ArenaRules.Zone(0.6, 1, ArenaRules.Mode.HOLDING, 100), settings.zoneAt(240));
        assertEquals(new ArenaRules.Zone(0.6, 2, ArenaRules.Mode.SHRINKING, 160), settings.zoneAt(340));
        assertEquals(0.4, settings.zoneAt(420).scale(), TOLERANCE);
        assertEquals(new ArenaRules.Zone(0.2, 2, ArenaRules.Mode.FINAL, 0), settings.zoneAt(500));
        assertEquals(settings.zoneAt(500), settings.zoneAt(Long.MAX_VALUE));
    }

    @Test
    void zoneShrinksTowardConfiguredCenter() {
        var bounds = new ArenaRules.Bounds(-10, -20, 90, 20).scaleToward(10, -4, 0.5);
        assertEquals(new ArenaRules.Bounds(0, -12, 50, 8), bounds);
        assertTrue(bounds.contains(10, -4));
    }

    @Test
    void rejectsNonShrinkingAndInvalidConfig() {
        assertThrows(IllegalArgumentException.class, () -> new ArenaRules.Bounds(1, 0, 1, 10));
        assertThrows(IllegalArgumentException.class,
                () -> new ArenaRules.Settings(4, 8, 5, List.of(0.6, 0.6), 1, 2, 0.2, 0.6, 55));
        assertThrows(IllegalArgumentException.class,
                () -> new ArenaRules.Settings(4, 8, 5, List.of(0.6, Double.NaN), 1, 2, 0.2, 0.6, 55));
    }
}
