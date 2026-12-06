package com.servicehub;

import com.servicehub.model.User;
import com.servicehub.model.UserRole;
import com.servicehub.repository.UserRepository;
import com.servicehub.security.PasswordHashService;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:servicehub-final-contract;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@org.junit.jupiter.api.Tag("web")
class FinalContractWebTests extends JwtTestSupport {
    private static final String ORIGIN = "http://localhost:5173";
    private static final String PASSWORD = "Senha123";

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private PasswordHashService passwordHash;
    @Autowired private MeterRegistry metrics;

    @ParameterizedTest
    @CsvSource({"GET,/api/v1/auth/me", "GET,/api/v1/users", "GET,/api/v1/users/1", "PUT,/api/v1/users/1",
            "DELETE,/api/v1/users/1", "PATCH,/api/v1/users/1/role", "PATCH,/api/v1/users/1/active", "POST,/api/v1/services",
            "PUT,/api/v1/services/1", "DELETE,/api/v1/services/1", "POST,/api/v1/service-requests",
            "GET,/api/v1/service-requests", "GET,/api/v1/service-requests/1", "PATCH,/api/v1/service-requests/1/status",
            "POST,/api/v1/service-requests/1/reviews", "GET,/actuator/metrics", "GET,/actuator/prometheus"})
    void protectedRoutesPromptForBearer(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), path))
                .andExpect(status().isUnauthorized()).andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.type").value("urn:servicehub:problem:unauthorized"));
    }

    @Test
    void corsAndCorrelationCoverPublicCallsPreflightAndSecurityErrors() throws Exception {
        mvc.perform(options("/api/v1/services").header("Origin", ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type, X-Request-Id"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(header().exists("Access-Control-Allow-Methods"))
                .andExpect(header().exists("Access-Control-Allow-Headers"));

        mvc.perform(get("/api/v1/info").header("Origin", ORIGIN).header("X-Request-Id", "banca.42"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OK"))
                .andExpect(header().string("X-Request-Id", "banca.42"));
        String generated = mvc.perform(get("/api/v1/info").header("X-Request-Id", "valor inválido"))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(UUID.fromString(generated).version()).isEqualTo(4);

        mvc.perform(post("/api/v1/services").header("Origin", ORIGIN).header("X-Request-Id", "banca.401"))
                .andExpect(status().isUnauthorized()).andExpect(header().string("X-Request-Id", "banca.401"))
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(header().string("Access-Control-Expose-Headers", "Location, X-Request-Id"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:servicehub:problem:unauthorized"))
                .andExpect(jsonPath("$.instance").value("/api/v1/services")).andExpect(jsonPath("$.timestamp").isString());

        var client = createAccount(UserRole.CLIENT);
        mvc.perform(post("/api/v1/services").with(bearer(client.getEmail(), PASSWORD)).header("Origin", ORIGIN)
                        .header("X-Request-Id", "banca.403").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Instalação elétrica","description":"Um serviço de teste","category":"ELETRICA","price":150}
                                """))
                .andExpect(status().isForbidden()).andExpect(header().string("X-Request-Id", "banca.403"))
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(jsonPath("$.type").value("urn:servicehub:problem:forbidden"));
    }

    @Test
    void validationAndAdmissionFailuresUseProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"fullName":"Pessoa Teste","email":"nao-e-email","password":"Senha123","role":"CLIENT"}
                        """))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("email"));
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"fullName":"Pessoa Teste","email":"pessoa@example.com","password":"Senha123","role":"UNKNOWN"}
                        """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("role"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("CLIENT")));
        mvc.perform(post("/api/v1/auth/register").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("x".repeat(8193)))
                .andExpect(status().isPayloadTooLarge()).andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(jsonPath("$.type").value("urn:servicehub:problem:payload-too-large"));
    }

    @Test
    void reportsOnlyCommittedTransitionsAndRestrictsMetricsToAdmins() throws Exception {
        var provider = createAccount(UserRole.PROVIDER);
        var client = createAccount(UserRole.CLIENT);
        var admin = createAccount(UserRole.ADMIN);
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").with(bearer(client.getEmail(), PASSWORD)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics").with(bearer(admin.getEmail(), PASSWORD)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.names").isArray());

        String serviceLocation = mvc.perform(post("/api/v1/services").with(bearer(provider.getEmail(), PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"title":"Instalação elétrica","description":"Um serviço de teste","category":"ELETRICA","price":150}
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        long serviceId = Long.parseLong(serviceLocation.substring(serviceLocation.lastIndexOf('/') + 1));
        String orderLocation = mvc.perform(post("/api/v1/service-requests").with(bearer(client.getEmail(), PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"serviceId\":" + serviceId + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");

        var accepted = metrics.get("servicehub.requests.transitions").tag("status", "ACCEPTED").counter();
        var completed = metrics.get("servicehub.requests.transitions").tag("status", "COMPLETED").counter();
        double initialAccepted = accepted.count();
        double initialCompleted = completed.count();
        mvc.perform(patch(orderLocation + "/status").with(bearer(provider.getEmail(), PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.type").value("urn:servicehub:problem:invalid-transition"));
        assertThat(completed.count()).isEqualTo(initialCompleted);
        mvc.perform(patch(orderLocation + "/status").with(bearer(provider.getEmail(), PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk());
        assertThat(accepted.count()).isEqualTo(initialAccepted + 1);
    }

    private User createAccount(UserRole role) {
        var user = new User();
        user.setFullName("Pessoa Teste");
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setRole(role);
        user.setPasswordHash(passwordHash.encode(PASSWORD));
        return users.saveAndFlush(user);
    }
}
