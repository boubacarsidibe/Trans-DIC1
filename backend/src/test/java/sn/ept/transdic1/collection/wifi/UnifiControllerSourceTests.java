package sn.ept.transdic1.collection.wifi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sn.ept.transdic1.collection.port.HypervisorSourceException.Reason;
import sn.ept.transdic1.collection.port.WifiControllerEndpoint;
import sn.ept.transdic1.collection.port.WifiControllerException;
import sn.ept.transdic1.collection.port.WifiControllerInventory.AccessPoint;

/**
 * Adaptateur UniFi contre un faux contrôleur HTTPS qui rejoue des réponses enregistrées
 * (src/test/resources/wifi/unifi). Certificat généré au lancement par keytool.
 */
class UnifiControllerSourceTests {
  private static final String READ_KEY = "cle-lecture-0123456789";
  private static final String RESTART_KEY = "cle-redemarrage-0123456789";

  private static HttpsServer server;
  private static String caPem;
  private static URI base;
  private static final Map<String, String[]> replies = new ConcurrentHashMap<>();
  private static final CopyOnWriteArrayList<String> calls = new CopyOnWriteArrayList<>();

  private final UnifiControllerSource source = new UnifiControllerSource();

  @BeforeAll
  static void start() throws Exception {
    Path folder = Files.createTempDirectory("tdic1-unifi-");
    Path store = folder.resolve("unifi.p12");
    Path pem = folder.resolve("unifi.pem");
    String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
    run(
        keytool,
        "-genkeypair",
        "-alias",
        "unifi",
        "-keyalg",
        "EC",
        "-groupname",
        "secp256r1",
        "-dname",
        "CN=127.0.0.1",
        "-ext",
        "SAN=ip:127.0.0.1,dns:localhost",
        "-validity",
        "2",
        "-keystore",
        store.toString(),
        "-storetype",
        "PKCS12",
        "-storepass",
        "changeit",
        "-keypass",
        "changeit");
    run(
        keytool,
        "-exportcert",
        "-rfc",
        "-alias",
        "unifi",
        "-keystore",
        store.toString(),
        "-storepass",
        "changeit",
        "-file",
        pem.toString());
    caPem = Files.readString(pem);
    KeyStore keys = KeyStore.getInstance("PKCS12");
    try (InputStream in = new FileInputStream(store.toFile())) {
      keys.load(in, "changeit".toCharArray());
    }
    KeyManagerFactory managers =
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    managers.init(keys, "changeit".toCharArray());
    SSLContext tls = SSLContext.getInstance("TLS");
    tls.init(managers.getKeyManagers(), null, null);

    server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setHttpsConfigurator(new HttpsConfigurator(tls));
    server.createContext(
        "/",
        exchange -> {
          String body =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          calls.add(
              exchange.getRequestMethod()
                  + " "
                  + exchange.getRequestURI().getPath()
                  + " key="
                  + exchange.getRequestHeaders().getFirst("X-API-KEY")
                  + " body="
                  + body);
          String[] reply =
              replies.getOrDefault(exchange.getRequestURI().getPath(), new String[] {"404", "{}"});
          byte[] bytes = reply[1].getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          try {
            exchange.sendResponseHeaders(Integer.parseInt(reply[0]), bytes.length);
            exchange.getResponseBody().write(bytes);
          } catch (IOException ignored) {
            // client parti
          } finally {
            exchange.close();
          }
        });
    server.start();
    base = URI.create("https://127.0.0.1:" + server.getAddress().getPort());
  }

  @AfterAll
  static void stop() {
    server.stop(0);
  }

  @BeforeEach
  void reset() throws IOException {
    replies.clear();
    calls.clear();
    replies.put(
        "/proxy/network/api/s/default/stat/device",
        new String[] {"200", fixture("stat_device.json")});
    replies.put(
        "/proxy/network/api/s/default/cmd/devmgr", new String[] {"200", fixture("cmd_ok.json")});
  }

  private static void run(String... command) throws Exception {
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (process.waitFor() != 0) {
      throw new IllegalStateException("keytool a échoué : " + output);
    }
  }

