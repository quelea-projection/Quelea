package org.quelea.services.utils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import javax.activation.DataHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LegacyActivationTest {
    @Test
    void legacyActivationHasOneProviderAndCanReadText(@TempDir Path directory) throws Exception {
        assertEquals(1, Collections.list(DataHandler.class.getClassLoader()
                .getResources("javax/activation/DataHandler.class")).size());
        Path file = Files.writeString(directory.resolve("example.txt"), "hello", StandardCharsets.UTF_8);
        DataHandler handler = new DataHandler(file.toUri().toURL());
        try (var stream = handler.getInputStream()) {
            assertEquals("hello", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
