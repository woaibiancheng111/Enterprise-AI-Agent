package com.shixi.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;

class DocumentStorageServiceTest {

    @TempDir
    Path tempDirectory;

    @Test
    void rejectsFilenameContainingPathSegments() {
        DocumentStorageService service = new DocumentStorageService(null, tempDirectory.toString());
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "../policy.md",
                "text/markdown",
                "# policy".getBytes()
        );

        assertThrows(IllegalArgumentException.class, () -> service.publish(file, null));
    }
}
