package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.MacAddresses;
import sn.ept.transdic1.inventory.dto.EquipmentRequest;
import sn.ept.transdic1.inventory.service.EquipmentService;

/** Capteur Wi-Fi, zone et adresse MAC dans l'inventaire (ADR 0062, lot 1). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WifiInventoryTests {
  private static final UUID DEMO_SITE = UUID.fromString("10000000-0000-0000-0000-000000000001");

  @Autowired private EquipmentService service;
  @Autowired private JdbcTemplate jdbc;

  private static EquipmentRequest request(
      String code, String address, EquipmentType type, String zone, String mac) {
    return new EquipmentRequest(
        code, "Équipement " + code, address, type, EquipmentStatus.UP, DEMO_SITE, zone, mac);
  }

  private static int status(Throwable error) {
    return ((ResponseStatusException) error).getStatusCode().value();
  }

  @Test
  void createSensorWithZone() {
    var created =
        service.create(
            request(
                "WIFI-CAP-1", "192.0.2.231", EquipmentType.WIFI_SENSOR, " Bât. A, amphi 2 ", null));

    assertThat(created.type()).isEqualTo(EquipmentType.WIFI_SENSOR);
    assertThat(created.zone()).isEqualTo("Bât. A, amphi 2");
    assertThat(service.get(created.id()).zone()).isEqualTo("Bât. A, amphi 2");
  }

  @Test
  void macIsNormalisedAndUnique() {
    var created =
        service.create(
            request(
                "WIFI-AP-1",
                "192.0.2.232",
                EquipmentType.WIFI_ACCESS_POINT,
                null,
                "AA-BB-CC-DD-EE-01"));
    assertThat(created.macAddress()).isEqualTo("aa:bb:cc:dd:ee:01");

    assertThatThrownBy(
            () ->
                service.create(
                    request(
                        "WIFI-AP-2",
                        "192.0.2.233",
                        EquipmentType.WIFI_ACCESS_POINT,
                        null,
                        "aabbccddee01")))
        .satisfies(e -> assertThat(status(e)).isEqualTo(409));
  }

  @Test
  void updateKeepsOwnMacAndRejectsAnotherOne() {
    var first =
        service.create(
            request(
                "WIFI-AP-3",
                "192.0.2.234",
                EquipmentType.WIFI_ACCESS_POINT,
                null,
                "aa:bb:cc:dd:ee:03"));
    service.create(
        request(
            "WIFI-AP-4",
            "192.0.2.235",
            EquipmentType.WIFI_ACCESS_POINT,
            null,
            "aa:bb:cc:dd:ee:04"));

    var same =
        service.update(
            first.id(),
            request(
                "WIFI-AP-3",
                "192.0.2.234",
                EquipmentType.WIFI_ACCESS_POINT,
                "Hall",
                "aa:bb:cc:dd:ee:03"));
    assertThat(same.zone()).isEqualTo("Hall");

    assertThatThrownBy(
            () ->
                service.update(
                    first.id(),
                    request(
                        "WIFI-AP-3",
                        "192.0.2.234",
                        EquipmentType.WIFI_ACCESS_POINT,
                        null,
                        "aa:bb:cc:dd:ee:04")))
        .satisfies(e -> assertThat(status(e)).isEqualTo(409));
  }

  @Test
  void invalidMacRejected() {
    assertThatThrownBy(
            () ->
                service.create(
                    request(
                        "WIFI-AP-5",
                        "192.0.2.236",
                        EquipmentType.WIFI_ACCESS_POINT,
                        null,
                        "zz:bb")))
        .satisfies(e -> assertThat(status(e)).isEqualTo(400));
  }

  @Test
  void macHelpers() {
    assertThat(MacAddresses.normalise("  ")).isNull();
    assertThat(MacAddresses.normalise("AA:BB:CC:DD:EE:FF")).isEqualTo("aa:bb:cc:dd:ee:ff");
    assertThat(MacAddresses.prefix("aa:bb:cc:dd:ee:ff")).isEqualTo("aa:bb:cc:dd:ee");
  }

  @Test
  void wifiRulesExistInactiveForAllEquipment() {
    var rows =
        jdbc.queryForList(
            "SELECT name, active, all_equipment FROM alert_rule WHERE metric_type LIKE 'wifi.%'");
    assertThat(rows).hasSize(4);
    assertThat(rows).allSatisfy(row -> assertThat(row.get("active")).isEqualTo(false));
    assertThat(rows).allSatisfy(row -> assertThat(row.get("all_equipment")).isEqualTo(true));
  }
}
