package com.neuroforge.nexus.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class TrailingSlashTest {
    @Test
    void removesOnlyTrailingSlashes() {
        assertEquals("https://example.test/path", TrailingSlash.remove("https://example.test/path///"));
        assertEquals("https://example.test/path?x=1#frag",
                TrailingSlash.remove("https://example.test/path?x=1#frag"));
        assertEquals("", TrailingSlash.remove("////"));
        assertEquals("", TrailingSlash.remove(""));
        assertEquals("a", TrailingSlash.remove("a" + "/".repeat(50_000)));
        assertThrows(NullPointerException.class, () -> TrailingSlash.remove(null));
    }
}
