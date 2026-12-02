package sn.ept.transdic1.collection.wifi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;
import org.springframework.stereotype.Component;
import sn.ept.transdic1.collection.hypervisor.ProxmoxHypervisorSource;
import sn.ept.transdic1.collection.port.HypervisorSourceException.Reason;
import sn.ept.transdic1.collection.port.WifiControllerEndpoint;
import sn.ept.transdic1.collection.port.WifiControllerException;
import sn.ept.transdic1.collection.port.WifiControllerInventory;
import sn.ept.transdic1.collection.port.WifiControllerInventory.AccessPoint;
import sn.ept.transdic1.collection.port.WifiControllerSource;
import sn.ept.transdic1.inventory.domain.MacAddresses;
import sn.ept.transdic1.inventory.domain.WifiControllerKind;

/**
 * Adaptateur UniFi Network (ADR 0062) : clé d'API locale dans l'en-tête {@code X-API-KEY}.
 *
 * <p>Lecture : {@code GET /proxy/network/api/s/{site}/stat/device}, seuls les appareils de type
 * {@code uap} (bornes) sont gardés. Redémarrage : {@code POST …/cmd/devmgr} {@code
 * {"cmd":"restart","mac":…}}, avec la clé de redémarrage seulement. Les tables de clients ({@code
 * sta_table}) ne sont jamais lues. Certificat toujours vérifié, redirections jamais suivies,
 * réponse bornée.
 */
@Component
public class UnifiControllerSource implements WifiControllerSource {
  static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
  private static final Pattern SITE = Pattern.compile("[A-Za-z0-9_-]{1,64}");

  private final ObjectMapper json = new ObjectMapper();

  @Override
  public WifiControllerKind kind() {
    return WifiControllerKind.UNIFI;
  }

  @Override
  public WifiControllerInventory read(WifiControllerEndpoint endpoint)
      throws WifiControllerException {
    JsonNode data = call(endpoint, endpoint.readSecret(), "stat/device", null);
    if (!data.isArray()) {
      throw new WifiControllerException(
          Reason.INVALID_RESPONSE, "Réponse du contrôleur illisible : liste d'appareils attendue");
    }
    List<AccessPoint> accessPoints = new ArrayList<>();
    for (JsonNode device : data) {
      if (!"uap".equals(device.path("type").asText())) {
        continue;
      }
      String mac;
      try {
        mac = MacAddresses.normalise(device.path("mac").asText(""));
      } catch (IllegalArgumentException invalid) {
        continue;
      }
      if (mac == null) {
        continue;
      }
      accessPoints.add(
          new AccessPoint(
              mac,
              text(device, "ip"),
              device.hasNonNull("name") ? device.get("name").asText() : mac,
              device.path("state").asInt(0) == 1,
              device.path("num_sta").asInt(0),
              channelUtil(device, "ng"),
              channelUtil(device, "na"),
              device.hasNonNull("uptime") ? device.get("uptime").asLong() : null,
              device.hasNonNull("satisfaction") && device.get("satisfaction").asDouble() >= 0
                  ? device.get("satisfaction").asDouble()
                  : null,
              bssids(device)));
    }
    return new WifiControllerInventory(accessPoints);
  }

  @Override
  public void restart(WifiControllerEndpoint endpoint, String deviceMac)
      throws WifiControllerException {
    if (endpoint.restartSecret() == null || endpoint.restartSecret().isBlank()) {
      throw new WifiControllerException(
          Reason.AUTH_REFUSED, "Aucune clé de redémarrage configurée pour ce contrôleur");
    }
    String mac;
    try {
      mac = MacAddresses.normalise(deviceMac);
    } catch (IllegalArgumentException invalid) {
      mac = null;
    }
    if (mac == null) {
      throw new WifiControllerException(Reason.INVALID_RESPONSE, "Adresse MAC de borne invalide");
    }
    var body = json.createObjectNode().put("cmd", "restart").put("mac", mac);
    call(endpoint, endpoint.restartSecret(), "cmd/devmgr", body.toString());
  }

  // --- Lecture des réponses ---------------------------------------------------------------------

  private static String text(JsonNode node, String field) {
    return node.hasNonNull(field) ? node.get(field).asText() : null;
  }

  /** Occupation du canal d'une radio ({@code ng} = 2,4 GHz, {@code na} = 5 GHz), en %. */
  private static Double channelUtil(JsonNode device, String radio) {
    for (JsonNode stats : device.path("radio_table_stats")) {
      if (radio.equals(stats.path("radio").asText()) && stats.hasNonNull("cu_total")) {
        return Math.max(0.0, Math.min(100.0, stats.get("cu_total").asDouble()));
      }
    }
    return null;
  }

