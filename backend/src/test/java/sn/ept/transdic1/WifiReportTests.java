package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.dto.WifiDtos.GridCell;
import sn.ept.transdic1.inventory.dto.WifiDtos.Report;
import sn.ept.transdic1.inventory.dto.WifiDtos.ZoneReport;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;
import sn.ept.transdic1.inventory.service.WifiReportService;

/** Bornes Wi-Fi et rapport de la période (ADR 0062, lot 2). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WifiReportTests {
  // Lundi 2 novembre 2026, 10 h à Dakar (UTC).
  private static final Instant MONDAY_10H = Instant.parse("2026-11-02T10:00:00Z");

  @Autowired private WifiReportService service;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;
  @MockitoBean private SiteScope scope;

  private Site site;
  private int counter;

  @BeforeEach
  void setUp() {
    when(scope.restriction()).thenReturn(Optional.empty());
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.save(new Site("WR-" + unique, "Site rapport " + unique));
  }

  private Equipment equipment(EquipmentType type, String zone) {
    counter++;
    var e =
        new Equipment(
            "WR-" + UUID.randomUUID().toString().substring(0, 8),
            "Équipement " + counter,
            "192.0.2." + (10 + counter),
            type,
            EquipmentStatus.UP,
            site);
    e.setZone(zone);
    return equipments.saveAndFlush(e);
  }

  private void measure(Equipment e, String key, double value, Instant at) {
    jdbc.update(
        "INSERT INTO metric (equipment_id, metric_key, metric_value, unit, quality, collected_at)"
            + " VALUES (?, ?, ?, 'state', 'GOOD', ?)",
        e.getId(),
        key,
        value,
        Timestamp.from(at));
  }

  private Report report() {
    return service.report(
        site.getId(), MONDAY_10H.minus(1, ChronoUnit.DAYS), MONDAY_10H.plus(1, ChronoUnit.DAYS));
  }

  @Test
  void reportComputesDowntimeShareFromSensorMeasures() {
    Equipment sensor = equipment(EquipmentType.WIFI_SENSOR, "Amphi 2");
    for (int i = 0; i < 8; i++) {
      Instant at = MONDAY_10H.plus(5L * i, ChronoUnit.MINUTES);
      measure(sensor, "wifi.ok", i == 3 ? 0 : 100, at);
      measure(sensor, "wifi.signal", -60 - i, at);
    }

    ZoneReport zone = report().zones().getFirst();

    assertThat(zone.zone()).isEqualTo("Amphi 2");
    assertThat(zone.samples()).isEqualTo(8);
    assertThat(zone.downtimeShare()).isEqualTo(12.5);
    assertThat(zone.signalMedian()).isEqualTo(-63.5);
  }

  @Test
  void saturationGridHasHourByWeekday() {
    Equipment ap = equipment(EquipmentType.WIFI_ACCESS_POINT, null);
    measure(ap, "ap.clients", 30, MONDAY_10H);
    measure(ap, "ap.clients", 50, MONDAY_10H.plus(20, ChronoUnit.MINUTES));
    measure(ap, "ap.channel.util.5g", 70, MONDAY_10H);
    measure(ap, "ap.clients", 5, MONDAY_10H.plus(14, ChronoUnit.HOURS));

    var grid = report().saturation();

    GridCell mondayTen =
        grid.stream().filter(c -> c.weekday() == 1 && c.hour() == 10).findFirst().orElseThrow();
    assertThat(mondayTen.clientsAvg()).isEqualTo(40.0);
    assertThat(mondayTen.channelUtilAvg()).isEqualTo(70.0);
    assertThat(grid).anyMatch(c -> c.weekday() == 2 && c.hour() == 0 && c.clientsAvg() == 5.0);
  }

  @Test
  void reportWithoutSensorsSaysSo() {
    Report report = report();
    assertThat(report.zones()).isEmpty();
    assertThat(report.saturation()).isEmpty();
  }

  @Test
  void periodLongerThanQuarterRefused() {
    assertThatThrownBy(
            () -> service.report(site.getId(), MONDAY_10H.minus(100, ChronoUnit.DAYS), MONDAY_10H))
        .isInstanceOf(ResponseStatusException.class);
  }

  @Test
  void accessPointsShowLatestStateAndAssociatedSensors() {
    Equipment ap = equipment(EquipmentType.WIFI_ACCESS_POINT, "Bibliothèque");
    Equipment sensor = equipment(EquipmentType.WIFI_SENSOR, "Bibliothèque");
    Instant now = Instant.now();
    measure(ap, "ap.connected", 100, now.minus(2, ChronoUnit.MINUTES));
    measure(ap, "ap.clients", 17, now.minus(2, ChronoUnit.MINUTES));
    jdbc.update(
        "INSERT INTO wifi_sensor_association (sensor_id, access_point_id, observed_at)"
            + " VALUES (?, ?, ?)",
        sensor.getId(),
        ap.getId(),
        Timestamp.from(now));

    var list = service.accessPoints(site.getId());

    assertThat(list)
        .singleElement()
        .satisfies(
            a -> {
              assertThat(a.connected()).isTrue();
              assertThat(a.clients()).isEqualTo(17);
              assertThat(a.sensorsAssociated()).isEqualTo(1);
              assertThat(a.zone()).isEqualTo("Bibliothèque");
            });
  }
}
