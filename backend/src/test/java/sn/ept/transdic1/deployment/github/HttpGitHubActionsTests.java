package sn.ept.transdic1.deployment.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import sn.ept.transdic1.common.secret.SecretResolver;
import sn.ept.transdic1.deployment.domain.Wave;

/** Le client GitHub, vérifié contre un faux GitHub local : aucun réseau, aucun vrai jeton. */
class HttpGitHubActionsTests {
  private static final String SECRET = "github_pat_secret-0123456789";

  private HttpServer github;
  private int status = 204;
  private String runsBody = "{\"workflow_runs\":[]}";
  private final CopyOnWriteArrayList<String> seen = new CopyOnWriteArrayList<>();

  @BeforeEach
  void start() throws IOException {
    github = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    github.createContext(
        "/",
        exchange -> {
          String body =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          seen.add(
              exchange.getRequestMethod()
                  + " "
                  + exchange.getRequestURI()
                  + "\nAuthorization: "
                  + exchange.getRequestHeaders().getFirst("Authorization")
                  + "\nAccept: "
                  + exchange.getRequestHeaders().getFirst("Accept")
                  + "\nX-GitHub-Api-Version: "
                  + exchange.getRequestHeaders().getFirst("X-GitHub-Api-Version")
                  + "\n"
                  + body);
          boolean listing = exchange.getRequestURI().getPath().endsWith("/runs");
          byte[] answer = (listing ? runsBody : "").getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(
              listing ? 200 : status, answer.length == 0 ? -1 : answer.length);
          if (answer.length > 0) {
            exchange.getResponseBody().write(answer);
          }
          exchange.close();
        });
    github.start();
  }

  @AfterEach
  void stop() {
    github.stop(0);
  }

  private HttpGitHubActions client(String repository, String tokenReference) {
    var environment = new MockEnvironment().withProperty("GITHUB_DEPLOY_TOKEN", SECRET);
    return new HttpGitHubActions(
        new SecretResolver(environment),
        new ObjectMapper(),
        repository,
        "deployer-agent.yml",
        "main",
        tokenReference,
        "http://127.0.0.1:" + github.getAddress().getPort());
  }

  @Test
  void lanceLeWorkflowAvecLaVagueEtLaVersionSansJamaisExposerLeJeton() throws Exception {
    client("ept/trans-dic1", "env:GITHUB_DEPLOY_TOKEN").dispatch(Wave.CANARI, "2.3.0");

    assertThat(seen).hasSize(1);
    String request = seen.get(0);
    assertThat(request)
        .startsWith("POST /repos/ept/trans-dic1/actions/workflows/deployer-agent.yml/dispatches")
        .contains("Authorization: Bearer " + SECRET)
        .contains("Accept: application/vnd.github+json")
        .contains("X-GitHub-Api-Version: 2022-11-28")
        .contains("\"ref\":\"main\"")
        .contains("\"wave\":\"canari\"")
        .contains("\"version\":\"2.3.0\"");
  }

  @Test
  void laVersionEstFacultative() throws Exception {
    client("ept/trans-dic1", "env:GITHUB_DEPLOY_TOKEN").dispatch(Wave.SIMULATION, null);

    assertThat(seen.get(0)).contains("\"wave\":\"simulation\"").doesNotContain("version");
  }

  @Test
  void litLesDernieresExecutions() throws Exception {
    runsBody =
        "{\"workflow_runs\":[{\"id\":42,\"display_title\":\"Vague canari\","
            + "\"status\":\"completed\",\"conclusion\":\"success\","
            + "\"html_url\":\"https://github.com/ept/trans-dic1/actions/runs/42\","
            + "\"created_at\":\"2026-12-01T18:00:00Z\"},"
            + "{\"id\":43,\"display_title\":\"Vague production\",\"status\":\"waiting\","
            + "\"conclusion\":null,"
            + "\"html_url\":\"https://github.com/ept/trans-dic1/actions/runs/43\","
            + "\"created_at\":\"2026-12-01T19:00:00Z\"}]}";

    var runs = client("ept/trans-dic1", "env:GITHUB_DEPLOY_TOKEN").recentRuns();

    assertThat(seen.get(0))
        .startsWith(
            "GET /repos/ept/trans-dic1/actions/workflows/deployer-agent.yml/runs"
                + "?event=workflow_dispatch&per_page=10");
    assertThat(runs).hasSize(2);
    assertThat(runs.get(0).id()).isEqualTo(42);
    assertThat(runs.get(0).title()).isEqualTo("Vague canari");
    assertThat(runs.get(0).conclusion()).isEqualTo("success");
    assertThat(runs.get(1).conclusion()).isNull();
    assertThat(runs.get(1).status()).isEqualTo("waiting");
  }

  @Test
  void uneErreurDeGithubNeCiteQueLeCodeHttp() {
    status = 401;

    assertThatThrownBy(
            () -> client("ept/trans-dic1", "env:GITHUB_DEPLOY_TOKEN").dispatch(Wave.CANARI, null))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("401")
        .hasMessageNotContaining(SECRET);
  }

  @Test
  void nEstConfigureQueAvecUnDepotEtUnJetonResolu() {
    assertThat(client("ept/trans-dic1", "env:GITHUB_DEPLOY_TOKEN").configured()).isTrue();
    assertThat(client("", "env:GITHUB_DEPLOY_TOKEN").configured()).isFalse();
    assertThat(client("ept/trans-dic1", "").configured()).isFalse();
    assertThat(client("ept/trans-dic1", "env:ABSENT").configured()).isFalse();
    assertThat(client("pas-un-depot", "env:GITHUB_DEPLOY_TOKEN").configured()).isFalse();
  }
}
