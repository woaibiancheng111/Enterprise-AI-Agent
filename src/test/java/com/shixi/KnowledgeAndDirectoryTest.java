package com.shixi;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.service.HrDirectorySync;
import com.shixi.business.service.HrSyncInbox;
import com.shixi.controller.HrSyncController;
import com.shixi.rag.DocumentStorageService;
import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.rag.model.HybridSearchConfig;
import com.shixi.rag.service.HybridSearchService;
import com.shixi.security.*;
import com.shixi.tool.KnowledgeBaseTools;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="APPROVAL_TEST_JDBC", matches=".+")
class KnowledgeAndDirectoryTest {
    @TempDir Path folder;
    private JdbcTemplate db;
    private TransactionTemplate tx;

    @BeforeEach
    void database() {
        var ds = new DriverManagerDataSource(System.getenv("APPROVAL_TEST_JDBC"),
                System.getenv("APPROVAL_TEST_USER"), System.getenv("APPROVAL_TEST_PASSWORD"));
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
    }

    private void login(String role) {
        CurrentUserContext.set(new CurrentUser(role,role,"E1","测试",role));
    }

    @AfterEach
    void clear() { CurrentUserContext.clear(); }

    @Test
    void cachedSearchAndToolSummaryFollowCurrentAccessAndRevision() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            try {
                String name = UUID.randomUUID() + ".md";
                var storage = new DocumentStorageService(db, folder.toString());
                var loader = new KnowledgeDocumentLoader(new PathMatchingResourcePatternResolver(), storage, false);
                var tools = new KnowledgeBaseTools(null, loader);
                var vectors = mock(VectorStore.class);
                var search = new HybridSearchService(vectors, loader);
                var config = HybridSearchConfig.defaultConfig();
                String query = "稀有水杉";
                login("ADMIN");
                var original = new MockMultipartFile("file", name, "text/markdown", "稀有水杉旧条款".getBytes());
                storage.publish(original, DocumentStorageService.Audience.ALL);
                long revision = storage.history().getFirst().revision();
                var stale = loader.loadAll().stream().filter(f -> name.equals(f.filename())).findFirst().orElseThrow();
                when(vectors.similaritySearch(any(SearchRequest.class))).thenReturn(stale.documents());
                login("EMPLOYEE");
                assertTrue(search.documentNames().contains(name));
                login("ADMIN");
                storage.publish(new MockMultipartFile("file",name,"text/markdown","稀有水杉新条款".getBytes()),
                        DocumentStorageService.Audience.HR);
                long restrictedRevision = storage.history().getFirst().revision();
                login("EMPLOYEE");
                assertFalse(search.documentNames().contains(name));
                assertTrue(search.search(query,config).stream().noneMatch(h -> name.equals(h.getSourceFile())));
                assertFalse(tools.getDocumentSummary(name).getSummary().contains(query));
                login("HR");
                assertTrue(search.search(query,config).stream().anyMatch(h -> h.getContent().contains("新条款")));
                assertTrue(search.search(query,config).stream().noneMatch(h -> h.getContent().contains("旧条款")));
                login("ADMIN");
                storage.deleteDocument(name);
                assertFalse(search.documentNames().contains(name));
                storage.restore(name, revision);
                assertTrue(tools.getDocumentSummary(name).getSummary().contains("旧条款"));
                storage.publish(original, DocumentStorageService.Audience.ALL);
                storage.restore(name, restrictedRevision);
                assertEquals(DocumentStorageService.Audience.HR, storage.history().getFirst().audience());
                storage.publish(original, DocumentStorageService.Audience.FINANCE);
                storage.restore(name, restrictedRevision);
                assertEquals(DocumentStorageService.Audience.ADMIN, storage.history().getFirst().audience());
                CurrentUserContext.clear();
                assertFalse(tools.listKnowledgeBaseDocuments().contains(name));
                assertFalse(search.documentNames().contains(name));
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }

    private HrDirectorySync.Profile employee(String id, String department, String manager) {
        return new HrDirectorySync.Profile(id,"测试",department,"研发","","",LocalDate.of(2020,1,1),manager);
    }

    @Test
    void orderedDeliveryAndReconciliation() {
        var json = new ObjectMapper().findAndRegisterModules();
        var sync = new HrDirectorySync(db, json);
        login("HR");
        assertThrows(ForbiddenException.class, () -> new HrSyncController(sync).recent());
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var a = employee("SYNC1","研发","SYNC2");
            var b = employee("SYNC2","研发","");
            var batch = new HrDirectorySync.Batch(1, List.of(a,b));
            assertEquals(2, sync.process(batch,true,"test").inserted());
            assertTrue(sync.recent().isEmpty());
            assertEquals("APPLIED",sync.process(batch,false,"test").status());
            assertEquals("REPLAY",sync.process(batch,false,"test").status());
            assertThrows(IllegalStateException.class, () -> sync.process(new HrDirectorySync.Batch(1,List.of(b)),false,"test"));
            assertThrows(IllegalArgumentException.class, () -> sync.process(new HrDirectorySync.Batch(2,
                    List.of(employee("SYNC2","研发","SYNC1"))),false,"test"));
            var inbox = new HrSyncInbox(folder.toString(), sync, json);
            try {
                var file = folder.resolve("000000000000000002.json");
                Files.writeString(file,"{");
                inbox.poll();
                assertTrue(Files.exists(file));
                json.writeValue(file.toFile(),new HrDirectorySync.Batch(2,List.of(employee("SYNC1","财务",""),b)));
                inbox.poll();
                assertFalse(Files.exists(file));
                assertEquals(1, sync.recent().getFirst().updated());
                assertEquals(1, sync.recent().getFirst().unchanged());
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM employee_managers WHERE employee_id='SYNC1'",Integer.class));
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }
}
