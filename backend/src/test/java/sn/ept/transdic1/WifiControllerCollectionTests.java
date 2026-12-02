package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ControllerRequest;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ControllerResponse;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.PassReport;
import sn.ept.transdic1.collection.port.HypervisorSourceException.Reason;
import sn.ept.transdic1.collection.port.WifiControllerException;
import sn.ept.transdic1.collection.port.WifiControllerInventory;
import sn.ept.transdic1.collection.port.WifiControllerInventory.AccessPoint;
import sn.ept.transdic1.collection.probe.ProbeTargetGuard;
import sn.ept.transdic1.collection.service.WifiControllerCollectionService;
import sn.ept.transdic1.collection.service.WifiControllerConfigService;
import sn.ept.transdic1.collection.wifi.UnifiControllerSource;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.common.secret.SecretResolver;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.domain.WifiControllerKind;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;

/** Contrôleur Wi-Fi : configuration et passage de collecte (ADR 0062, lot 2). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WifiControllerCollectionTests {
  @Autowired private WifiControllerConfigService config;
  @Autowired private WifiControllerCollectionService collection;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;
  @MockitoBean private UnifiControllerSource unifi;
  @MockitoBean private ProbeTargetGuard guard;
  @MockitoBean private SecretResolver secrets;
  @MockitoBean private SiteScope scope;

  private Site site;
  private int counter;

  @BeforeEach
  void setUp() {
    when(scope.restriction()).thenReturn(Optional.empty());
    when(unifi.kind()).thenReturn(WifiControllerKind.UNIFI);
    when(secrets.resolve(any())).thenReturn("cle-0123456789");
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.save(new Site("WC-" + unique, "Site contrôleur " + unique));
  }

  private Equipment equipment(EquipmentType type, String mac) {
    counter++;
    var e =
        new Equipment(
            "WC-" + UUID.randomUUID().toString().substring(0, 8),
            "Équipement " + counter,
            "198.51.100." + (10 + counter),
            type,
            EquipmentStatus.UP,
            site);
    e.setMacAddress(mac);
    return equipments.saveAndFlush(e);
  }

  private ControllerRequest request(String readRef, String restartRef, UUID equipmentId) {
    return new ControllerRequest(
        "UniFi campus",
        site.getId(),
        WifiControllerKind.UNIFI,
        "https://unifi.campus.test",
        "default",
        readRef,
        restartRef,
        null,
        equipmentId,
        null,
        120,
        true,
        false);
  }

  private static AccessPoint ap(String mac, String ip, boolean connected, String... bssids) {
    return new AccessPoint(
        mac, ip, "Borne " + mac, connected, 12, 40.0, 20.0, 3600L, 95.0, List.of(bssids));
  }

  private int count(String sql, Object... args) {
    Integer n = jdbc.queryForObject(sql, Integer.class, args);
    return n == null ? 0 : n;
  }

  private double latest(UUID equipmentId, String key) {
    return jdbc.queryForObject(
        "SELECT metric_value FROM metric WHERE equipment_id = ? AND metric_key = ?"
            + " ORDER BY collected_at DESC LIMIT 1",
        Double.class,
        equipmentId,
        key);
  }

  private int activeCollectionAlerts(UUID equipmentId) {
    return count(
        "SELECT count(*) FROM alert WHERE equipment_id = ? AND type = 'COLLECTION'"
            + " AND state IN ('OPEN', 'IN_PROGRESS')",
        equipmentId);
  }

  @Test
  void keysMustBeEnvReferencesAndDistinct() {
    assertThatThrownBy(() -> config.create(request("ma-cle-en-clair", null, null)))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    assertThatThrownBy(() -> config.create(request("env:UNIFI_KEY", "env:UNIFI_KEY", null)))
        .isInstanceOf(ResponseStatusException.class);
    ControllerResponse created =
        config.create(request("env:UNIFI_READ", "env:UNIFI_RESTART", null));
    assertThat(created.readTokenRef()).isEqualTo("env:UNIFI_READ");
    assertThat(created.intervalSeconds()).isEqualTo(120);
  }

  @Test
  void plainHttpRefused() {
    var bad =
        new ControllerRequest(
            "UniFi",
            site.getId(),
            WifiControllerKind.UNIFI,
            "http://unifi.campus.test",
            null,
            "env:UNIFI_READ",
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> config.create(bad)).isInstanceOf(ResponseStatusException.class);
  }

  @Test
  void matchesByMacMeasuresAndRecordsBssids() throws Exception {
    Equipment borne = equipment(EquipmentType.WIFI_ACCESS_POINT, "aa:bb:cc:00:11:00");
    UUID id = config.create(request("env:UNIFI_READ", null, null)).id();
    when(unifi.read(any()))
        .thenReturn(
            new WifiControllerInventory(
                List.of(ap("aa:bb:cc:00:11:00", "10.0.0.20", true, "aa:bb:cc:00:11:01"))));

    PassReport report = collection.pass(id);

    assertThat(report.ok()).isTrue();
    assertThat(report.matched()).isEqualTo(1);
    assertThat(latest(borne.getId(), "ap.connected")).isEqualTo(100.0);
    assertThat(latest(borne.getId(), "ap.clients")).isEqualTo(12.0);
    assertThat(latest(borne.getId(), "ap.channel.util.2g")).isEqualTo(40.0);
    assertThat(
            count(
                "SELECT count(*) FROM wifi_ap_bssid WHERE bssid = ? AND equipment_id = ?",
                "aa:bb:cc:00:11:01",
                borne.getId()))
        .isEqualTo(1);
  }

  @Test
  void matchesByAddressThenLearnsMac() throws Exception {
    Equipment borne = equipment(EquipmentType.WIFI_ACCESS_POINT, null);
    UUID id = config.create(request("env:UNIFI_READ", null, null)).id();
    when(unifi.read(any()))
        .thenReturn(
            new WifiControllerInventory(
                List.of(ap("aa:bb:cc:00:22:00", borne.getManagementAddress(), true))));

    assertThat(collection.pass(id).matched()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT mac_address FROM equipment WHERE id = ?", String.class, borne.getId()))
        .isEqualTo("aa:bb:cc:00:22:00");
  }

  @Test
  void unknownAccessPointIsProposedNotCreated() throws Exception {
    UUID id = config.create(request("env:UNIFI_READ", null, null)).id();
    int before = count("SELECT count(*) FROM equipment");
    when(unifi.read(any()))
        .thenReturn(
            new WifiControllerInventory(List.of(ap("aa:bb:cc:00:33:00", "10.0.0.33", true))));

    PassReport report = collection.pass(id);

    assertThat(report.proposed()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM equipment")).isEqualTo(before);
    assertThat(config.proposals(id))
        .singleElement()
        .extracting("mac")
        .isEqualTo("aa:bb:cc:00:33:00");
  }

  @Test
  void disconnectedAccessPointOpensCollectionAlert() throws Exception {
    Equipment borne = equipment(EquipmentType.WIFI_ACCESS_POINT, "aa:bb:cc:00:44:00");
    UUID id = config.create(request("env:UNIFI_READ", null, null)).id();
    when(unifi.read(any()))
        .thenReturn(
            new WifiControllerInventory(List.of(ap("aa:bb:cc:00:44:00", "10.0.0.44", false))));

    PassReport report = collection.pass(id);

    assertThat(report.disconnected()).isEqualTo(1);
    assertThat(latest(borne.getId(), "ap.connected")).isEqualTo(0.0);
    assertThat(activeCollectionAlerts(borne.getId())).isEqualTo(1);
  }

  @Test
  void unreachableControllerAlertsOnlyItsOwnEquipmentAfterThreshold() throws Exception {
    Equipment controller = equipment(EquipmentType.SERVER, null);
    Equipment borne = equipment(EquipmentType.WIFI_ACCESS_POINT, "aa:bb:cc:00:55:00");
    UUID id = config.create(request("env:UNIFI_READ", null, controller.getId())).id();
    when(unifi.read(any()))
        .thenThrow(new WifiControllerException(Reason.UNREACHABLE, "unifi injoignable"));

    collection.pass(id);
    collection.pass(id);
    assertThat(activeCollectionAlerts(controller.getId())).isZero();
    PassReport third = collection.pass(id);

    assertThat(third.ok()).isFalse();
    assertThat(config.get(id).consecutiveFailures()).isEqualTo(3);
    assertThat(activeCollectionAlerts(controller.getId())).isEqualTo(1);
    assertThat(activeCollectionAlerts(borne.getId())).isZero();
  }

  @Test
  void refusedKeyNeverAlerts() throws Exception {
    Equipment controller = equipment(EquipmentType.SERVER, null);
    UUID id = config.create(request("env:UNIFI_READ", null, controller.getId())).id();
    when(unifi.read(any()))
        .thenThrow(new WifiControllerException(Reason.AUTH_REFUSED, "clé refusée"));

    for (int i = 0; i < 4; i++) {
      collection.pass(id);
    }

    assertThat(activeCollectionAlerts(controller.getId())).isZero();
    assertThat(config.get(id).lastError()).contains("clé refusée");
  }
}