  private static String fixture(String name) throws IOException {
    try (InputStream in =
        UnifiControllerSourceTests.class.getResourceAsStream("/wifi/unifi/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static WifiControllerEndpoint endpoint(String restartKey, String pem) {
    return new WifiControllerEndpoint(
        base, "default", READ_KEY, restartKey, pem, Duration.ofSeconds(5));
  }

  @Test
  void readsAccessPointsOnlyWithBssidsAndCounts() throws Exception {
    var inventory = source.read(endpoint(RESTART_KEY, caPem));

    assertThat(inventory.accessPoints()).hasSize(2);
    AccessPoint amphi = inventory.accessPoints().get(0);
    assertThat(amphi.mac()).isEqualTo("aa:bb:cc:00:11:00");
    assertThat(amphi.name()).isEqualTo("Borne amphi 2");
    assertThat(amphi.connected()).isTrue();
    assertThat(amphi.clients()).isEqualTo(37);
    assertThat(amphi.channelUtil2g()).isEqualTo(64.0);
    assertThat(amphi.channelUtil5g()).isEqualTo(21.0);
    assertThat(amphi.uptimeSeconds()).isEqualTo(86400L);
    assertThat(amphi.satisfaction()).isEqualTo(92.0);
    assertThat(amphi.bssids()).containsExactly("aa:bb:cc:00:11:01", "aa:bb:cc:00:11:02");
  }

  @Test
  void disconnectedStateMapsToConnectedFalse() throws Exception {
    AccessPoint biblio = source.read(endpoint(RESTART_KEY, caPem)).accessPoints().get(1);
    assertThat(biblio.connected()).isFalse();
    assertThat(biblio.satisfaction()).isNull();
    assertThat(biblio.uptimeSeconds()).isNull();
    assertThat(biblio.channelUtil5g()).isNull();
  }

  @Test
  void clientTableNeverParsed() throws Exception {
    String everything = source.read(endpoint(RESTART_KEY, caPem)).toString();
    assertThat(everything).doesNotContain("de:ad:be:ef").doesNotContain("telephone-eleve");
  }

  @Test
  void readUsesReadKeyOnly() throws Exception {
    source.read(endpoint(RESTART_KEY, caPem));
    assertThat(calls).singleElement().asString().startsWith("GET").contains("key=" + READ_KEY);
  }

  @Test
  void restartUsesRestartKeyOnly() throws Exception {
    source.restart(endpoint(RESTART_KEY, caPem), "AA-BB-CC-00-11-00");
    assertThat(calls)
        .singleElement()
        .asString()
        .startsWith("POST /proxy/network/api/s/default/cmd/devmgr")
        .contains("key=" + RESTART_KEY)
        .contains("\"cmd\":\"restart\"")
        .contains("\"mac\":\"aa:bb:cc:00:11:00\"");
  }

  @Test
  void missingRestartKeyRefusesRestartWithoutCalling() {
    assertThatThrownBy(() -> source.restart(endpoint(null, caPem), "aa:bb:cc:00:11:00"))
        .isInstanceOfSatisfying(
            WifiControllerException.class,
            e -> assertThat(e.reason()).isEqualTo(Reason.AUTH_REFUSED));
    assertThat(calls).isEmpty();
  }

  @Test
  void unknownCertificateRefused() {
    assertThatThrownBy(() -> source.read(endpoint(RESTART_KEY, null)))
        .isInstanceOfSatisfying(
            WifiControllerException.class,
            e -> assertThat(e.reason()).isEqualTo(Reason.CERTIFICATE_REFUSED));
  }

  @Test
  void refusedKeyIsAConfigurationErrorNotAnOutage() {
    replies.put("/proxy/network/api/s/default/stat/device", new String[] {"401", "{}"});
    assertThatThrownBy(() -> source.read(endpoint(RESTART_KEY, caPem)))
        .isInstanceOfSatisfying(
            WifiControllerException.class,
            e -> {
              assertThat(e.reason()).isEqualTo(Reason.AUTH_REFUSED);
              assertThat(e.meansUnreachable()).isFalse();
            });
  }

  @Test
  void closedPortMeansUnreachable() {
    var closed =
        new WifiControllerEndpoint(
            URI.create("https://127.0.0.1:1"),
            "default",
            READ_KEY,
            null,
            caPem,
            Duration.ofSeconds(2));
    assertThatThrownBy(() -> source.read(closed))
        .isInstanceOfSatisfying(
            WifiControllerException.class, e -> assertThat(e.meansUnreachable()).isTrue());
  }

  @Test
  void oversizedResponseRejected() {
    replies.put(
        "/proxy/network/api/s/default/stat/device",
        new String[] {
          "200",
          "{\"meta\":{\"rc\":\"ok\"},\"data\":\""
              + "x".repeat(UnifiControllerSource.MAX_BODY_BYTES)
              + "\"}"
        });
    assertThatThrownBy(() -> source.read(endpoint(RESTART_KEY, caPem)))
        .isInstanceOfSatisfying(
            WifiControllerException.class,
            e -> assertThat(e.reason()).isEqualTo(Reason.INVALID_RESPONSE));
  }

  @Test
  void invalidSiteNameRefusedWithoutCalling() {
    var bad =
        new WifiControllerEndpoint(base, "../admin", READ_KEY, null, caPem, Duration.ofSeconds(2));
    assertThatThrownBy(() -> source.read(bad)).isInstanceOf(WifiControllerException.class);
    assertThat(calls).isEmpty();
  }

  @Test
  void secretsNeverInToString() {
    assertThat(endpoint(RESTART_KEY, caPem).toString())
        .doesNotContain(READ_KEY)
        .doesNotContain(RESTART_KEY);
  }
}
