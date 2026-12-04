package sn.ept.transdic1.collection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import sn.ept.transdic1.collection.repository.LldpReadRepository;
import sn.ept.transdic1.collection.service.SnmpClient.Reading;
import sn.ept.transdic1.collection.service.SnmpClient.SnmpFailure;
import sn.ept.transdic1.collection.service.SnmpClient.Target;
import sn.ept.transdic1.inventory.domain.CollectionConfiguration;
import sn.ept.transdic1.inventory.domain.CollectionMode;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.domain.SnmpVersion;
import sn.ept.transdic1.inventory.repository.CollectionConfigurationRepository;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.LldpNeighbourRepository;

/**
 * Une fois par heure, pour tous : un équipement sans voisin ou injoignable n'a aucun voisin pour
 * dater sa dernière lecture, et ne doit pas pour autant être relu à chaque passage de la tâche.
 */
class LldpCollectionScheduleTests {
  private static final Instant START = Instant.parse("2026-12-02T08:00:00Z");
  private static final Target TARGET =
      new Target("10.0.0.1", 161, SnmpVersion.V2C, "public", null, null, null, Duration.ZERO, 0);

  /** Agent SNMP simulé : compte les parcours, rend des tables vides ou ne répond pas. */
  private static final class FakeAgent implements SnmpClient {
    private final List<String> walked = new ArrayList<>();
    private final Map<String, List<Reading>> tables = new HashMap<>();
    private boolean unreachable;

    @Override
    public List<Reading> get(Target target, List<String> oids) {
      return List.of();
    }

    @Override
    public List<Reading> walk(Target target, String rootOid, int maxRows) throws SnmpFailure {
      walked.add(rootOid);
      if (unreachable) {
        throw new SnmpFailure("délai dépassé");
      }
      return tables.getOrDefault(rootOid, List.of());
    }
  }

  /** Lectures gardées en mémoire, comme la table les garde en base. */
  private static final class MemoryReads extends LldpReadRepository {
    private final Map<UUID, Instant> at = new HashMap<>();
    private final Map<UUID, String> outcome = new HashMap<>();

    MemoryReads() {
      super(null);
    }

    @Override
    public Optional<Instant> lastAttempt(UUID equipmentId) {
      return Optional.ofNullable(at.get(equipmentId));
    }

    @Override
    public void record(UUID equipmentId, Instant readAt, String result) {
      at.put(equipmentId, readAt);
      outcome.put(equipmentId, result);
    }
  }

  /** Horloge que le test avance à la main. */
  private static final class StepClock extends Clock {
    private Instant now = START;

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }
  }

  private final FakeAgent agent = new FakeAgent();
  private final MemoryReads reads = new MemoryReads();
  private final StepClock clock = new StepClock();
  private Equipment equipment;
  private LldpCollectionService service;

  @BeforeEach
  void wire() {
    Site site = new Site("SCH", "Site");
    equipment =
        new Equipment(
            "SCH-1", "sw-silencieux", "10.0.0.1", EquipmentType.SWITCH, EquipmentStatus.UP, site);
    var configuration =
        new CollectionConfiguration(
            equipment, "SNMP", CollectionMode.SNMP, Duration.ofMinutes(1), Duration.ZERO, 0);

    var configurations = mock(CollectionConfigurationRepository.class);
    when(configurations.findAll()).thenReturn(List.of(configuration));
    when(configurations.findById(any())).thenReturn(Optional.of(configuration));
    var targets = mock(SnmpTargets.class);
    when(targets.of(any(), any())).thenReturn(TARGET);
    var neighbours = mock(LldpNeighbourRepository.class);
    when(neighbours.findByEquipmentId(any())).thenReturn(List.of());
    var transactions = mock(PlatformTransactionManager.class);
    when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

    service =
        new LldpCollectionService(
            agent,
            targets,
            configurations,
            mock(EquipmentRepository.class),
            neighbours,
            reads,
            null,
            transactions,
            clock,
            true,
            60);
  }

  @Test
  @DisplayName("Un équipement sans voisin n'est relu qu'une fois par heure")
  void anequipmentWithoutNeighboursIsReadOnlyOnceAnHour() {
    service.collectAll();
    assertThat(agent.walked).hasSize(2); // LLDP, puis CDP en repli
    assertThat(reads.outcome).containsEntry(equipment.getId(), "AUCUN");

    clock.advance(Duration.ofMinutes(10));
    service.collectAll();
    assertThat(agent.walked).hasSize(2);

    clock.advance(Duration.ofMinutes(51));
    service.collectAll();
    assertThat(agent.walked).hasSize(4);
  }

  @Test
  @DisplayName("Un équipement injoignable n'est pas réinterrogé à chaque passage")
  void anunreachableEquipmentIsNotQueriedAgainAtEveryPass() {
    agent.unreachable = true;

    service.collectAll();
    clock.advance(Duration.ofMinutes(5));
    service.collectAll();

    assertThat(agent.walked).hasSize(1);
    assertThat(reads.outcome).containsEntry(equipment.getId(), "ECHEC");
  }

  @Test
  @DisplayName("La lecture garde le protocole qui a répondu")
  void thereadKeepsTheProtocolThatAnswered() {
    agent.tables.put(
        LldpTable.REM_CHASSIS_ID,
        List.of(new Reading(LldpTable.REM_CHASSIS_ID + ".1.3.1", null, "00:1a:2b:3c:4d:5e")));

    service.collectAll();

    assertThat(reads.outcome).containsEntry(equipment.getId(), "LLDP");
  }
}
