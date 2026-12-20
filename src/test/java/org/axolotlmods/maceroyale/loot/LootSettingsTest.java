package org.axolotlmods.maceroyale.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class LootSettingsTest {
    @Test
    void fillsMissingFieldsWithTheCorrectTierDefaults() {
        var defaults = LootSettings.parse(new JsonObject());
        var configured = parse("""
                {"outer":{"minWindCharges":6,"netheriteChance":2},"core":{"anvilChance":95}}
                """);
        assertEquals(6, configured.outer().minWindCharges());
        assertEquals(8, configured.outer().maxWindCharges());
        assertEquals(2, configured.outer().netheriteChance());
        assertEquals(defaults.middle(), configured.middle());
        assertEquals(95, configured.core().anvilChance());
        assertEquals(1, configured.outer().minProtection());
        assertEquals(4, configured.core().maxProtection());
    }

    @Test
    void rejectsMistypedOrOutOfRangeSettings() {
        assertThrows(IllegalArgumentException.class, () -> parse("{\"outer\":null}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"core\":{\"minWindCharges\":65}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"core\":{\"diamondArmorChance\":101}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"core\":{\"anvilChance\":4.5}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"core\":{\"anvilChance\":\"4\"}}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"core\":{\"enchantedAppleChance\":100}}"));
    }

    private static LootSettings parse(String value) {
        return LootSettings.parse(JsonParser.parseString(value).getAsJsonObject());
    }
}
