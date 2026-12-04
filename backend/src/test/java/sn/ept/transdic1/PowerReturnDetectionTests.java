package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.collection.service.PowerReturnDetectionService;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;

/** Retour du courant par site (ADR 0062, lot 3). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PowerReturnDetectionTests {
  private static final Instant T0 = Instant.parse("2026-11-20T08:00:00Z");

  @Autowired private PowerReturnDetectionService detector;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;

  private Site site;
  private Site other;
  private int counter;

  @BeforeEach
  void setUp() {
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.save(new Site("PR-" + unique, "Site courant " + unique));
    other = sites.save(new Site("PRO-" + unique, "Autre site " + unique));
  }

  private Equipment equipment(Site where) {
    counter++;
    return equipments.saveAndFlush(
        new Equipment(
            "PR-" + UUID.randomUUID().toString().substring(0, 8),
            "Équipement " + counter,
            "198.18.0." + (10 + counter),
            EquipmentType.SWITCH,
            EquipmentStatus.UP,
            where));
  }

  private int events(Site where) {
    Integer n =
        jdbc.queryForObject(
            "SELECT count(*) FROM power_return_event WHERE site_id = ?",
            Integer.class,
            where.getId());
    return n == null ? 0 : n;
  }

  private void metric(Equipment e, String key, double value, Instant at) {
    jdbc.update(
        "INSERT INTO metric (equipment_id, metric_key, metric_value, unit, quality, collected_at)"
            + " VALUES (?, ?, ?, 'x', 'GOOD', ?)",
        e.getId(),
        key,
        value,
        Timestamp.from(at));
  }

  @Test
  void threeRebootsInTenMinutesMakeOneEvent() {
    detector.onReboot(equipment(site).getId(), T0);
    detector.onReboot(equipment(site).getId(), T0.plus(2, ChronoUnit.MINUTES));
    var event = detector.onReboot(equipment(site).getId(), T0.plus(4, ChronoUnit.MINUTES));

    assertThat(event).isPresent();
    assertThat(events(site)).isEqualTo(1);
    Timestamp due =
        jdbc.queryForObject(
            "SELECT review_due_at FROM power_return_event WHERE id = ?",
            Timestamp.class,
            event.get());
    assertThat(due.toInstant()).isEqualTo(T0.plus(14, ChronoUnit.MINUTES));
  }

  @Test
  void twoRebootsMakeNothing() {
    detector.onReboot(equipment(site).getId(), T0);
    detector.onReboot(equipment(site).getId(), T0.plus(1, ChronoUnit.MINUTES));
    assertThat(events(site)).isZero();
  }

  @Test
  void sameEquipmentRebootingThriceIsNotAPowerReturn() {
    Equipment flapping = equipment(site);
    detector.onReboot(flapping.getId(), T0);
    detector.onReboot(flapping.getId(), T0.plus(1, ChronoUnit.MINUTES));
    detector.onReboot(flapping.getId(), T0.plus(2, ChronoUnit.MINUTES));
    assertThat(events(site)).isZero();
  }

  @Test
  void wavesInSameWindowStayOneEvent() {
    for (int i = 0; i < 6; i++) {
      detector.onReboot(equipment(site).getId(), T0.plus(i, ChronoUnit.MINUTES));
    }
    assertThat(events(site)).isEqualTo(1);
  }

  @Test
  void upsBackOnMainsMakesEvent() {
    Equipment ups = equipment(site);
    assertThat(detector.onUpsInput(ups.getId(), 230, 228, T0)).isEmpty();
    assertThat(detector.onUpsInput(ups.getId(), 0, 229, T0)).isPresent();
    assertThat(events(site)).isEqualTo(1);
  }

  @Test
  void rebootsOnDifferentSitesNeverCombine() {
    detector.onReboot(equipment(site).getId(), T0);
    detector.onReboot(equipment(site).getId(), T0.plus(1, ChronoUnit.MINUTES));
    detector.onReboot(equipment(other).getId(), T0.plus(2, ChronoUnit.MINUTES));
    assertThat(events(site)).isZero();
    assertThat(events(other)).isZero();
  }

  @Test
  void uptimeDropCountsAsReboot() {
    Instant now = Instant.now();
    for (int i = 0; i < 3; i++) {
      Equipment e = equipment(site);
      metric(e, "system.uptime", 900000, now.minus(10, ChronoUnit.MINUTES));
      metric(e, "system.uptime", 30, now.minus(5 - i, ChronoUnit.MINUTES));
    }

    assertThat(detector.scan()).isEqualTo(1);
    assertThat(events(site)).isEqualTo(1);
    assertThat(detector.scan()).isZero();
  }

  @Test
  void upsVoltageMeasuresAreScanned() {
    Instant now = Instant.now();
    Equipment ups = equipment(site);
    metric(ups, "ups.input.voltage", 0, now.minus(6, ChronoUnit.MINUTES));
    metric(ups, "ups.input.voltage", 231, now.minus(3, ChronoUnit.MINUTES));

    assertThat(detector.scan()).isEqualTo(1);
    String trigger =
        jdbc.queryForObject(
            "SELECT trigger FROM power_return_event WHERE site_id = ?", String.class, site.getId());
    assertThat(trigger).isEqualTo("UPS");
  }
}
