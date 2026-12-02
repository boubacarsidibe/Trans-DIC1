package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.deployment.domain.Wave;
import sn.ept.transdic1.deployment.github.WorkflowGateway;
import sn.ept.transdic1.security.domain.AppUser;
import sn.ept.transdic1.security.domain.Role;
import sn.ept.transdic1.security.repository.UserRepository;

/**
 * Déploiement de l'agent par GitHub Actions : la plateforme lance le workflow et lit ses dernières
 * exécutions, rien de plus. Seul un administrateur le fait, et chaque lancement est tracé.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AgentDeploymentApiTests {
  private static final String PASSWORD = "Mot-de-passe-test-123";
  private static final String BASE = "/api/v1/deploiement/agent";

  @Autowired private MockMvc mockMvc;
  @Autowired private UserRepository users;
  @Autowired private PasswordEncoder encoder;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private jakarta.persistence.EntityManager em;

  @MockitoBean private WorkflowGateway gateway;

  private final String suffix = UUID.randomUUID().toString().substring(0, 8);
  private String admin;
  private String operator;

  @BeforeEach
  void data() throws Exception {
    users.saveAndFlush(user("dep-adm-", Role.ADMIN));
    users.saveAndFlush(user("dep-noc-", Role.NOC_OPERATOR));
    admin = login("dep-adm-" + suffix);
    operator = login("dep-noc-" + suffix);
    when(gateway.configured()).thenReturn(true);
    when(gateway.repository()).thenReturn("ept/trans-dic1");
    when(gateway.workflow()).thenReturn("deployer-agent.yml");
  }

  @Test
  void unAdministrateurLanceUneVagueEtLeLancementEstTrace() throws Exception {
    call(post(BASE + "/vagues").content("{\"wave\":\"CANARI\",\"version\":\"2.3.0\"}"), admin)
        .andExpect(status().isAccepted());

    verify(gateway).dispatch(Wave.CANARI, "2.3.0");
    em.flush();
    String details =
        jdbc.queryForObject(
            "SELECT details_sanitized FROM audit_entry WHERE action = 'AGENT_DEPLOY_REQUESTED'"
                + " AND username = ? ORDER BY performed_at DESC LIMIT 1",
            String.class,
            "dep-adm-" + suffix);
    assertThat(details).contains("CANARI").contains("2.3.0");
  }

  @Test
  void laVersionEstFacultative() throws Exception {
    call(post(BASE + "/vagues").content("{\"wave\":\"SIMULATION\"}"), admin)
        .andExpect(status().isAccepted());

    verify(gateway).dispatch(Wave.SIMULATION, null);
  }

  @Test
  void laProductionNeSeLancePasDepuisLaPlateformeParDefaut() throws Exception {
    call(post(BASE + "/vagues").content("{\"wave\":\"PRODUCTION\"}"), admin)
        .andExpect(status().isConflict())
        .andExpect(
            jsonPath("$.error")
                .value(
                    "La vague production ne se lance pas depuis la plateforme : GitHub n'impose"
                        + " pas de relecteur sur ce dépôt. Lancez-la à la main dans GitHub"
                        + " (Actions > Déployer l'agent)."));

    verify(gateway, never()).dispatch(any(), any());
  }

  @Test
  void toutAutreRoleEstRefuseEtRienNEstLance() throws Exception {
    call(post(BASE + "/vagues").content("{\"wave\":\"PRODUCTION\"}"), operator)
        .andExpect(status().isForbidden());
    call(get(BASE), operator).andExpect(status().isForbidden());

    verify(gateway, never()).dispatch(any(), any());
  }

  @Test
  void uneVagueOuUneVersionInvalideEstRefusee() throws Exception {
    call(post(BASE + "/vagues").content("{\"wave\":\"TOUT\"}"), admin)
        .andExpect(status().isBadRequest());
    call(post(BASE + "/vagues").content("{}"), admin).andExpect(status().isBadRequest());
    call(post(BASE + "/vagues").content("{\"wave\":\"CANARI\",\"version\":\"2.3; rm -rf\"}"), admin)
        .andExpect(status().isBadRequest());

    verify(gateway, never()).dispatch(any(), any());
  }

  @Test
  void sansConfigurationLeLancementEstRefuseEtLEtatLeDit() throws Exception {
    when(gateway.configured()).thenReturn(false);

    call(post(BASE + "/vagues").content("{\"wave\":\"CANARI\"}"), admin)
        .andExpect(status().isConflict());
    call(get(BASE), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(false))
        .andExpect(jsonPath("$.runs.length()").value(0));

    verify(gateway, never()).dispatch(any(), any());
  }

  @Test
  void unRefusDeGithubDevientUneErreurClaireSansDetail() throws Exception {
    doThrow(new IOException("GitHub a répondu 401")).when(gateway).dispatch(eq(Wave.CANARI), any());

    call(post(BASE + "/vagues").content("{\"wave\":\"CANARI\"}"), admin)
        .andExpect(status().isBadGateway())
        .andExpect(
            jsonPath("$.error")
                .value("GitHub a refusé ou n'a pas répondu : le déploiement n'a pas été lancé."));
  }

  @Test
  void l_etatListeLesDernieresExecutionsAvecLeurLienGithub() throws Exception {
    when(gateway.recentRuns())
        .thenReturn(
            List.of(
                new WorkflowGateway.Run(
                    42,
                    "Vague canari",
                    "completed",
                    "success",
                    "https://github.com/ept/trans-dic1/actions/runs/42",
                    Instant.parse("2026-12-01T18:00:00Z"))));

    call(get(BASE), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(true))
        .andExpect(jsonPath("$.repository").value("ept/trans-dic1"))
        .andExpect(jsonPath("$.workflow").value("deployer-agent.yml"))
        .andExpect(jsonPath("$.runs[0].title").value("Vague canari"))
        .andExpect(jsonPath("$.runs[0].conclusion").value("success"))
        .andExpect(
            jsonPath("$.runs[0].url").value("https://github.com/ept/trans-dic1/actions/runs/42"));
  }

  @Test
  void siGithubNeRepondPasLEtatResteLisible() throws Exception {
    when(gateway.recentRuns()).thenThrow(new IOException("GitHub a répondu 502"));

    call(get(BASE), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(true))
        .andExpect(jsonPath("$.runs.length()").value(0))
        .andExpect(
            jsonPath("$.error")
                .value("GitHub n'a pas répondu : les exécutions ne peuvent pas être listées."));
  }

  // ------------------------------------------------------------------ outils

  private AppUser user(String prefix, Role role) {
    return new AppUser(
        prefix + suffix, prefix + suffix + "@example.test", encoder.encode(PASSWORD), role);
  }

  private ResultActions call(MockHttpServletRequestBuilder request, String token) throws Exception {
    return mockMvc.perform(
        request.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON));
  }

  private String login(String username) throws Exception {
    var body =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.accessToken");
  }
}
