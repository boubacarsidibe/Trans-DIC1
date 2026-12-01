package sn.ept.transdic1.deployment.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import sn.ept.transdic1.common.secret.SecretResolver;
import sn.ept.transdic1.deployment.domain.Wave;

/**
 * Client de l'API GitHub Actions. Le jeton est une référence de secret ({@code
 * env:GITHUB_DEPLOY_TOKEN}) résolue à chaque appel : il ne passe jamais par la base, par un journal
 * ni par un message d'erreur, qui ne cite que le code HTTP. Il ne doit porter que le droit «
 * Actions : écriture » sur le seul dépôt du projet.
 */
@Component
public class HttpGitHubActions implements WorkflowGateway {
  private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+");
  private static final Pattern WORKFLOW = Pattern.compile("[A-Za-z0-9_.-]+\\.ya?ml");

  private final SecretResolver secrets;
  private final ObjectMapper json;
  private final String repository;
  private final String workflow;
  private final String ref;
  private final String tokenReference;
  private final String apiUrl;
  private final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(10))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();

  public HttpGitHubActions(
      SecretResolver secrets,
      ObjectMapper json,
      @Value("${deployment.github.repository:}") String repository,
      @Value("${deployment.github.workflow:deployer-agent.yml}") String workflow,
      @Value("${deployment.github.ref:main}") String ref,
      @Value("${deployment.github.token:}") String tokenReference,
      @Value("${deployment.github.api-url:https://api.github.com}") String apiUrl) {
    this.secrets = secrets;
    this.json = json;
    this.repository = repository == null ? "" : repository.trim();
    this.workflow = workflow;
    this.ref = ref;
    this.tokenReference = tokenReference == null ? "" : tokenReference.trim();
    this.apiUrl = apiUrl.replaceAll("/+$", "");
  }

  @Override
  public boolean configured() {
    if (!REPOSITORY.matcher(repository).matches()
        || !WORKFLOW.matcher(workflow).matches()
        || tokenReference.isBlank()) {
      return false;
    }
    try {
      String token = secrets.resolve(tokenReference);
      return token != null && !token.isBlank();
    } catch (RuntimeException e) {
      return false;
    }
  }

  @Override
  public String repository() {
    return repository;
  }

  @Override
  public String workflow() {
    return workflow;
  }

  @Override
  public void dispatch(Wave wave, String version) throws IOException {
    ObjectNode body = json.createObjectNode();
    body.put("ref", ref);
    ObjectNode inputs = body.putObject("inputs");
    inputs.put("wave", wave.workflowValue());
    if (version != null && !version.isBlank()) {
      inputs.put("version", version);
    }
    HttpRequest request =
        request("/actions/workflows/" + workflow + "/dispatches")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
            .build();
    HttpResponse<String> response = send(request);
    if (response.statusCode() != 204) {
      throw new IOException("GitHub a répondu " + response.statusCode());
    }
  }

  @Override
  public List<Run> recentRuns() throws IOException {
    HttpRequest request =
        request("/actions/workflows/" + workflow + "/runs?event=workflow_dispatch&per_page=10")
            .GET()
            .build();
    HttpResponse<String> response = send(request);
    if (response.statusCode() != 200) {
      throw new IOException("GitHub a répondu " + response.statusCode());
    }
    JsonNode root = json.readTree(response.body());
    List<Run> runs = new ArrayList<>();
    for (JsonNode run : root.path("workflow_runs")) {
      String created = run.path("created_at").asText("");
      runs.add(
          new Run(
              run.path("id").asLong(),
              run.path("display_title").asText(""),
              run.path("status").asText(""),
              run.path("conclusion").isNull() || run.path("conclusion").isMissingNode()
                  ? null
                  : run.path("conclusion").asText(),
              run.path("html_url").asText(""),
              created.isBlank() ? null : Instant.parse(created)));
    }
    return runs;
  }

  private HttpRequest.Builder request(String path) {
    String token = secrets.resolve(tokenReference);
    return HttpRequest.newBuilder(URI.create(apiUrl + "/repos/" + repository + path))
        .timeout(Duration.ofSeconds(20))
        .header("Authorization", "Bearer " + token)
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28");
  }

  private HttpResponse<String> send(HttpRequest request) throws IOException {
    try {
      return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Appel à GitHub interrompu");
    }
  }
}
