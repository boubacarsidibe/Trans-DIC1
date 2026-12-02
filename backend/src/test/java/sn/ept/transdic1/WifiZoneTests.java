package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.dto.WifiDtos.Zone;
import sn.ept.transdic1.inventory.dto.WifiDtos.ZoneState;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;
import sn.ept.transdic1.inventory.service.WifiZoneService;
import sn.ept.transdic1.statuspage.domain.ComponentSourceType;
import sn.ept.transdic1.statuspage.domain.ComponentState;
import sn.ept.transdic1.statuspage.repository.StatusSourceRepository;
import sn.ept.transdic1.statuspage.service.ComponentStateEvaluator;

/** État du Wi-Fi par zone et composant de page de statut (ADR 0062, lot 1). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WifiZoneTests {
  @Autowired private WifiZoneService service;
  @Autowired private StatusSourceRepository sources;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;
  @MockitoBean private SiteScope scope;

  private Site site;
  private Site otherSite;
  private int counter;

  @BeforeEach
  void setUp() {
    when(scope.restriction()).thenReturn(Optional.empty());
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.save(new Site("WZ-" + unique, "Site zones " + unique));
    otherSite = sites.save(new Site("WZO-" + unique, "Autre site " + unique));
  }

  private Equipment sensor(Site where, String zone) {
    counter++;
    var e =
        new Equipment(
            "WZ-" + UUID.randomUUID().toString().substring(0, 8),
            "Capteur " + counter,
            "203.0.113." + (10 + counter),
            EquipmentType.WIFI_SENSOR,
            EquipmentStatus.UP,
            where);
    e.setZone(zone);
    return equipments.saveAndFlush(e);
  }

  private void measure(Equipment sensor, String key, double value, Instant at) {
    jdbc.update(
        "INSERT INTO metric (equipment_id, metric_key, metric_value, unit, quality, collected_at)"
            + " VALUES (?, ?, ?, 'state', 'GOOD', ?)",
        sensor.getId(),
        key,
        value,
        Timestamp.from(at));
  }

  private Zone zone(String name) {
    return service.zones(site.getId()).stream()
        .filter(z -> z.zone().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private UUID zoneId(Site where, String name) {
    return jdbc.queryForObject(
        "SELECT id FROM wifi_zone WHERE site_id = ? AND name = ?", UUID.class, where.getId(), name);
  }

  @Test
  void declaringASensorCreatesTheZone() {
    sensor(site, "Amphi 1");
    sensor(site, "Amphi 1");

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM wifi_zone WHERE site_id = ?", Integer.class, site.getId()))
        .isEqualTo(1);
    assertThat(zone("Amphi 1").sensors()).isEqualTo(2);
    assertThat(zone("Amphi 1").sensorList())
        .hasSize(2)
        .allSatisfy(sensor -> assertThat(sensor.ok()).isNull());
  }

  @Test
  void zoneDownWhenAllSensorsFail() {
    var now = Instant.now();
    var a = sensor(site, "Bât. B");
    var b = sensor(site, "Bât. B");
    measure(a, "wifi.ok", 0, now.minusSeconds(60));
    measure(b, "wifi.ok", 0, now.minusSeconds(60));

    var zone = zone("Bât. B");
    assertThat(zone.state()).isEqualTo(ZoneState.DOWN);
    assertThat(zone.sensorsFailing()).isEqualTo(2);
  }

  @Test
  void zoneDegradedWhenOneFailsAndFiguresAreSummarised() {
    var now = Instant.now();
    var a = sensor(site, "Biblio");
    var b = sensor(site, "Biblio");
    var c = sensor(site, "Biblio");
    measure(a, "wifi.ok", 100, now.minusSeconds(30));
    measure(b, "wifi.ok", 100, now.minusSeconds(30));
    measure(c, "wifi.ok", 0, now.minusSeconds(30));
    measure(a, "wifi.signal", -60, now.minusSeconds(30));
    measure(b, "wifi.signal", -70, now.minusSeconds(30));
    measure(c, "wifi.signal", -80, now.minusSeconds(30));
    measure(a, "wifi.gateway.loss", 2, now.minusSeconds(30));
    measure(b, "wifi.gateway.loss", 9, now.minusSeconds(30));

    var zone = zone("Biblio");
    assertThat(zone.state()).isEqualTo(ZoneState.DEGRADED);
    assertThat(zone.signalMedian()).isEqualTo(-70.0);
    assertThat(zone.lossMax()).isEqualTo(9.0);
    assertThat(zone.sensorsMeasured()).isEqualTo(3);
    assertThat(zone.sensorList())
        .extracting(s -> s.ok())
        .containsExactlyInAnyOrder(true, true, false);
  }

  @Test
  void onlyTheLatestReadingOfASensorCounts() {
    var now = Instant.now();
    var a = sensor(site, "Hall");
    measure(a, "wifi.ok", 0, now.minusSeconds(600));
    measure(a, "wifi.ok", 100, now.minusSeconds(60));

    assertThat(zone("Hall").state()).isEqualTo(ZoneState.OK);
  }

  @Test
  void zoneUnknownWhenSilent() {
    var a = sensor(site, "Salle 12");
    measure(a, "wifi.ok", 100, Instant.now().minusSeconds(20 * 60));

    var zone = zone("Salle 12");
    assertThat(zone.state()).isEqualTo(ZoneState.UNKNOWN);
    assertThat(zone.lastMeasureAt()).isNull();
  }

  @Test
  void operatorSeesOnlyOwnSiteZones() {
    sensor(site, "Mine");
    sensor(otherSite, "Other");
    when(scope.restriction()).thenReturn(Optional.of(Set.of(site.getId())));

    var names = service.zones(null).stream().map(Zone::zone).toList();
    assertThat(names).contains("Mine").doesNotContain("Other");

    when(scope.restriction()).thenReturn(Optional.of(Set.of()));
    assertThat(service.zones(null)).isEmpty();
  }

  @Test
  void statusSourceReadsSensorResults() {
    var now = Instant.now();
    var a = sensor(site, "Amphi 3");
    var b = sensor(site, "Amphi 3");
    measure(a, "wifi.ok", 100, now.minusSeconds(60));
    measure(b, "wifi.ok", 0, now.minusSeconds(60));
    UUID zone = zoneId(site, "Amphi 3");

    var row =
        sources.wifiZones(List.of(zone), now.minus(ComponentStateEvaluator.WIFI_STALE)).get(zone);
    assertThat(row.siteId()).isEqualTo(site.getId());
    assertThat(row.sensorsOk()).containsExactlyInAnyOrder(true, false);
    assertThat(sources.exists(ComponentSourceType.WIFI_ZONE, zone)).isTrue();
    assertThat(sources.siteOf(ComponentSourceType.WIFI_ZONE, zone)).contains(site.getId());
    assertThat(sources.labels(ComponentSourceType.WIFI_ZONE, List.of(zone)).get(zone))
        .contains("Amphi 3");
    assertThat(sources.search(ComponentSourceType.WIFI_ZONE, "amphi 3", null))
        .extracting(StatusSourceRepository.SourceRow::id)
        .contains(zone);
  }

  @Test
  void publicComponentFollowsSensorsNotAccessPointPing() {
    // Les bornes peuvent répondre au ping : seuls les capteurs décident de l'état public.
    assertThat(ComponentStateEvaluator.wifiZone(false, List.of(false, false)))
        .isEqualTo(ComponentState.MAJOR_OUTAGE);
    assertThat(ComponentStateEvaluator.wifiZone(false, List.of(true, false)))
        .isEqualTo(ComponentState.DEGRADED);
    assertThat(ComponentStateEvaluator.wifiZone(false, List.of(true)))
        .isEqualTo(ComponentState.OPERATIONAL);
    assertThat(ComponentStateEvaluator.wifiZone(false, List.of()))
        .isEqualTo(ComponentState.UNKNOWN);
    assertThat(ComponentStateEvaluator.wifiZone(true, List.of(false)))
        .isEqualTo(ComponentState.MAINTENANCE);
  }
}
