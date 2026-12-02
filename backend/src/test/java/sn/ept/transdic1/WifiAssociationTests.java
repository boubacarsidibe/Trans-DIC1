package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.collection.dto.AgentSnapshotDto;
import sn.ept.transdic1.collection.service.AgentSnapshotService;
import sn.ept.transdic1.collection.service.WifiAssociationService;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;

/** Rattachement d'un capteur Wi-Fi à la borne associée, d'après son BSSID (ADR 0062). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WifiAssociationTests {
  private static final Instant AT = Instant.parse("2026-12-02T10:00:00Z");

  @Autowired private WifiAssociationService service;
  @Autowired private AgentSnapshotService snapshots;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;

  private Site site;
  private Site otherSite;
  private int counter;

  @BeforeEach
  void sites() {
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.save(new Site("WIFI-" + unique, "Site Wi-Fi"));
    otherSite = sites.save(new Site("WIFO-" + unique, "Autre site"));
  }

  private Equipment equipment(EquipmentType type, Site where, String mac) {
    counter++;
    var e =
        new Equipment(
            "WIFI-T-" + UUID.randomUUID().toString().substring(0, 8),
            "Équipement " + counter,
            "198.51.100." + (100 + counter),
            type,
            EquipmentStatus.UP,
            where);
    e.setMacAddress(mac);
    return equipments.saveAndFlush(e);
  }

  private void bssid(Equipment accessPoint, String bssid) {
    jdbc.update(
        "INSERT INTO wifi_ap_bssid (bssid, equipment_id, seen_at) VALUES (?, ?, ?)",
        bssid,
        accessPoint.getId(),
        Timestamp.from(AT));
  }

  private Equipment sensor() {
    return equipment(EquipmentType.WIFI_SENSOR, site, null);
  }

  @Test
  void exactBssidFromControllerWins() {
    equipment(EquipmentType.WIFI_ACCESS_POINT, site, "aa:bb:cc:dd:ee:00");
    var exact = equipment(EquipmentType.WIFI_ACCESS_POINT, site, "11:22:33:44:55:00");
    bssid(exact, "aa:bb:cc:dd:ee:07");
    var sensor = sensor();

    assertThat(service.resolveAccessPoint(sensor.getId(), "AA:BB:CC:DD:EE:07"))
        .contains(exact.getId());
  }

  @Test
  void fallsBackOnFirstFiveOctetsOfApMac() {
    var ap = equipment(EquipmentType.WIFI_ACCESS_POINT, site, "aa:bb:cc:dd:e1:00");
    var sensor = sensor();

    assertThat(service.resolveAccessPoint(sensor.getId(), "aa:bb:cc:dd:e1:0f"))
        .contains(ap.getId());
  }

  @Test
  void ambiguousPrefixGivesNoAccessPoint() {
    equipment(EquipmentType.WIFI_ACCESS_POINT, site, "aa:bb:cc:dd:e2:00");
    equipment(EquipmentType.WIFI_ACCESS_POINT, site, "aa:bb:cc:dd:e2:10");
    var sensor = sensor();

    assertThat(service.resolveAccessPoint(sensor.getId(), "aa:bb:cc:dd:e2:05")).isEmpty();
  }

  @Test
  void otherSiteAccessPointNeverMatched() {
    var ap = equipment(EquipmentType.WIFI_ACCESS_POINT, otherSite, "aa:bb:cc:dd:e3:00");
    bssid(ap, "aa:bb:cc:dd:e3:01");
    var sensor = sensor();

    assertThat(service.resolveAccessPoint(sensor.getId(), "aa:bb:cc:dd:e3:01")).isEmpty();
  }

  @Test
  void unknownBssidStoredWithoutAccessPoint() {
    var sensor = sensor();

    service.record(sensor.getId(), "de:ad:be:ef:00:01", "EPT-Etudiants", "5GHz", 36, AT);

    var row =
        jdbc.queryForMap(
            "SELECT access_point_id, bssid, channel FROM wifi_sensor_association WHERE sensor_id = ?",
            sensor.getId());
    assertThat(row.get("access_point_id")).isNull();
    assertThat(row.get("bssid")).isEqualTo("de:ad:be:ef:00:01");
    assertThat(row.get("channel")).isEqualTo(36);
  }

  @Test
  void disconnectedSensorClearsAssociation() {
    var ap = equipment(EquipmentType.WIFI_ACCESS_POINT, site, "aa:bb:cc:dd:e4:00");
    var sensor = sensor();
    service.record(sensor.getId(), "aa:bb:cc:dd:e4:01", "EPT", "5GHz", 36, AT);
    assertThat(service.accessPointOf(sensor.getId())).contains(ap.getId());

    service.record(sensor.getId(), null, null, null, null, AT.plusSeconds(300));

    assertThat(service.accessPointOf(sensor.getId())).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM wifi_sensor_association WHERE sensor_id = ? AND bssid IS NULL",
                Integer.class,
                sensor.getId()))
        .isEqualTo(1);
  }

  private static AgentSnapshotDto snapshot(AgentSnapshotDto.Wifi wifi) {
    return new AgentSnapshotDto(
        "capteur-1",
        "Linux",
        "6.6",
        "aarch64",
        4,
        1L << 30,
        false,
        null,
        List.of(),
        List.of(),
        wifi);
  }

  @Test
  void snapshotWithWifiBlockRecordsAssociation() {
    var ap = equipment(EquipmentType.WIFI_ACCESS_POINT, site, "aa:bb:cc:dd:e5:00");
    var sensor = sensor();

    snapshots.store(
        sensor.getId(),
        snapshot(new AgentSnapshotDto.Wifi("AA:BB:CC:DD:E5:02", "EPT", "2.4GHz", 6)));

    assertThat(service.accessPointOf(sensor.getId())).contains(ap.getId());
  }

  @Test
  void snapshotWithoutWifiBlockChangesNothing() {
    var sensor = sensor();

    snapshots.store(sensor.getId(), snapshot(null));

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM wifi_sensor_association WHERE sensor_id = ?",
                Integer.class,
                sensor.getId()))
        .isZero();
  }
}
