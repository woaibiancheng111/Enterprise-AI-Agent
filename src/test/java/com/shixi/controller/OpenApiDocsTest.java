package com.shixi.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.service.AuthService;
import com.shixi.business.service.SchemaMigrationService;
import com.shixi.security.JwtAuthenticationInterceptor;
import com.shixi.security.JwtTokenService;
import com.shixi.security.UnauthorizedException;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:openapi_docs_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=never",
        "spring.ai.mcp.server.enabled=false"
})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
class OpenApiDocsTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private SchemaMigrationService schemaMigrationService;

    @Test
    void openApiDocsArePublicAndValidJson() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        assertTrue(root.has("openapi"), "Response must contain 'openapi' field");
        JsonNode paths = root.path("paths");
        assertTrue(paths.has("/auth/login"), "OpenAPI paths must contain /auth/login");
        assertTrue(paths.has("/enterprise/health"), "OpenAPI paths must contain /enterprise/health");
    }

    @Test
    void openApiGroupDocsArePublicAndValidJson() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs/default"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        assertTrue(root.has("openapi"), "Grouped response must contain 'openapi' field");
        JsonNode paths = root.path("paths");
        assertTrue(paths.has("/auth/login"), "Grouped OpenAPI paths must contain /auth/login");
        assertTrue(paths.has("/enterprise/health"), "Grouped OpenAPI paths must contain /enterprise/health");
    }

    @Test
    void swaggerConfigIsPublicAndValidJson() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        assertTrue(root.has("urls") || root.has("url"), "swagger-config must expose OpenAPI URL(s)");
    }

    @Test
    void knife4jDocHtmlIsPublic() throws Exception {
        mockMvc.perform(get("/doc.html"))
                .andExpect(status().isOk());
    }

    @Test
    void errorDispatchIsAllowedWhileProtectedRequestStillRequiresAuth() {
        JwtAuthenticationInterceptor interceptor = new JwtAuthenticationInterceptor(
                mock(JwtTokenService.class),
                mock(AuthService.class)
        );

        MockHttpServletRequest errorRequest = new MockHttpServletRequest("GET", "/error");
        errorRequest.setDispatcherType(DispatcherType.ERROR);
        assertTrue(interceptor.preHandle(errorRequest, new MockHttpServletResponse(), new Object()));

        MockHttpServletRequest protectedRequest = new MockHttpServletRequest("GET", "/auth/me");
        protectedRequest.setDispatcherType(DispatcherType.REQUEST);
        assertThrows(UnauthorizedException.class,
                () -> interceptor.preHandle(protectedRequest, new MockHttpServletResponse(), new Object()));
    }
}
