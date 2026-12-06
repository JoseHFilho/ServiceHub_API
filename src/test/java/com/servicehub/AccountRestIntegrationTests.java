package com.servicehub;

import com.jayway.jsonpath.JsonPath;
import com.servicehub.model.ServiceCategory;
import com.servicehub.model.ServiceOffering;
import com.servicehub.model.ServiceRequest;
import com.servicehub.model.ServiceRequestStatus;
import com.servicehub.model.User;
import com.servicehub.model.UserRole;
import com.servicehub.repository.ServiceOfferingRepository;
import com.servicehub.repository.ServiceRequestRepository;
import com.servicehub.repository.UserRepository;
import com.servicehub.security.PasswordHashService;
import com.servicehub.service.AdminBootstrap;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:servicehub-accounts;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
@Tag("web")
class AccountRestIntegrationTests extends JwtTestSupport {
    private static final String PASSWORD = "Senha123";
    private static final String HASH = new PasswordHashService().hash(PASSWORD);

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordHashService passwords;
    @Autowired ServiceOfferingRepository services;
    @Autowired ServiceRequestRepository requests;
    @Autowired com.servicehub.service.UserService userService;
    @Autowired JdbcTemplate jdbc;
    @Autowired Validator validator;

    @Test
    @DisplayName("RN01 — e-mail normalizado é único pela v1")
    void normalizedEmailIsUnique() throws Exception {
        mvc.perform(register(" CLIENTE@SERVICEHUB.TEST ", "CLIENT", PASSWORD))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value("cliente@servicehub.test"));
        mvc.perform(register("cliente@servicehub.test", "PROVIDER", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:servicehub:problem:email-already-exists"));
    }

    @Test
    @DisplayName("RN02 — a senha é BCrypt e nunca aparece nas respostas de conta")
    void accountResponsesDoNotExposeTheStoredBcryptHash() throws Exception {
        String email = email();
        var registration = mvc.perform(register(email, "PROVIDER", PASSWORD))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("PROVIDER"))
                .andExpect(jsonPath("$.password").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath())
                .andReturn().getResponse();
        User user = users.findByEmail(email).orElseThrow();
        assertThat(registration.getHeader("Location")).isEqualTo("/api/v1/users/" + user.getId());
        assertThat(user.getPasswordHash()).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, user.getPasswordHash())).isTrue();

        var login = mvc.perform(login(email)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty()).andReturn().getResponse();
        String authorization = "Bearer " + JsonPath.read(login.getContentAsString(), "$.accessToken");
        mvc.perform(get("/api/v1/auth/me").header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getId()))
                .andExpect(jsonPath("$.password").doesNotHaveJsonPath()).andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath());

        mvc.perform(put("/api/v1/users/{id}", user.getId()).header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "fullName", "Nome Atualizado", "phone", "62999990000", "bio", "<b>Eletricista</b>",
                        "avatarUrl", "https://example.com/avatar.png", "password", "Senha999", "email", "outro@example.com",
                        "role", "ADMIN", "active", false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Nome Atualizado"))
                .andExpect(jsonPath("$.phone").value("62999990000"))
                .andExpect(jsonPath("$.avatarUrl").value("https://example.com/avatar.png"))
                .andExpect(jsonPath("$.bio").value("&lt;b&gt;Eletricista&lt;/b&gt;"))
                .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.role").value("PROVIDER"))
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.updatedAt").exists())
                .andExpect(jsonPath("$.password").doesNotHaveJsonPath()).andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath());
        assertThat(passwords.matches(PASSWORD, users.findById(user.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("RN03 — só CLIENT e PROVIDER se cadastram e só ADMIN altera papéis")
    void onlyAnAdministratorCanChangeTheRegistrationRole() throws Exception {
        mvc.perform(register(email(), "ADMIN", PASSWORD)).andExpect(status().isBadRequest());
        mvc.perform(register(email(), "PROVIDER", "senha123")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"));
        mvc.perform(register(email(), "CLIENT", PASSWORD)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CLIENT"));
        User client = fixture(UserRole.CLIENT);
        User admin = fixture(UserRole.ADMIN);
        mvc.perform(role(client.getId(), "PROVIDER").with(bearer(client.getEmail(), PASSWORD)))
                .andExpect(status().isForbidden());
        mvc.perform(role(client.getId(), "PROVIDER").with(bearer(admin.getEmail(), PASSWORD)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("PROVIDER"));
    }

    @Test
    void anAdministratorCannotRemoveTheirOwnRoleOrDeactivateTheirAccount() throws Exception {
        User admin = fixture(UserRole.ADMIN);
        var token = bearer(admin.getEmail(), PASSWORD);
        mvc.perform(role(admin.getId(), "CLIENT").with(token)).andExpect(status().isConflict());
        mvc.perform(activation(admin.getId(), false).with(token)).andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/users/{id}", admin.getId()).with(token)).andExpect(status().isConflict());
        assertThat(users.countByRoleAndActiveTrue(UserRole.ADMIN)).isEqualTo(1);

        fixture(UserRole.ADMIN);
        mvc.perform(role(admin.getId(), "CLIENT").with(token)).andExpect(status().isConflict());
        mvc.perform(activation(admin.getId(), false).with(token)).andExpect(status().isConflict());
    }

    @Test
    void activationRequiresAJsonBoolean() throws Exception {
        User user = fixture(UserRole.CLIENT);
        var token = bearer(fixture(UserRole.ADMIN).getEmail(), PASSWORD);
        for (String body : new String[]{"{}", "{\"active\":\"false\"}", "{\"active\":0}"}) {
            mvc.perform(patch("/api/v1/users/{id}/active", user.getId()).with(token)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("active"));
        }
        assertThat(users.findById(user.getId()).orElseThrow().isActive()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ServiceRequestStatus.class, names = {"PENDING", "ACCEPTED", "IN_PROGRESS"})
    @DisplayName("RN10 — ordens abertas impedem exclusão ou desativação de ambos os participantes")
    void neitherParticipantMayBeDeactivatedDuringAnOpenOrder(ServiceRequestStatus status) throws Exception {
        User client = fixture(UserRole.CLIENT);
        User provider = fixture(UserRole.PROVIDER);
        var request = new ServiceRequest();
        request.setStatus(status);
        request.setClient(client);
        request.setService(offering(provider));
        request.setTotalPrice(request.getService().getPrice());
        requests.saveAndFlush(request);

        var adminToken = bearer(fixture(UserRole.ADMIN).getEmail(), PASSWORD);
        for (Long id : new Long[]{client.getId(), provider.getId()}) {
            mvc.perform(activation(id, false).with(adminToken)).andExpect(status().isConflict());
            mvc.perform(delete("/api/v1/users/{id}", id).with(adminToken)).andExpect(status().isConflict());
        }
    }

    @Test
    @DisplayName("RN11 — desativação oculta serviços e revoga tokens mesmo após reativação")
    void deactivationRevokesTokensAndDisablesOfferings() throws Exception {
        User provider = fixture(UserRole.PROVIDER);
        var service = offering(provider);
        var providerToken = bearer(provider.getEmail(), PASSWORD);
        var adminToken = bearer(fixture(UserRole.ADMIN).getEmail(), PASSWORD);

        mvc.perform(activation(provider.getId(), false).with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        assertThat(services.findById(service.getId()).orElseThrow().isActive()).isFalse();
        mvc.perform(login(provider.getEmail())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").with(providerToken)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/users/{id}", provider.getId()).with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

        mvc.perform(activation(provider.getId(), true).with(adminToken)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/me").with(providerToken)).andExpect(status().isUnauthorized());
        mvc.perform(login(provider.getEmail())).andExpect(status().isOk());

        mvc.perform(delete("/api/v1/users/{id}", provider.getId()).with(adminToken))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(users.findById(provider.getId()).orElseThrow().isActive()).isFalse();
    }

    @Test
    @DisplayName("RN13 — perfil da v1 só é visível ao titular e a ADMIN")
    void profilesAreVisibleOnlyToTheirOwnerAndAdministrators() throws Exception {
        User client = fixture(UserRole.CLIENT);
        User provider = fixture(UserRole.PROVIDER);
        var clientToken = bearer(client.getEmail(), PASSWORD);
        mvc.perform(get("/api/v1/users/{id}", provider.getId()).with(clientToken)).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/users/{id}", provider.getId()).with(clientToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Outro Nome\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/users/{id}", client.getId()).with(clientToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/users/{id}", client.getId()).with(clientToken)).andExpect(status().isOk());

        var adminToken = bearer(fixture(UserRole.ADMIN).getEmail(), PASSWORD);
        mvc.perform(get("/api/v1/users/{id}", client.getId()).with(adminToken)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/users").param("size", "500").param("sort", "id,asc").with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.size").value(100))
                .andExpect(jsonPath("$.page.number").value(0)).andExpect(jsonPath("$.content[0].id").value(client.getId()));
        mvc.perform(get("/api/v1/users").param("sort", "passwordHash,asc").with(adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bootstrapCreatesAnAdministratorOnceAndDoesNotReplaceTheirPassword() throws Exception {
        String firstEmail = email();
        new AdminBootstrap(userService, jdbc, validator, firstEmail, PASSWORD, "Admin Inicial").run(null);
        var admin = users.findByEmail(firstEmail).orElseThrow();
        assertThat(admin.getRole()).isEqualTo(UserRole.ADMIN);
        mvc.perform(login(firstEmail)).andExpect(status().isOk());

        String anotherEmail = email();
        new AdminBootstrap(userService, jdbc, validator, anotherEmail, "Senha456", "Outro Admin").run(null);
        assertThat(users.findByEmail(anotherEmail)).isEmpty();
        assertThat(users.countByRoleAndActiveTrue(UserRole.ADMIN)).isEqualTo(1);
        assertThat(passwords.matches(PASSWORD, admin.getPasswordHash())).isTrue();
    }

    private MockHttpServletRequestBuilder register(String email, String role, String password) {
        return post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("fullName", "Conta Testada", "email", email, "role", role, "password", password)));
    }

    private MockHttpServletRequestBuilder login(String email) {
        return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)));
    }

    private MockHttpServletRequestBuilder role(Long id, String role) {
        return patch("/api/v1/users/{id}/role", id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", role)));
    }

    private MockHttpServletRequestBuilder activation(Long id, boolean active) {
        return patch("/api/v1/users/{id}/active", id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("active", active)));
    }

    private User fixture(UserRole role) {
        var user = new User();
        user.setFullName("Conta de Teste");
        user.setEmail(email());
        user.setRole(role);
        user.setPasswordHash(HASH);
        return users.saveAndFlush(user);
    }

    private String email() {
        return UUID.randomUUID() + "@accounts.test";
    }

    private ServiceOffering offering(User user) {
        var service = new ServiceOffering();
        service.setProvider(user);
        service.setTitle("Serviço de Teste");
        service.setPrice(new BigDecimal("150.00"));
        service.setCategory(ServiceCategory.LIMPEZA);
        return services.saveAndFlush(service);
    }
}
