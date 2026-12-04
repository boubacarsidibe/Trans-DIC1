package sn.ept.transdic1.collection.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import sn.ept.transdic1.collection.repository.LldpReadRepository;
import sn.ept.transdic1.collection.service.SnmpClient.SnmpFailure;
import sn.ept.transdic1.collection.service.SnmpClient.Target;
import sn.ept.transdic1.common.scheduling.JobGuard;
import sn.ept.transdic1.inventory.domain.CollectionConfiguration;
import sn.ept.transdic1.inventory.domain.CollectionMode;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.LldpNeighbour;
import sn.ept.transdic1.inventory.repository.CollectionConfigurationRepository;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.LldpNeighbourRepository;

/**
 * Lecture des voisins LLDP par SNMP (ADR 0034) : ce que chaque équipement dit voir au bout de ses
 * ports.
 *
 * <p>La topologie de la plateforme était entièrement saisie à la main. Les commutateurs, eux,
 * savent déjà qui est branché où : LLDP est fait pour cela, et tous les outils comparables s'en
 * servent.
 *
 * <p>Une fois par heure, pas plus : un voisinage ne change pas toutes les minutes, et cinq parcours
 * de table par équipement coûtent cher. Un équipement qui ne parle pas LLDP rend une table vide ;
 * il est alors relu dans le cache CDP (repli pour le matériel Cisco, voir {@link CdpTable}), et ne
 * parler ni l'un ni l'autre coûte deux parcours vides.
 *
 * <p><b>Rien n'est modifié dans la topologie.</b> Les voisins sont enregistrés et rapprochés de
 * l'inventaire quand c'est possible ; c'est un administrateur qui accepte ou écarte chaque lien
 * proposé. Un équipement s'annonce lui-même en LLDP : rien ne garantit qu'il dise vrai, et réécrire
 * une topologie faite à la main sur cette seule foi serait téméraire.
 */
@Service
public class LldpCollectionService {
  private static final Logger LOG = LoggerFactory.getLogger(LldpCollectionService.class);

  /** Lignes lues au plus par table : un équipement bavard ne doit pas bloquer la collecte. */
  static final int MAX_ROWS = 500;

  /** Rapprochement par l'adresse de gestion que le voisin annonce. */
  static final String MATCH_ADDRESS = "ADRESSE";

  /** Rapprochement par le nom que le voisin annonce. */
  static final String MATCH_NAME = "NOM";

  /** Nom annoncé porté par plusieurs équipements de l'inventaire : pas de rapprochement. */
  static final String MATCH_AMBIGUOUS_NAME = "NOM_AMBIGU";

  private final SnmpClient client;
  private final SnmpTargets targets;
  private final CollectionConfigurationRepository configurations;
  private final EquipmentRepository equipments;
  private final LldpNeighbourRepository neighbours;
  private final LldpReadRepository reads;
  private final JobGuard guard;
  private final TransactionTemplate transaction;
  private final Clock clock;
  private final boolean enabled;
  private final Duration interval;

  public LldpCollectionService(
      SnmpClient client,
      SnmpTargets targets,
      CollectionConfigurationRepository configurations,
      EquipmentRepository equipments,
      LldpNeighbourRepository neighbours,
      LldpReadRepository reads,
      JobGuard guard,
      org.springframework.transaction.PlatformTransactionManager transactions,
      Clock clock,
      @Value("${collection.snmp.lldp.enabled:true}") boolean enabled,
      @Value("${collection.snmp.lldp.interval-minutes:60}") long intervalMinutes) {
    this.client = client;
    this.targets = targets;
    this.configurations = configurations;
    this.equipments = equipments;
    this.neighbours = neighbours;
    this.reads = reads;
    this.guard = guard;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
    this.enabled = enabled;
    this.interval = Duration.ofMinutes(Math.max(5, intervalMinutes));
  }

  @Scheduled(
      fixedDelayString = "${collection.snmp.lldp.scan-interval-ms:300000}",
      initialDelayString = "${collection.snmp.lldp.scan-interval-ms:300000}")
  public void scheduledScan() {
    if (enabled) {
      guard.run("collection.snmp-lldp", Duration.ofMinutes(15), this::collectAll);
    }
  }

  /** Un passage sur tous les équipements supervisés en SNMP ; retourne le nombre lu. */
  public int collectAll() {
    List<UUID> due =
        transaction.execute(
            status ->
                configurations.findAll().stream()
                    .filter(CollectionConfiguration::isActive)
                    .filter(configuration -> configuration.getMode() == CollectionMode.SNMP)
                    .filter(configuration -> configuration.getEquipment().isMonitoringEnabled())
                    .map(CollectionConfiguration::getId)
                    .toList());
    if (due == null || due.isEmpty()) {
      return 0;
    }
    int done = 0;
    for (UUID id : due) {
      if (collectSafely(id)) {
        done++;
      }
    }
    return done;
  }

