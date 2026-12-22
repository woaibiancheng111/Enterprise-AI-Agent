package com.shixi.rag;

import com.shixi.security.CurrentUserContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

@Service
@DependsOnDatabaseInitialization
public class DocumentStorageService {
    private final JdbcTemplate db;
    private final Path directory;

    public DocumentStorageService(JdbcTemplate db, @Value("${knowledge.base-path:data/documents}") String basePath) {
        this.db = db;
        this.directory = Path.of(basePath).toAbsolutePath().normalize();
    }

    public enum Audience { ALL, HR, FINANCE, ADMIN }
    public record Revision(long revision, String filename, Audience audience, boolean deleted,
                           String author, LocalDateTime publishedAt) {}
    public record Entry(String filename, byte[] body) {}

    public static Audience reader() {
        return CurrentUserContext.get().map(user -> switch (user.role()) {
            case "HR", "HR_LEAD" -> Audience.HR;
            case "FINANCE" -> Audience.FINANCE;
            case "ADMIN" -> Audience.ADMIN;
            default -> Audience.ALL;
        }).orElse(Audience.ALL);
    }

    public long generation() {
        return db.queryForObject("SELECT generation FROM knowledge_clock WHERE id=1", Long.class);
    }

    private List<Path> legacy() {
        if (!Files.isDirectory(directory)) return List.of();
        try (var files = Files.list(directory)) {
            return files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final String LATEST = """
            FROM knowledge_revisions r JOIN
            (SELECT filename, MAX(revision) latest FROM knowledge_revisions GROUP BY filename) v
            ON r.revision=v.latest
            """;

    public List<Entry> visibleFiles(Audience audience) {
        var files = new ArrayList<Entry>();
        var managed = new HashSet<String>();
        db.query("""
                SELECT r.filename, CASE WHEN audience='ALL' OR audience=? OR ?='ADMIN' THEN body END AS content
                """ + LATEST, rs -> {
            String name = rs.getString(1);
            managed.add(name);
            byte[] body = rs.getBytes(2);
            if (body != null) files.add(new Entry(name, body));
        }, audience.name(), audience.name());
        for (Path file : legacy()) {
            String name = file.getFileName().toString();
            if (managed.contains(name)) continue;
            try {
                files.add(new Entry(name, Files.readAllBytes(file)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return files;
    }

    public List<String> listDocumentFiles() {
        var files = new TreeSet<String>();
        legacy().forEach(p -> files.add(p.getFileName().toString()));
        db.query("SELECT r.filename, body IS NULL " + LATEST, rs -> {
            if (rs.getBoolean(2)) files.remove(rs.getString(1));
            else files.add(rs.getString(1));
        });
        return List.copyOf(files);
    }

    public List<Revision> history() {
        return db.query("""
                SELECT revision, filename, audience, body IS NULL, author, published_at
                FROM knowledge_revisions ORDER BY revision DESC
                """, (r, i) -> new Revision(r.getLong(1), r.getString(2), Audience.valueOf(r.getString(3)),
                r.getBoolean(4), r.getString(5), r.getObject(6, LocalDateTime.class)));
    }

    private String validate(String name) {
        if (name == null || name.length() > 240 || !name.toLowerCase(Locale.ROOT).endsWith(".md")
                || name.contains("/") || name.contains("\\") || name.contains(":") || name.indexOf(0) >= 0) {
            throw new IllegalArgumentException("请使用不含路径的 Markdown 文件名");
        }
        return name;
    }

    private Revision lock(String name) throws IOException {
        db.update("UPDATE knowledge_clock SET generation=generation+1 WHERE id=1");
        Path old = directory.resolve(name);
        var latest = db.query("""
                SELECT revision,audience,body IS NULL FROM knowledge_revisions
                WHERE filename=? ORDER BY revision DESC LIMIT 1 FOR UPDATE
                """, (r,i) -> new Revision(r.getLong(1), name, Audience.valueOf(r.getString(2)),
                r.getBoolean(3), null, null), name);
        if (!latest.isEmpty()) return latest.getFirst();
        if (!Files.isRegularFile(old, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!old.toRealPath().getFileName().toString().equals(name)) {
            throw new IllegalArgumentException("请使用与原文件一致的大小写");
        }
        append(name, Audience.ALL, Files.readAllBytes(old), "legacy");
        return new Revision(0, name, Audience.ALL, false, "legacy", null);
    }

    private void append(String name, Audience audience, byte[] body, String author) {
        db.update("""
                INSERT INTO knowledge_revisions(filename,audience,body,author,published_at)
                VALUES (?,?,?,?,?)
                """, name, audience.name(), body, author, LocalDateTime.now());
    }

    @Transactional(rollbackFor = IOException.class)
    public List<Document> publish(MultipartFile file, Audience audience) throws IOException {
        String name = validate(file.getOriginalFilename());
        if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024) throw new IllegalArgumentException("文件须在 0 至 10 MB 之间");
        byte[] bytes = file.getBytes();
        List<Document> documents = parse(name, bytes);
        Revision previous = lock(name);
        if (audience == null) audience = previous == null ? Audience.ALL : previous.audience();
        append(name, audience, bytes, CurrentUserContext.require().userId());
        return documents;
    }

    @Transactional(rollbackFor = IOException.class)
    public List<Document> restore(String filename, long revision) throws IOException {
        String name = validate(filename);
        var current = lock(name);
        record Historical(Audience audience, byte[] body) {}
        var rows = db.query("SELECT audience,body FROM knowledge_revisions WHERE filename=? AND revision=? AND body IS NOT NULL",
                (rs, i) -> new Historical(Audience.valueOf(rs.getString(1)), rs.getBytes(2)), name, revision);
        if (current == null || rows.isEmpty()) throw new IllegalArgumentException("找不到该版本");
        var old = rows.getFirst();
        var documents = parse(name, old.body());
        Audience restored = current.audience();
        if (restored == Audience.ALL) restored = old.audience();
        else if (old.audience() != Audience.ALL && old.audience() != restored) restored = Audience.ADMIN;
        append(name, restored, old.body(), CurrentUserContext.require().userId());
        return documents;
    }

    @Transactional(rollbackFor = IOException.class)
    public boolean deleteDocument(String filename) throws IOException {
        String name = validate(filename);
        Revision current = lock(name);
        if (current == null || current.deleted()) return false;
        append(name, current.audience(), null, CurrentUserContext.require().userId());
        return true;
    }

    private List<Document> parse(String name, byte[] bytes) {
        var config = MarkdownDocumentReaderConfig.builder().withHorizontalRuleCreateDocument(true)
                .withIncludeCodeBlock(false).withIncludeBlockquote(false)
                .withAdditionalMetadata("filename", name).withAdditionalMetadata("source", "upload").build();
        var result = new MarkdownDocumentReader(new ByteArrayResource(bytes), config).get();
        if (result.stream().noneMatch(d -> d.getText() != null && !d.getText().isBlank())) {
            throw new IllegalArgumentException("没有可检索的正文");
        }
        return result;
    }
}
