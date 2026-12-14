package com.jw.backend.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CacheCompressionTest {

    /** Ten participants with the same fields, like a Match-v5 response. */
    private static String matchLikeJson() {
        StringBuilder sb = new StringBuilder("{\"info\":{\"participants\":[");
        for (int i = 0; i < 10; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"puuid\":\"puuid-").append(i).append("\",\"championName\":\"Ahri\",\"kills\":").append(i)
                    .append(",\"deaths\":3,\"assists\":7,\"totalDamageDealtToChampions\":").append(20000 + i)
                    .append(",\"goldEarned\":12000,\"visionScore\":30,\"item0\":3089,\"item1\":3020,\"item2\":4645")
                    .append(",\"summoner1Id\":4,\"summoner2Id\":14,\"teamPosition\":\"MIDDLE\",\"win\":true}");
        }
        return sb.append("]}}").toString();
    }

    @Test
    void largeValue_roundTripsAndShrinks() {
        String json = matchLikeJson();
        String stored = CacheCompression.compress(json);

        assertTrue(stored.startsWith(CacheCompression.MARKER));
        assertTrue(stored.length() < json.length() / 3, "stored " + stored.length() + " of " + json.length());
        assertEquals(json, CacheCompression.decompress(stored));
    }

    @Test
    void nonAsciiText_roundTrips() {
        String json = matchLikeJson().replace("Ahri", "아리 ✦ 阿狸");
        assertEquals(json, CacheCompression.decompress(CacheCompression.compress(json)));
    }

    @Test
    void smallValues_areLeftAsTheyAre() {
        assertEquals("{\"profileIconId\":7}", CacheCompression.compress("{\"profileIconId\":7}"));
        assertEquals("", CacheCompression.compress(""));
        assertNull(CacheCompression.compress(null));
    }

    @Test
    void valuesStoredBeforeCompression_readBackUnchanged() {
        String legacy = matchLikeJson();
        assertEquals(legacy, CacheCompression.decompress(legacy));
        assertEquals("1700000000000|[\"NA1_1\"]", CacheCompression.decompress("1700000000000|[\"NA1_1\"]"));
        assertNull(CacheCompression.decompress(null));
    }

    @Test
    void corruptCompressedValue_throws() {
        assertThrows(RuntimeException.class, () -> CacheCompression.decompress(CacheCompression.MARKER + "not base64!"));
    }
}
