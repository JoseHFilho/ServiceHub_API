package com.servicehub;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@org.junit.jupiter.api.Tag("web")
class OpenApiIntegrationTests extends com.servicehub.JwtTestSupport {
    @Autowired
    private WebApplicationContext context;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void servesSwaggerUiAtTheRequiredAddress() throws Exception {
        mockMvc.perform(get("/docs")).andExpect(status().is3xxRedirection());
        String html = mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("Swagger UI");
    }

    @Test
    void documentsEveryBusinessOperationAndPayload() throws Exception {
        String json = mockMvc.perform(get("/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, Map<String, Object>> paths = JsonPath.read(json, "$.paths");
        paths.forEach((path, item) -> item.forEach((method, value) -> {
            if (java.util.Set.of("get", "post", "put", "patch", "delete").contains(method)) {
                Map<?, ?> operation = (Map<?, ?>) value;
                assertThat(operation.get("summary")).as("%s %s summary", method, path).isNotNull();
                assertThat(operation.get("description")).as("%s %s description", method, path).isNotNull();
            }
        }));
        Map<String, String[]> expected = Map.of(
                "/api/users", new String[]{"get", "post"},
                "/api/users/{id}", new String[]{"get", "put", "patch", "delete"},
                "/api/hello", new String[]{"get"},
                "/api/status", new String[]{"get"});
        expected.forEach((path, methods) -> {
            assertThat(paths).containsKey(path);
            for (String method : methods) {
                @SuppressWarnings("unchecked")
                Map<String, Object> operation = (Map<String, Object>) paths.get(path).get(method);
                assertThat(operation).isNotNull();
                assertThat(operation.get("summary").toString()).isNotBlank();
                assertThat(operation.get("description").toString()).isNotBlank();
                assertThat(operation).containsKey("tags");
            }
        });
        assertThat((String) JsonPath.read(json, "$.components.schemas.UserDTO.properties.email.example"))
                .isEqualTo("maria@servicehub.com");
        assertThat((Boolean) JsonPath.read(json, "$.components.schemas.UserDTO.properties.password.writeOnly"))
                .isTrue();
        Map<String, Object> responseFields = JsonPath.read(json, "$.components.schemas.UserResponse.properties");
        assertThat(responseFields).doesNotContainKeys("password", "passwordHash");
        assertThat((Map<String, Object>) JsonPath.read(json, "$.paths['/api/users/{id}'].delete.responses"))
                .containsKeys("204", "404", "409");
    }

    @Test
    void publishesVersionedRoutesAndDocumentsProblemDetail() throws Exception {
        String json = mockMvc.perform(get("/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertResponses(json, "/api/v1/info", "get", "200");
        assertResponses(json, "/api/v1/auth/register", "post", "201", "400", "409");
        assertResponses(json, "/api/v1/auth/login", "post", "200", "400", "401");
        assertResponses(json, "/api/v1/auth/me", "get", "200", "401");
        assertResponses(json, "/api/v1/users", "get", "200", "401", "403");
        assertResponses(json, "/api/v1/users/{id}", "get", "200", "401", "403", "404");
        assertResponses(json, "/api/v1/users/{id}", "put", "200", "400", "401", "403", "404");
        assertResponses(json, "/api/v1/users/{id}", "delete", "204", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/users/{id}/role", "patch", "200", "400", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/users/{id}/active", "patch", "200", "400", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/services", "get", "200");
        assertResponses(json, "/api/v1/services", "post", "201", "400", "401", "403");
        assertResponses(json, "/api/v1/services/{id}", "get", "200", "404");
        assertResponses(json, "/api/v1/services/{id}", "put", "200", "400", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/services/{id}", "delete", "204", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/services/{id}/reviews", "get", "200", "404");
        assertResponses(json, "/api/v1/service-requests", "get", "200", "401");
        assertResponses(json, "/api/v1/service-requests", "post", "201", "400", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/service-requests/{id}", "get", "200", "401", "403", "404");
        assertResponses(json, "/api/v1/service-requests/{id}/status", "patch", "200", "400", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/service-requests/{id}/reviews", "post", "201", "400", "401", "403", "404", "409");
        assertResponses(json, "/api/v1/reviews/{id}", "get", "200", "404");

        String statusPatch = "$.paths['/api/v1/service-requests/{id}/status'].patch";
        assertThat((String) JsonPath.read(json, statusPatch + ".responses['409'].content['application/problem+json'].schema['$ref']"))
                .isEqualTo("#/components/schemas/ProblemDetail");
        assertThat((String) JsonPath.read(json, statusPatch + ".responses['409'].content['application/problem+json'].example.type"))
                .isEqualTo("urn:servicehub:problem:invalid-transition");
        assertThat((Map<String, Object>) JsonPath.read(json, statusPatch + ".security[0]")).containsKey("bearerAuth");
    }

    private void assertResponses(String json, String path, String method, String... codes) {
        Map<String, Object> responses = JsonPath.read(json, "$.paths['" + path + "']." + method + ".responses");
        assertThat(responses).as("%s %s responses", method, path).containsKeys(codes);
    }
}
