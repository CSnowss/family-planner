package com.familyplanner.family;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AuthFlowIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private String register(String email) throws Exception {
        String body = """
                {"familyName":"Smiths","name":"Pat","email":"%s","password":"password123","color":"#112233"}
                """.formatted(email);
        String res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.member.role").value("PARENT"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("token").asText();
    }

    @Test
    void parentCanAddChildAndChildCannotAddMembers() throws Exception {
        String parentToken = register("pat@example.com");

        String child = """
                {"name":"Kid","email":"kid@example.com","password":"password123","role":"CHILD","color":"#00ff00"}
                """;
        mvc.perform(post("/api/family/members").header("Authorization", "Bearer " + parentToken)
                        .contentType(MediaType.APPLICATION_JSON).content(child))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/family").header("Authorization", "Bearer " + parentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(2));

        String login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"kid@example.com\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String childToken = json.readTree(login).get("token").asText();

        mvc.perform(post("/api/family/members").header("Authorization", "Bearer " + childToken)
                        .contentType(MediaType.APPLICATION_JSON).content(child.replace("kid@", "kid2@")))
                .andExpect(status().isForbidden());
    }

    @Test
    void parentManagesMembersAndGuardsHold() throws Exception {
        var parent = json.readTree(registerRaw("mgr@example.com"));
        String pt = parent.get("token").asText();
        String parentId = parent.get("member").get("id").asText();

        String childId = addMember(pt, "kid3@example.com", "CHILD");
        String childToken = loginToken("kid3@example.com", "password123");

        // parent edits child
        mvc.perform(patch("/api/family/members/" + childId).header("Authorization", "Bearer " + pt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kiddo\",\"color\":\"#abcdef\",\"email\":\"kid3b@example.com\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Kiddo"));

        // child edits own color, but not role/email, and not others
        mvc.perform(patch("/api/family/members/" + childId).header("Authorization", "Bearer " + childToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"color\":\"#123456\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.color").value("#123456"));
        mvc.perform(patch("/api/family/members/" + childId).header("Authorization", "Bearer " + childToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"PARENT\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/family/members/" + parentId).header("Authorization", "Bearer " + childToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"color\":\"#123456\"}"))
                .andExpect(status().isForbidden());

        // email conflict
        mvc.perform(patch("/api/family/members/" + childId).header("Authorization", "Bearer " + pt)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"MGR@example.com\"}"))
                .andExpect(status().isConflict());

        // last-parent and self guards
        mvc.perform(patch("/api/family/members/" + parentId).header("Authorization", "Bearer " + pt)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"CHILD\"}"))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/family/members/" + parentId).header("Authorization", "Bearer " + pt))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/family/members/" + childId).header("Authorization", "Bearer " + childToken))
                .andExpect(status().isForbidden());

        // password reset
        mvc.perform(post("/api/family/members/" + childId + "/password").header("Authorization", "Bearer " + pt)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"newpassword1\"}"))
                .andExpect(status().isNoContent());
        loginToken("kid3b@example.com", "newpassword1");

        // removal: hidden, token dead, login blocked, email reusable
        mvc.perform(delete("/api/family/members/" + childId).header("Authorization", "Bearer " + pt))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/family").header("Authorization", "Bearer " + pt))
                .andExpect(jsonPath("$.members.length()").value(1));
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + childToken))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"kid3b@example.com\",\"password\":\"newpassword1\"}"))
                .andExpect(status().isUnauthorized());
        addMember(pt, "kid3b@example.com", "CHILD");
    }

    private String registerRaw(String email) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"familyName\":\"F\",\"name\":\"Pat\",\"email\":\"" + email
                                + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private String addMember(String token, String email, String role) throws Exception {
        String res = mvc.perform(post("/api/family/members").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kid\",\"email\":\"" + email + "\",\"password\":\"password123\",\"role\":\""
                                + role + "\",\"color\":\"#00ff00\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asText();
    }

    private String loginToken(String email, String password) throws Exception {
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("token").asText();
    }

    @Test
    void rejectsUnauthenticatedBadLoginAndDuplicateEmail() throws Exception {
        mvc.perform(get("/api/family")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\",\"password\":\"password123\"}"))
                .andExpect(status().isUnauthorized());

        register("dup@example.com");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"familyName\":\"X\",\"name\":\"Y\",\"email\":\"DUP@example.com\",\"password\":\"password123\"}"))
                .andExpect(status().isConflict());
    }
}
