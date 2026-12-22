package com.shixi.business.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
@Slf4j
@ConditionalOnProperty(name = "hr.sync.enabled", havingValue = "true")
public class HrSyncInbox {
    private final Path inbox;
    private final HrDirectorySync sync;
    private final ObjectMapper json;

    public HrSyncInbox(@Value("${hr.sync.inbox}") String inbox, HrDirectorySync sync, ObjectMapper json) {
        if (inbox.isBlank() || !Path.of(inbox).isAbsolute()) {
            throw new IllegalArgumentException("请设置 HR 同步专用目录的绝对路径");
        }
        this.inbox = Path.of(inbox);
        this.sync = sync;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${hr.sync.interval-ms:60000}")
    public void poll() throws IOException {
        try (var files = Files.list(inbox)) {
            var batches = files.filter(p -> p.getFileName().toString().matches("[0-9]{18}[.]json"))
                    .sorted().limit(50).toList();
            for (Path path : batches) {
                try {
                    if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 2097152) {
                        throw new IOException("批次必须是 2 MB 以内的普通文件");
                    }
                    var batch = json.readValue(path.toFile(), HrDirectorySync.Batch.class);
                    if (batch.version() != Long.parseLong(path.getFileName().toString().substring(0,18))) {
                        throw new IllegalArgumentException("版本与文件名不一致");
                    }
                    var result = sync.process(batch, false, "HR_INBOX");
                    Files.move(path, path.resolveSibling(path.getFileName() + ".done"));
                    log.info("HR 批次 {} 处理完成 {}", batch.version(), result.status());
                } catch (IOException | RuntimeException error) {
                    log.warn("HR 批次 {} 失败，暂停后续批次，下次轮询重试。错误类型 {}",
                            path.getFileName(), error.getClass().getSimpleName());
                    break;
                }
            }
        }
    }
}
