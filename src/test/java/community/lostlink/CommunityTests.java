package community.lostlink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:lostlink-test;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class CommunityTests {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;

  private MockHttpSession register(String name, String email) throws Exception {
    MvcResult result = mvc.perform(post("/api/register").contentType("application/json")
      .content("{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"password123\"}"))
      .andExpect(status().isOk()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void reportSaveChatAndResolve() throws Exception {
    MockHttpSession owner = register("Reporter", "reporter@example.com");
    MockHttpSession neighbor = register("Neighbor", "neighbor@example.com");
    MvcResult created = mvc.perform(post("/api/reports").session(owner).contentType("application/json")
      .content("""
        {"title":"Blue backpack","kind":"FOUND","category":"Bags","location":"Station",
         "date":"2020-01-01","description":"Found by the entrance","image":""}
        """)).andExpect(status().isOk()).andReturn();
    MvcResult listing = mvc.perform(get("/api/reports").param("kind", "FOUND").param("category", "Bags"))
      .andExpect(status().isOk()).andReturn();
    JsonNode report = json.readTree(listing.getResponse().getContentAsString()).get(0);
    long id = report.get("id").asLong();
    long ownerId = report.get("ownerId").asLong();
    mvc.perform(post("/api/reports/" + id + "/save").session(neighbor))
      .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));
    mvc.perform(get("/api/saved").session(neighbor))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value(id));
    mvc.perform(post("/api/reports/" + id + "/messages/" + ownerId).session(neighbor)
      .contentType("application/json").content("{\"message\":\"Is it blue?\"}"))
      .andExpect(status().isOk());
    mvc.perform(get("/api/conversations").session(owner))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("Blue backpack"));
    mvc.perform(post("/api/reports/" + id + "/resolve").session(owner))
      .andExpect(status().isOk());
    mvc.perform(get("/api/reports").param("kind", "RESOLVED"))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].resolved").value(true));
  }
}

