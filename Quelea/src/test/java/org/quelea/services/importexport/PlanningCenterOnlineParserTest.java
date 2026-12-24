package org.quelea.services.importexport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.planningcenter.jsonapi.ResourceConverter;
import org.quelea.planningcenter.model.services.Attachment;

import static org.junit.jupiter.api.Assertions.*;

class PlanningCenterOnlineParserTest {
    @Test
    void comparesAttachmentUpdateInstantsWithCachedFile(@TempDir Path directory) throws Exception {
        String json = "{\"data\":{\"type\":\"Attachment\",\"id\":\"1\","
                + "\"attributes\":{\"updated_at\":\"2026-12-23T12:00:00+02:00\"}}}";
        ResourceConverter converter = new ResourceConverter(
                new ObjectMapper().registerModule(new JavaTimeModule()), Attachment.class);
        Attachment attachment = converter.readDocument(json.getBytes(StandardCharsets.UTF_8), Attachment.class).get();
        Instant updated = attachment.getUpdatedAt();
        assertEquals(Instant.parse("2026-12-23T10:00:00Z"), updated);

        Path cached = Files.writeString(directory.resolve("media.pdf"), "cached");
        Files.setLastModifiedTime(cached, FileTime.from(updated.minusSeconds(1)));
        assertFalse(PlanningCenterOnlineParser.isCachedFileCurrent(cached.toFile(), updated));
        Files.setLastModifiedTime(cached, FileTime.from(updated));
        assertTrue(PlanningCenterOnlineParser.isCachedFileCurrent(cached.toFile(), updated));
        assertTrue(PlanningCenterOnlineParser.isCachedFileCurrent(cached.toFile(), null));
    }
}
