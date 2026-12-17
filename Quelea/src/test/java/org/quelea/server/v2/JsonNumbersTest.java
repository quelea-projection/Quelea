package org.quelea.server.v2;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JsonNumbersTest {
    @Test
    void integersAreExactAndWithinTheirDeclaredRanges() {
        assertEquals(1, Json.requireInt(Json.object("{\"n\":1.0}"), "n"));
        assertEquals(100, Json.requireInt(Json.object("{\"n\":1e2}"), "n"));
        assertEquals(Integer.MIN_VALUE, Json.requireInt(Json.object("{\"n\":-2147483648}"), "n"));
        assertEquals(Integer.MAX_VALUE, Json.requireInt(Json.object("{\"n\":2147483647}"), "n"));
        assertEquals(Long.MIN_VALUE, Json.requireLong(Json.object("{\"n\":-9223372036854775808}"), "n"));
        assertEquals(Long.MAX_VALUE, Json.requireLong(Json.object("{\"n\":9223372036854775807}"), "n"));
        assertEquals(9007199254740993L, Json.requireLong(Json.object("{\"n\":9007199254740993}"), "n"));

        for (String value : new String[]{"1.9", "-0.9", "1.00000000000000000001", "2147483648",
                "-2147483649", "4294967296", "1e1000", "1e2147483648", "true", "\"1\"", "[1]", "null"}) {
            ApiException error = assertThrows(ApiException.class,
                    () -> Json.requireInt(Json.object("{\"n\":" + value + "}"), "n"), value);
            assertEquals(400, error.getStatus(), value);
        }
        for (String value : new String[]{"9223372036854775808", "-9223372036854775809",
                "9007199254740993.01", "1e1000", "\"1\""}) {
            ApiException error = assertThrows(ApiException.class,
                    () -> Json.requireLong(Json.object("{\"n\":" + value + "}"), "n"), value);
            assertEquals(400, error.getStatus(), value);
        }
        assertThrows(ApiException.class, () -> Json.requireInt(Json.object("{}"), "n"));
        assertThrows(ApiException.class, () -> Json.requireLong(Json.object("{}"), "n"));
    }

    @Test
    void optionalIntegerAcceptsNullButDoesNotRound() {
        assertNull(Json.optionalInt(Json.object("{}"), "n"));
        assertNull(Json.optionalInt(Json.object("{\"n\":null}"), "n"));
        assertEquals(Integer.MIN_VALUE, Json.optionalInt(Json.object("{\"n\":-2147483648}"), "n"));
        assertEquals(100, Json.optionalInt(Json.object("{\"n\":1e2}"), "n"));
        assertThrows(ApiException.class, () -> Json.optionalInt(Json.object("{\"n\":1.00000000000000000001}"), "n"));
        assertThrows(ApiException.class, () -> Json.optionalInt(Json.object("{\"n\":\"1\"}"), "n"));
    }
}
