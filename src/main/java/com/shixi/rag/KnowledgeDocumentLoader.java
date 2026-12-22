package com.shixi.rag;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class KnowledgeDocumentLoader {

    public static final String METADATA_FILENAME = "filename";
    public static final String METADATA_SOURCE = "source";
    public static final String METADATA_CHUNK_INDEX = "chunkIndex";

    private static final String CLASSPATH_SOURCE = "classpath";
    private static final String UPLOAD_SOURCE = "upload";

    private final ResourcePatternResolver resourcePatternResolver;
    private final DocumentStorageService documentUploadService;
    private final boolean includeBundled;

    public KnowledgeDocumentLoader(ResourcePatternResolver resourcePatternResolver,
                                   DocumentStorageService documentUploadService,
                                   @Value("${knowledge.include-bundled:false}") boolean includeBundled) {
        this.resourcePatternResolver = resourcePatternResolver;
        this.documentUploadService = documentUploadService;
        this.includeBundled = includeBundled;
    }

    public long generation() {
        return documentUploadService.generation();
    }

    public List<LoadedKnowledgeDocument> loadAll() {
        return load(DocumentStorageService.reader());
    }

    List<LoadedKnowledgeDocument> loadForIndex() {
        return load(DocumentStorageService.Audience.ADMIN);
    }

    private List<LoadedKnowledgeDocument> load(DocumentStorageService.Audience audience) {
        List<LoadedKnowledgeDocument> loadedDocuments = new ArrayList<>();
        if (includeBundled) {
            loadedDocuments.addAll(loadClasspathDocuments());
        }
        for (var file : documentUploadService.visibleFiles(audience)) {
            var resource = new ByteArrayResource(file.body());
            var documents = readMarkdown(resource, file.filename(), UPLOAD_SOURCE);
            loadedDocuments.add(new LoadedKnowledgeDocument(file.filename(), UPLOAD_SOURCE, documents));
        }
        return loadedDocuments;
    }

    public List<Document> prepareDocuments(List<Document> documents) {
        String filename = resolveFilename(documents);
        String source = resolveSource(documents);
        return prepareDocuments(filename, source, documents);
    }

    private List<LoadedKnowledgeDocument> loadClasspathDocuments() {
        List<LoadedKnowledgeDocument> loadedDocuments = new ArrayList<>();
        try {
            Resource[] resources = resourcePatternResolver.getResources("classpath:documents/*.md");
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename == null || filename.isBlank()) {
                    continue;
                }
                List<Document> documents = readMarkdown(resource, filename, CLASSPATH_SOURCE);
                loadedDocuments.add(new LoadedKnowledgeDocument(filename, CLASSPATH_SOURCE, documents));
                log.info("文档 {} 加载成功，共 {} 个块", filename, documents.size());
            }
        } catch (Exception e) {
            log.warn("加载 classpath 文档失败", e);
        }
        return loadedDocuments;
    }

    private List<Document> readMarkdown(Resource resource, String filename, String source) {
        MarkdownDocumentReaderConfig config = MarkdownDocumentReaderConfig.builder()
                .withHorizontalRuleCreateDocument(true)
                .withIncludeCodeBlock(false)
                .withIncludeBlockquote(false)
                .withAdditionalMetadata(METADATA_FILENAME, filename)
                .withAdditionalMetadata(METADATA_SOURCE, source)
                .build();

        MarkdownDocumentReader reader = new MarkdownDocumentReader(resource, config);
        return prepareDocuments(filename, source, reader.get());
    }

    private List<Document> prepareDocuments(String filename, String source, List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }

        String resolvedFilename = hasText(filename) ? filename : resolveFilename(documents);
        String resolvedSource = hasText(source) ? source : resolveSource(documents);

        List<Document> preparedDocuments = new ArrayList<>(documents.size());
        for (int index = 0; index < documents.size(); index++) {
            Document document = documents.get(index);
            Map<String, Object> metadata = new LinkedHashMap<>(document.getMetadata());
            if (hasText(resolvedFilename)) {
                metadata.put(METADATA_FILENAME, resolvedFilename);
            }
            if (hasText(resolvedSource)) {
                metadata.put(METADATA_SOURCE, resolvedSource);
            }
            metadata.put(METADATA_CHUNK_INDEX, index);

            preparedDocuments.add(Document.builder()
                    .id(stableId(resolvedSource, resolvedFilename, index, document.getText()))
                    .text(document.getText())
                    .metadata(metadata)
                    .build());
        }
        return preparedDocuments;
    }

    public static String resolveFilename(List<Document> documents) {
        return resolveMetadata(documents, METADATA_FILENAME);
    }

    public static String resolveSource(List<Document> documents) {
        String source = resolveMetadata(documents, METADATA_SOURCE);
        return hasText(source) ? source : UPLOAD_SOURCE;
    }

    private static String resolveMetadata(List<Document> documents, String key) {
        if (documents == null) {
            return null;
        }
        return documents.stream()
                .map(Document::getMetadata)
                .map(metadata -> metadata.get(key))
                .filter(value -> value != null && hasText(String.valueOf(value)))
                .map(String::valueOf)
                .findFirst()
                .orElse(null);
    }

    private static String stableId(String source, String filename, int index, String content) {
        String input = String.join(":", safePart(source), safePart(filename), String.valueOf(index), safePart(content));
        return uuidFromSha256(input);
    }

    private static String uuidFromSha256(String input) {
        byte[] hash = sha256(input);
        hash[6] = (byte) ((hash[6] & 0x0f) | 0x50);
        hash[8] = (byte) ((hash[8] & 0x3f) | 0x80);
        String hex = HexFormat.of().formatHex(hash, 0, 16);
        return hex.substring(0, 8) + "-"
                + hex.substring(8, 12) + "-"
                + hex.substring(12, 16) + "-"
                + hex.substring(16, 20) + "-"
                + hex.substring(20, 32);
    }

    private static byte[] sha256(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String safePart(String value) {
        return value == null ? "" : value;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record LoadedKnowledgeDocument(String filename, String source, List<Document> documents) {
    }
}
