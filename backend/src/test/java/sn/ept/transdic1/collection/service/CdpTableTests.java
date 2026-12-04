package sn.ept.transdic1.collection.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import sn.ept.transdic1.collection.service.SnmpClient.Reading;

/**
 * Lecture du cache CDP (CISCO-CDP-MIB), repli de LLDP sur le matériel Cisco qui ne parle que CDP.
 * Tables construites d'après la MIB : aucun équipement réel n'a encore été lu.
 */
class CdpTableTests {
  /** Index d'une ligne : numéro d'interface locale (ifIndex), puis numéro d'ordre. */
  private static final String ROW = "12.3";

  private static Reading text(String oid, String value) {
    return new Reading(oid, null, value);
  }

  private static Reading number(String oid, int value) {
    return new Reading(oid, BigDecimal.valueOf(value), null);
  }

  @Test
  @DisplayName("Le cache CDP se lit en voisins, avec le nom du port local")
  void thecdpCacheIsReadAsNeighboursWithTheLocalPortName() {
    List<LldpTable.Neighbour> neighbours =
        CdpTable.parse(
            List.of(number(CdpTable.CACHE_ADDRESS_TYPE + "." + ROW, 1)),
            List.of(text(CdpTable.CACHE_ADDRESS + "." + ROW, "0a:5e:01:01")),
            List.of(text(CdpTable.CACHE_DEVICE_ID + "." + ROW, "sw-coeur.ept.sn")),
            List.of(text(CdpTable.CACHE_DEVICE_PORT + "." + ROW, "GigabitEthernet0/24")),
            List.of(text(CdpTable.CACHE_PLATFORM + "." + ROW, "cisco WS-C2960-24TT-L")),
            Map.of(12, "Gi0/12"));

    assertThat(neighbours).hasSize(1);
    LldpTable.Neighbour neighbour = neighbours.get(0);
    assertThat(neighbour.localPortIndex()).isEqualTo(12);
    assertThat(neighbour.localPort()).isEqualTo("Gi0/12");
    assertThat(neighbour.chassisId()).isEqualTo("sw-coeur.ept.sn");
    assertThat(neighbour.portId()).isEqualTo("GigabitEthernet0/24");
    assertThat(neighbour.systemName()).isEqualTo("sw-coeur.ept.sn");
    assertThat(neighbour.systemDescription()).isEqualTo("cisco WS-C2960-24TT-L");
    assertThat(neighbour.managementAddress()).isEqualTo("10.94.1.1");
    assertThat(neighbour.protocol()).isEqualTo(CdpTable.PROTOCOL);
  }

  @Test
  @DisplayName("Une adresse CDP rendue en texte par l'agent SNMP se lit quand même")
  void acdpAddressRenderedAsTextIsStillRead() {
    // Quatre octets tous imprimables (65.66.67.68) : SNMP4J rend « ABCD » et non de l'hexadécimal.
    assertThat(CdpTable.address("ABCD")).isEqualTo("65.66.67.68");
    assertThat(CdpTable.address("0a:5e:01:01")).isEqualTo("10.94.1.1");
    assertThat(CdpTable.address("0a:5e:01")).isNull();
    assertThat(CdpTable.address(null)).isNull();
  }

  @Test
  @DisplayName("Une adresse qui n'est pas IP est laissée de côté, pas le voisin")
  void anonIpAddressIsLeftAsideNotTheNeighbour() {
    List<LldpTable.Neighbour> neighbours =
        CdpTable.parse(
            List.of(number(CdpTable.CACHE_ADDRESS_TYPE + "." + ROW, 2)),
            List.of(text(CdpTable.CACHE_ADDRESS + "." + ROW, "0a:5e:01:01")),
            List.of(text(CdpTable.CACHE_DEVICE_ID + "." + ROW, "telephone-accueil")),
            List.of(),
            List.of(),
            Map.of());

    assertThat(neighbours).hasSize(1);
    assertThat(neighbours.get(0).managementAddress()).isNull();
    assertThat(neighbours.get(0).portId()).isNull();
  }

  @Test
  @DisplayName("Sans identifiant d'appareil, la ligne ne vaut rien")
  void withoutaDeviceIdTheRowIsWorthless() {
    assertThat(
            CdpTable.parse(
                List.of(),
                List.of(text(CdpTable.CACHE_ADDRESS + "." + ROW, "0a:5e:01:01")),
                List.of(text(CdpTable.CACHE_DEVICE_ID + "." + ROW, "  ")),
                List.of(),
                List.of(),
                Map.of()))
        .isEmpty();
  }
}
