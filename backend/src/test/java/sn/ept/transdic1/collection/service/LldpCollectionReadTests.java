package sn.ept.transdic1.collection.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import sn.ept.transdic1.collection.service.SnmpClient.Reading;
import sn.ept.transdic1.collection.service.SnmpClient.Target;
import sn.ept.transdic1.inventory.domain.SnmpVersion;

/** Ce que la lecture parcourt : LLDP d'abord, CDP seulement quand LLDP ne rend rien. */
class LldpCollectionReadTests {
  private static final Target TARGET =
      new Target("10.0.0.1", 161, SnmpVersion.V2C, "public", null, null, null, Duration.ZERO, 0);

  /** Agent SNMP simulé : rend les tables qu'on lui donne et note ce qui a été parcouru. */
  private static final class FakeAgent implements SnmpClient {
    private final Map<String, List<Reading>> tables = new HashMap<>();
    private final List<String> walked = new ArrayList<>();

    @Override
    public List<Reading> get(Target target, List<String> oids) {
      return List.of();
    }

    @Override
    public List<Reading> walk(Target target, String rootOid, int maxRows) {
      walked.add(rootOid);
      return tables.getOrDefault(rootOid, List.of());
    }
  }

  private static LldpCollectionService service(FakeAgent agent) {
    return new LldpCollectionService(
        agent, null, null, null, null, null, null, null, Clock.systemUTC(), true, 60);
  }

  @Test
  @DisplayName("Sans LLDP, le cache CDP est lu en repli")
  void withoutLldpTheCdpCacheIsReadAsAFallback() throws Exception {
    var agent = new FakeAgent();
    agent.tables.put(
        CdpTable.CACHE_DEVICE_ID,
        List.of(new Reading(CdpTable.CACHE_DEVICE_ID + ".12.3", null, "sw-coeur")));
    agent.tables.put(
        CdpTable.CACHE_ADDRESS_TYPE,
        List.of(new Reading(CdpTable.CACHE_ADDRESS_TYPE + ".12.3", BigDecimal.ONE, null)));
    agent.tables.put(
        CdpTable.CACHE_ADDRESS,
        List.of(new Reading(CdpTable.CACHE_ADDRESS + ".12.3", null, "0a:5e:01:01")));

    List<LldpTable.Neighbour> neighbours = service(agent).read(TARGET);

    assertThat(neighbours).hasSize(1);
    assertThat(neighbours.get(0).protocol()).isEqualTo(CdpTable.PROTOCOL);
    assertThat(neighbours.get(0).managementAddress()).isEqualTo("10.94.1.1");
  }

  @Test
  @DisplayName("Quand LLDP répond, CDP n'est pas lu : le même voisin ne vient pas deux fois")
  void whenLldpAnswersCdpIsNotRead() throws Exception {
    var agent = new FakeAgent();
    agent.tables.put(
        LldpTable.REM_CHASSIS_ID,
        List.of(new Reading(LldpTable.REM_CHASSIS_ID + ".1.3.1", null, "00:1a:2b:3c:4d:5e")));

    List<LldpTable.Neighbour> neighbours = service(agent).read(TARGET);

    assertThat(neighbours).hasSize(1);
    assertThat(neighbours.get(0).protocol()).isEqualTo(LldpTable.PROTOCOL);
    assertThat(agent.walked).doesNotContain(CdpTable.CACHE_DEVICE_ID);
  }

  @Test
  @DisplayName("Ni LLDP ni CDP : deux parcours, aucun voisin")
  void neitherLldpNorCdpTwoWalksNoNeighbour() throws Exception {
    var agent = new FakeAgent();

    assertThat(service(agent).read(TARGET)).isEmpty();
    assertThat(agent.walked).containsExactly(LldpTable.REM_CHASSIS_ID, CdpTable.CACHE_DEVICE_ID);
  }
}
