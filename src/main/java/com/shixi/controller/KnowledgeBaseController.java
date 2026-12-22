package com.shixi.controller;

import com.shixi.rag.DocumentStorageService;
import com.shixi.rag.KnowledgeIndexService;
import com.shixi.rag.service.HybridSearchService;
import com.shixi.security.CurrentUser;
import com.shixi.security.AccessPermission;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("knowledge")
@Slf4j
public class KnowledgeBaseController {

    private final DocumentStorageService documentUploadService;
    private final KnowledgeIndexService vectorStoreConfig;
    private final HybridSearchService hybridSearchService;

    public KnowledgeBaseController(
            DocumentStorageService documentUploadService,
            KnowledgeIndexService vectorStoreConfig,
            HybridSearchService hybridSearchService) {
        this.documentUploadService = documentUploadService;
        this.vectorStoreConfig = vectorStoreConfig;
        this.hybridSearchService = hybridSearchService;
    }

    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> listDocuments() {
        assertAdmin();
        List<String> documents = documentUploadService.listDocumentFiles();
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("documents", documents);
        result.put("count", documents.size());
        result.put("history", documentUploadService.history());
        return ResponseEntity.ok(result);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadDocument(@RequestParam("file") MultipartFile file,
            @RequestParam(required = false) DocumentStorageService.Audience audience) throws java.io.IOException {
        assertAdmin();
        return indexed(file.getOriginalFilename(), documentUploadService.publish(file, audience));
    }

    @PostMapping("/restore/{revision}")
    public ResponseEntity<Map<String, Object>> restore(@PathVariable long revision,
            @RequestParam String filename) throws java.io.IOException {
        assertAdmin();
        return indexed(filename, documentUploadService.restore(filename, revision));
    }

    private ResponseEntity<Map<String, Object>> indexed(String filename, List<Document> documents) {
        boolean synced = true;
        try {
            vectorStoreConfig.addDocuments(documents);
        } catch (RuntimeException e) {
            synced = false;
            log.error("向量更新失败，请重建索引", e);
        }
        return ResponseEntity.ok(Map.of("success", true, "filename", filename, "chunks", documents.size(),
                "message", synced ? "文档上传成功，索引已更新" : "文档已保存，向量更新失败，请重建索引"));
    }

    @DeleteMapping("/file/{filename}")
    public ResponseEntity<Map<String, Object>> deleteDocument(@PathVariable String filename) throws java.io.IOException {
        assertAdmin();
        if (!documentUploadService.deleteDocument(filename)) {
            return ResponseEntity.ok(Map.of("success", false, "message", "文件不存在"));
        }
        try {
            vectorStoreConfig.deleteDocumentFromVectorStore(filename);
            return ResponseEntity.ok(Map.of("success", true, "message", "删除成功，索引已更新"));
        } catch (RuntimeException e) {
            log.error("向量清理失败，请重建索引", e);
            return ResponseEntity.ok(Map.of("success", true, "message", "文档已停用，向量清理失败，请重建索引"));
        }
    }

    @PostMapping("/reload")
    public ResponseEntity<Map<String, Object>> reloadKnowledgeBase() {
        assertAdmin();
        Map<String, Object> result = new HashMap<>();
        try {
            vectorStoreConfig.clearAndReload();
            hybridSearchService.clearCache();
            result.put("success", true);
            result.put("message", "知识库重新加载成功");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("知识库重新加载失败", e);
            result.put("success", false);
            result.put("message", "重新加载失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    private CurrentUser assertAdmin() {
        CurrentUser user = CurrentUserContext.require();
        if (!user.hasPermission(AccessPermission.KNOWLEDGE_MANAGE)) {
            throw new ForbiddenException("当前账号无权管理知识库");
        }
        return user;
    }
}
