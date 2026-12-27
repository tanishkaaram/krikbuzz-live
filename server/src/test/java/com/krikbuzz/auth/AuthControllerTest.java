package com.krikbuzz.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.EmbeddedPostgresTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest extends EmbeddedPostgresTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

    @Test
    void healthEndpointReturnsOk() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void signupIgnoresRoleAndHashesPassword() throws Exception {
        String body = """
                {"email":"fan1@test.com","password":"password123","name":"Fan One","role":"admin"}
                """;
        MvcResult res = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.user.email").value("fan1@test.com"))
                .andExpect(jsonPath("$.user.name").value("Fan One"))
                .andExpect(jsonPath("$.user.role").value("fan"))
                .andReturn();

        User saved = users.findByEmailIgnoreCase("fan1@test.com").orElseThrow();
        assertThat(saved.getRole()).isEqualTo(User.Role.FAN);
        assertThat(saved.getPasswordHash()).isNotEqualTo("password123");
        assertThat(saved.getPasswordHash()).startsWith("$2");

        // Duplicate email rejected with 409
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict());

        // Login works with correct password and fails with wrong password
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"fan1@test.com","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized());

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        String fanToken = json.get("token").asText();

        // Unauthenticated simulate -> 401
        mockMvc.perform(post("/api/matches/demo/simulate"))
                .andExpect(status().isUnauthorized());

        // Fan simulate -> 403
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + fanToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void seededAdminCanLoginAndPassAdminRoleCheck() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@krikbuzz.test","password":"StrongAdminPass123!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.user.role").value("admin"))
                .andReturn();

        String adminToken = objectMapper.readTree(res.getResponse().getContentAsString())
                .get("token").asText();

        // Admin passes SecurityConfig check (endpoint itself is wired in Step 3)
        int statusCode = mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn()
                .getResponse()
                .getStatus();
        assertThat(statusCode).isNotIn(401, 403);
    }
}