  private static List<String> bssids(JsonNode device) {
    List<String> found = new ArrayList<>();
    for (JsonNode vap : device.path("vap_table")) {
      try {
        String bssid = MacAddresses.normalise(vap.path("bssid").asText(""));
        if (bssid != null && !found.contains(bssid)) {
          found.add(bssid);
        }
      } catch (IllegalArgumentException ignored) {
        // BSSID illisible : la borne reste reconnue par son adresse MAC.
      }
    }
    return found;
  }

  // --- Transport --------------------------------------------------------------------------------

  private JsonNode call(WifiControllerEndpoint endpoint, String secret, String path, String body)
      throws WifiControllerException {
    if (endpoint.site() == null || !SITE.matcher(endpoint.site()).matches()) {
      throw new WifiControllerException(Reason.INVALID_RESPONSE, "Nom de site UniFi invalide");
    }
    if (secret == null || secret.isBlank()) {
      throw new WifiControllerException(Reason.AUTH_REFUSED, "Clé d'API absente");
    }
    String base = endpoint.baseUrl().toString().replaceAll("/+$", "");
    URI uri = URI.create(base + "/proxy/network/api/s/" + endpoint.site() + "/" + path);
    HttpClient client;
    try {
      client =
          HttpClient.newBuilder()
              .version(HttpClient.Version.HTTP_1_1)
              .connectTimeout(endpoint.timeout())
              .followRedirects(HttpClient.Redirect.NEVER)
              .sslContext(ProxmoxHypervisorSource.sslContext(endpoint.caCertificatePem()))
              .build();
    } catch (GeneralSecurityException e) {
      throw new WifiControllerException(
          Reason.CERTIFICATE_REFUSED, "Autorité de certification inutilisable : " + e.getMessage());
    }
    var request =
        HttpRequest.newBuilder(uri)
            .timeout(endpoint.timeout())
            .header("X-API-KEY", secret)
            .header("Accept", "application/json");
    if (body == null) {
      request.GET();
    } else {
      request
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    }
    HttpResponse<InputStream> response;
    try {
      response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    } catch (HttpTimeoutException e) {
      throw new WifiControllerException(Reason.TIMEOUT, "Délai dépassé vers " + uri.getHost(), e);
    } catch (SSLException e) {
      throw new WifiControllerException(
          Reason.CERTIFICATE_REFUSED, "Certificat de " + uri.getHost() + " refusé", e);
    } catch (ConnectException e) {
      throw new WifiControllerException(
          Reason.UNREACHABLE, uri.getHost() + " injoignable (connexion refusée)", e);
    } catch (IOException e) {
      if (isCertificateFailure(e)) {
        throw new WifiControllerException(
            Reason.CERTIFICATE_REFUSED, "Certificat de " + uri.getHost() + " refusé", e);
      }
      throw new WifiControllerException(Reason.UNREACHABLE, uri.getHost() + " injoignable", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new WifiControllerException(Reason.UNREACHABLE, "Appel interrompu", e);
    }
    try (InputStream stream = response.body()) {
      int status = response.statusCode();
      if (status == 401 || status == 403) {
        throw new WifiControllerException(
            Reason.AUTH_REFUSED, "Clé d'API refusée par le contrôleur (HTTP " + status + ")");
      }
      if (status >= 500) {
        throw new WifiControllerException(
            Reason.UNREACHABLE, "Le contrôleur répond HTTP " + status);
      }
      if (status != 200) {
        throw new WifiControllerException(
            Reason.INVALID_RESPONSE, "Réponse HTTP " + status + " inattendue");
      }
      byte[] bytes = stream.readNBytes(MAX_BODY_BYTES + 1);
      if (bytes.length > MAX_BODY_BYTES) {
        throw new WifiControllerException(
            Reason.INVALID_RESPONSE, "Réponse du contrôleur démesurée");
      }
      JsonNode root;
      try {
        root = json.readTree(bytes);
      } catch (IOException e) {
        throw new WifiControllerException(
            Reason.INVALID_RESPONSE, "Réponse du contrôleur illisible (JSON attendu)");
      }
      if (root == null || !"ok".equals(root.path("meta").path("rc").asText())) {
        throw new WifiControllerException(
            Reason.INVALID_RESPONSE, "Le contrôleur a refusé la demande");
      }
      return root.path("data");
    } catch (IOException e) {
      throw new WifiControllerException(
          Reason.UNREACHABLE, "Réponse interrompue de " + uri.getHost(), e);
    }
  }

  private static boolean isCertificateFailure(Throwable error) {
    Throwable current = error;
    while (current != null) {
      if (current instanceof javax.net.ssl.SSLHandshakeException
          || current instanceof java.security.cert.CertificateException) {
        return true;
      }
      current = current.getCause() == current ? null : current.getCause();
    }
    return false;
  }
}
