package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.collection.service.WifiRecoveryNeeded;
import sn.ept.transdic1.collection.service.WifiRecoveryReviewService;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;
import sn.ept.transdic1.inventory.service.WifiReportService;

/** Bilan de reprise du Wi-Fi après un retour de courant (ADR 0062, lot 3). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Import(WifiRecoveryReviewTests.Listener.class)
class WifiRecoveryReviewTests {
  @Autowired private WifiRecoveryReviewService service;
  @Autowired private WifiReportService reports;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private Listener listener;
  @MockitoBean private SiteScope scope;

  /** Retient les demandes de relance publiées par le bilan. */
  @TestConfiguration
  static class Listener {
    final List<WifiRecoveryNeeded> received = new ArrayList<>();

    @EventListener
    void on(WifiRecoveryNeeded event) {
      received.add(event);
    }
  }

  private Site site;
  private Instant detectedAt;
  private int counter;

  @BeforeEach
  void setUp() {
    when(scope.restriction()).thenReturn(Optional.empty());
    listener.received.clear();
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.save(new Site("RV-" + unique, "Site bilan " + unique));
    detectedAt = Instant.now().minus(12, ChronoUnit.MINUTES);
  }

  private Equipment equipment(EquipmentType type, String name, EquipmentStatus status) {
    counter++;
    return equipments.saveAndFlush(
        new Equipment(
            "RV-" + UUID.randomUUID().toString().substring(0, 8),
            name,
            "198.19.0." + (10 + counter),
            type,
            status,
            site));
  }

  private Equipment ap(String name) {
    return equipment(EquipmentType.WIFI_ACCESS_POINT, name, EquipmentStatus.UP);
  }

  private UUID event() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO power_return_event (id, site_id, detected_at, trigger, equipment_count,"
            + " review_due_at) VALUES (?, ?, ?, 'REBOOT_BURST', 3, ?)",
        id,
        site.getId(),
        Timestamp.from(detectedAt),
        Timestamp.from(detectedAt.plus(10, ChronoUnit.MINUTES)));
    return id;
  }

  private void controller(Instant lastSuccess, int failures, UUID equipmentId) {
    jdbc.update(
        "INSERT INTO wifi_controller (id, name, site_id, kind, base_url, read_token_ref,"
            + " equipment_id, last_success_at, consecutive_failures)"
            + " VALUES (?, 'UniFi', ?, 'UNIFI', 'https://unifi.test', 'env:K', ?, ?, ?)",
        UUID.randomUUID(),
        site.getId(),
        equipmentId,
        lastSuccess == null ? null : Timestamp.from(lastSuccess),
        failures);
  }

  private void metric(Equipment e, String key, double value, Instant at) {
    jdbc.update(
        "INSERT INTO metric (equipment_id, metric_key, metric_value, unit, quality, collected_at)"
            + " VALUES (?, ?, ?, 'state', 'GOOD', ?)",
        e.getId(),
        key,
        value,
        Timestamp.from(at));
  }

  private String verdict(UUID reviewId) {
    return jdbc.queryForObject(
        "SELECT verdict FROM wifi_recovery_review WHERE id = ?", String.class, reviewId);
  }

  private int siteAlerts() {
    Integer n =
        jdbc.queryForObject(
            "SELECT count(*) FROM alert a JOIN equipment e ON e.id = a.equipment_id"
                + " WHERE e.site_id = ? AND a.event_rule_id = ? AND a.state = 'OPEN'",
            Integer.class,
            site.getId(),
            WifiRecoveryReviewService.ALERT_RULE_ID);
    return n == null ? 0 : n;
  }

  @Test
  void allBackRecordsReviewWithoutAlertOrPage() {
    Equipment a = ap("Borne A");
    Equipment b = ap("Borne B");
    controller(Instant.now(), 0, null);
    metric(a, "ap.connected", 100, detectedAt.plus(3, ChronoUnit.MINUTES));
    metric(b, "ap.connected", 0, detectedAt.plus(2, ChronoUnit.MINUTES));
    metric(b, "ap.connected", 100, detectedAt.plus(6, ChronoUnit.MINUTES));

    UUID review = service.review(event()).orElseThrow();

    assertThat(verdict(review)).isEqualTo("ALL_BACK");
    assertThat(siteAlerts()).isZero();
    assertThat(listener.received).isEmpty();
    assertThat(service.reviews(site.getId()).getFirst().recoveryMinutes()).isEqualTo(6.0);
    var report = reports.report(site.getId(), detectedAt.minus(1, ChronoUnit.DAYS), Instant.now());
    assertThat(report.powerReturns()).isEqualTo(1);
    assertThat(report.meanRecoveryMinutes()).isEqualTo(6.0);
  }

  @Test
  void silentApsOpenOneSiteAlertWithNames() {
    Equipment a = ap("Borne amphi");
    Equipment b = ap("Borne biblio");
    Equipment c = ap("Borne hall");
    controller(Instant.now(), 0, null);
    metric(a, "ap.connected", 100, detectedAt.plus(3, ChronoUnit.MINUTES));
    metric(b, "ap.connected", 0, detectedAt.plus(3, ChronoUnit.MINUTES));
    // La borne du hall n'est même plus vue par le contrôleur : muette aussi.

    UUID eventId = event();
    UUID review = service.review(eventId).orElseThrow();

    assertThat(verdict(review)).isEqualTo("SOME_SILENT");
    assertThat(siteAlerts()).isEqualTo(1);
    String message =
        jdbc.queryForObject(
            "SELECT a.message FROM alert a JOIN wifi_recovery_review r ON r.alert_id = a.id"
                + " WHERE r.id = ?",
            String.class,
            review);
    assertThat(message).contains("Borne biblio").contains("Borne hall").doesNotContain("amphi");
    assertThat(listener.received)
        .singleElement()
        .satisfies(
            e ->
                assertThat(e.silentAccessPoints()).containsExactlyInAnyOrder(b.getId(), c.getId()));
    // Un seul bilan par retour de courant.
    assertThat(service.review(eventId)).isEmpty();
  }

  @Test
  void controllerDownGivesUnknownNotSilent() {
    ap("Borne A");
    controller(detectedAt.minus(5, ChronoUnit.MINUTES), 4, null);

    UUID review = service.review(event()).orElseThrow();

    assertThat(verdict(review)).isEqualTo("UNKNOWN");
    assertThat(siteAlerts()).isZero();
    assertThat(listener.received).isEmpty();
  }

  @Test
  void withoutControllerUsesIcmp() {
    Equipment a = ap("Borne A");
    Equipment b = ap("Borne B");
    metric(a, "probe.up", 100, detectedAt.plus(4, ChronoUnit.MINUTES));
    metric(b, "probe.up", 0, detectedAt.plus(4, ChronoUnit.MINUTES));

    UUID review = service.review(event()).orElseThrow();

    assertThat(verdict(review)).isEqualTo("SOME_SILENT");
    assertThat(listener.received.getFirst().silentAccessPoints()).containsExactly(b.getId());
  }

  @Test
  void apInMaintenanceIgnored() {
    Equipment a = ap("Borne A");
    equipment(EquipmentType.WIFI_ACCESS_POINT, "Borne en travaux", EquipmentStatus.MAINTENANCE);
    controller(Instant.now(), 0, null);
    metric(a, "ap.connected", 100, detectedAt.plus(1, ChronoUnit.MINUTES));

    UUID review = service.review(event()).orElseThrow();

    assertThat(verdict(review)).isEqualTo("ALL_BACK");
    assertThat(service.reviews(site.getId()).getFirst().accessPoints()).hasSize(1);
  }
}