  private boolean collectSafely(UUID configurationId) {
    try {
      return Boolean.TRUE.equals(transaction.execute(status -> collectOne(configurationId)));
    } catch (RuntimeException e) {
      // Un équipement défaillant ne doit jamais arrêter les autres.
      LOG.error("Voisins LLDP en erreur pour la configuration {} : {}", configurationId, e);
      return false;
    }
  }

  private boolean collectOne(UUID configurationId) {
    CollectionConfiguration configuration = configurations.findById(configurationId).orElse(null);
    if (configuration == null) {
      return false;
    }
    Equipment equipment = configuration.getEquipment();
    Instant now = clock.instant();
    if (!isDue(equipment, now)) {
      return false;
    }
    List<LldpNeighbour> known = neighbours.findByEquipmentId(equipment.getId());
    Target target = targets.of(configuration, equipment.getManagementAddress());
    try {
      List<LldpTable.Neighbour> seen = read(target);
      update(equipment, seen, known, now);
      reads.record(equipment.getId(), now, outcome(seen));
      return true;
    } catch (SnmpFailure e) {
      // L'échec est daté lui aussi : un équipement injoignable attend l'intervalle suivant, au lieu
      // de faire attendre chaque passage jusqu'à l'expiration des délais SNMP.
      reads.record(equipment.getId(), now, LldpReadRepository.FAILED);
      LOG.debug(
          "Voisins LLDP de {} illisibles : {}", equipment.getManagementAddress(), e.getMessage());
      return false;
    }
  }

  /**
   * La lecture est due quand la dernière tentative date de plus d'un intervalle, qu'elle ait rendu
   * des voisins, aucun, ou échoué. Les voisins ne suffisent pas à la dater : un équipement sans
   * voisin ou injoignable serait relu à chaque passage.
   */
  private boolean isDue(Equipment equipment, Instant now) {
    return reads
        .lastAttempt(equipment.getId())
        .map(last -> !last.isAfter(now.minus(interval)))
        .orElse(true);
  }

  /** Résultat enregistré d'une lecture réussie : le protocole qui a répondu, ou aucun voisin. */
  private static String outcome(List<LldpTable.Neighbour> seen) {
    if (seen.isEmpty()) {
      return LldpReadRepository.NONE;
    }
    return CdpTable.PROTOCOL.equals(seen.get(0).protocol())
        ? LldpReadRepository.CDP
        : LldpReadRepository.LLDP;
  }

  /** Parcourt les cinq colonnes utiles et rend les voisins annoncés, par LLDP ou à défaut CDP. */
  List<LldpTable.Neighbour> read(Target target) throws SnmpFailure {
    var chassis = client.walk(target, LldpTable.REM_CHASSIS_ID, MAX_ROWS);
    if (chassis.isEmpty()) {
      // Pas de voisin LLDP : du matériel Cisco qui ne parle que CDP garde les siens ailleurs.
      return readCdp(target);
    }
    Map<String, String> addresses =
        LldpTable.managementAddresses(client.walk(target, LldpTable.REM_MAN_ADDR_TABLE, MAX_ROWS));
    Map<Integer, String> ports =
        LldpTable.localPorts(client.walk(target, LldpTable.LOC_PORT_ID, MAX_ROWS));
    return LldpTable.parse(
        chassis,
        client.walk(target, LldpTable.REM_PORT_ID, MAX_ROWS),
        client.walk(target, LldpTable.REM_PORT_DESC, MAX_ROWS),
        client.walk(target, LldpTable.REM_SYS_NAME, MAX_ROWS),
        client.walk(target, LldpTable.REM_SYS_DESC, MAX_ROWS),
        ports,
        addresses);
  }

  /**
   * Repli sur le cache CDP, seulement quand LLDP n'a rien rendu : sur un équipement qui parle les
   * deux, le même voisin viendrait deux fois. Un équipement qui ne parle ni l'un ni l'autre coûte
   * deux parcours vides.
   */
  private List<LldpTable.Neighbour> readCdp(Target target) throws SnmpFailure {
    var devices = client.walk(target, CdpTable.CACHE_DEVICE_ID, MAX_ROWS);
    if (devices.isEmpty()) {
      return List.of();
    }
    return CdpTable.parse(
        client.walk(target, CdpTable.CACHE_ADDRESS_TYPE, MAX_ROWS),
        client.walk(target, CdpTable.CACHE_ADDRESS, MAX_ROWS),
        devices,
        client.walk(target, CdpTable.CACHE_DEVICE_PORT, MAX_ROWS),
        client.walk(target, CdpTable.CACHE_PLATFORM, MAX_ROWS),
        CdpTable.interfaceNames(client.walk(target, CdpTable.IF_NAME, MAX_ROWS)));
  }

  /** Enregistre ce qui a été vu : création, mise à jour, et oubli de ce qui a disparu. */
  public void update(
      Equipment equipment, List<LldpTable.Neighbour> seen, List<LldpNeighbour> known, Instant now) {
    var byKey = new HashMap<String, LldpNeighbour>();
    known.forEach(neighbour -> byKey.put(key(neighbour), neighbour));
    var directory = directory();
    for (LldpTable.Neighbour found : seen) {
      // Un port distant absent est enregistré vide : la clé doit le lire de la même façon, sans
      // quoi le voisin n'est jamais retrouvé et sa ligne est recréée en double à chaque passage.
      String portId = found.portId() == null ? "" : found.portId();
      String key = found.localPortIndex() + "|" + found.chassisId() + "|" + portId;
      LldpNeighbour neighbour = byKey.remove(key);
      if (neighbour == null) {
        neighbour =
            new LldpNeighbour(equipment, found.localPortIndex(), found.chassisId(), portId, now);
      }
      neighbour.setLocalPort(found.localPort());
      neighbour.setRemotePortDescription(found.portDescription());
      neighbour.setRemoteSystemName(found.systemName());
      neighbour.setRemoteSystemDescription(found.systemDescription());
      neighbour.setRemoteManagementAddress(found.managementAddress());
      neighbour.setProtocol(found.protocol() == null ? LldpTable.PROTOCOL : found.protocol());
      match(neighbour, equipment, directory);
      neighbour.setLastSeenAt(now);
      neighbours.save(neighbour);
    }
    // Ce qui n'a pas été revu a disparu du voisinage : un câble débranché ne doit pas rester
    // proposé indéfiniment.
    byKey.values().forEach(neighbours::delete);
  }

  private String key(LldpNeighbour neighbour) {
    return neighbour.getLocalPortIndex()
        + "|"
        + neighbour.getRemoteChassisId()
        + "|"
        + neighbour.getRemotePortId();
  }

  /**
   * Équipements de l'inventaire par adresse de gestion (unique en base) et par nom court, lus une
   * fois par passage. Un nom court porté par plusieurs équipements est mis à part : il ne reconnaît
   * personne.
   */
  private record Directory(
      Map<String, UUID> byAddress, Map<String, UUID> byName, Set<String> ambiguousNames) {}

  private Directory directory() {
    var byAddress = new HashMap<String, UUID>();
    var byName = new HashMap<String, UUID>();
    var ambiguous = new HashSet<String>();
    for (Equipment equipment : equipments.findAll()) {
      String address = LldpTable.normalizeAddress(equipment.getManagementAddress());
      if (address != null) {
        byAddress.putIfAbsent(address, equipment.getId());
      }
      String name = LldpTable.shortName(equipment.getName());
      if (name != null && byName.putIfAbsent(name, equipment.getId()) != null) {
        ambiguous.add(name);
      }
    }
    ambiguous.forEach(byName::remove);
    return new Directory(byAddress, byName, ambiguous);
  }

  /**
   * Reconnaît l'équipement au bout du câble : d'abord par l'adresse de gestion qu'il annonce, qui
   * ne trompe pas, sous une même écriture des deux côtés (IPv6 surtout) ; à défaut par son nom,
   * seulement si un seul équipement le porte. Rattacher au premier de deux homonymes serait un pari
   * : le voisin reste alors non reconnu, avec le motif {@link #MATCH_AMBIGUOUS_NAME}, et
   * l'administrateur rapproche à la main. Un voisin qu'on ne reconnaît pas reste affiché : c'est
   * souvent un équipement à inventorier.
   */
  private void match(LldpNeighbour neighbour, Equipment local, Directory directory) {
    UUID matched = null;
    String reason = null;
    if (neighbour.getRemoteManagementAddress() != null) {
      matched =
          directory
              .byAddress()
              .get(LldpTable.normalizeAddress(neighbour.getRemoteManagementAddress()));
      reason = matched == null ? null : MATCH_ADDRESS;
    }
    if (matched == null && neighbour.getRemoteSystemName() != null) {
      String name = LldpTable.shortName(neighbour.getRemoteSystemName());
      if (directory.ambiguousNames().contains(name)) {
        neighbour.setMatchedEquipment(null);
        neighbour.setMatchReason(MATCH_AMBIGUOUS_NAME);
        return;
      }
      matched = directory.byName().get(name);
      reason = matched == null ? null : MATCH_NAME;
    }
    if (matched == null || matched.equals(local.getId())) {
      // Un équipement qui se verrait lui-même (boucle de câblage) n'est pas un voisin utile.
      neighbour.setMatchedEquipment(null);
      neighbour.setMatchReason(null);
      return;
    }
    neighbour.setMatchedEquipment(equipments.getReferenceById(matched));
    neighbour.setMatchReason(reason.toUpperCase(Locale.ROOT));
  }
}
