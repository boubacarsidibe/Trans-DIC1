package sn.ept.transdic1.collection.service;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import sn.ept.transdic1.alerting.service.CollectionAlertService;
import sn.ept.transdic1.collection.dto.MeasureInput;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.PassReport;
import sn.ept.transdic1.collection.port.HypervisorSourceException.Reason;
import sn.ept.transdic1.collection.port.WifiControllerEndpoint;
import sn.ept.transdic1.collection.port.WifiControllerException;
import sn.ept.transdic1.collection.port.WifiControllerInventory;
import sn.ept.transdic1.collection.port.WifiControllerInventory.AccessPoint;
import sn.ept.transdic1.collection.port.WifiControllerSource;
import sn.ept.transdic1.collection.probe.ProbeTargetException;
import sn.ept.transdic1.collection.probe.ProbeTargetGuard;
import sn.ept.transdic1.collection.repository.WifiControllerRepository;
import sn.ept.transdic1.collection.repository.WifiControllerRepository.Row;
import sn.ept.transdic1.common.scheduling.JobGuard;
import sn.ept.transdic1.common.secret.SecretResolver;
import sn.ept.transdic1.inventory.domain.WifiControllerKind;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;

/**
 * Collecte sans agent auprès des contrôleurs Wi-Fi (ADR 0062) : à chaque passage, l'état de chaque
 * borne (connectée, clients, occupation des canaux, satisfaction) et ses BSSID.
 *
 * <ul>
 *   <li>Une borne est reconnue par sa MAC, sinon par son adresse IP (et sa MAC est alors retenue) ;
 *       une borne inconnue est <em>proposée</em>, jamais créée.
 *   <li>Mesures {@code ap.*} par le circuit d'ingestion commun : une borne connectée prouve qu'elle
 *       répond, une borne déconnectée ouvre une alerte de collecte.
 *   <li>Contrôleur injoignable : une seule alerte, sur l'équipement du contrôleur, après plusieurs
 *       passages ; les bornes, dont on ne sait alors rien, ne sont pas touchées.
 * </ul>
 *
 * Les appels au contrôleur se font hors transaction ; chaque borne a sa propre transaction.
 */
@Service
public class WifiControllerCollectionService {
  private static final Logger LOG = LoggerFactory.getLogger(WifiControllerCollectionService.class);
  public static final String KEY_CONNECTED = "ap.connected";

  private final List<WifiControllerSource> sources;
  private final WifiControllerRepository controllers;
  private final EquipmentRepository equipments;
  private final MeasureIngestionService ingestion;
  private final CollectionAlertService collectionAlerts;
  private final SecretResolver secrets;
  private final ProbeTargetGuard guard;
  private final JobGuard jobs;
  private final TransactionTemplate transaction;
  private final Clock clock;
  private final Duration timeout;
  private final int failureThreshold;

  public WifiControllerCollectionService(
      List<WifiControllerSource> sources,
      WifiControllerRepository controllers,
      EquipmentRepository equipments,
      MeasureIngestionService ingestion,
      CollectionAlertService collectionAlerts,
      SecretResolver secrets,
      ProbeTargetGuard guard,
      JobGuard jobs,
      TransactionTemplate transaction,
      Clock clock,
      @Value("${collection.wifi-controller.timeout-seconds:10}") long timeoutSeconds,
      @Value("${collection.wifi-controller.failure-threshold:3}") int failureThreshold) {
    this.sources = sources;
    this.controllers = controllers;
    this.equipments = equipments;
    this.ingestion = ingestion;
    this.collectionAlerts = collectionAlerts;
    this.secrets = secrets;
    this.guard = guard;
    this.jobs = jobs;
    this.transaction = transaction;
    this.clock = clock;
    this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
    this.failureThreshold = Math.max(1, failureThreshold);
  }

  // --- Passage planifié --------------------------------------------------------------------------

  /** Toutes les 30 s : les contrôleurs dont l'intervalle est échu, une instance à la fois. */
  @Scheduled(fixedDelayString = "${collection.wifi-controller.tick-ms:30000}")
  public void scheduledRun() {
    jobs.run(
        "collection.wifi-controller",
        Duration.ofMinutes(10),
        () -> {
          Instant now = clock.instant();
          List<UUID> due =
              controllers.findEnabled().stream().filter(c -> c.isDue(now)).map(Row::id).toList();
          for (UUID id : due) {
            pass(id);
          }
          return due.size();
        });
  }

  // --- Un passage --------------------------------------------------------------------------------

  /** Un passage complet ; toujours un bilan, jamais d'exception pour une erreur du contrôleur. */
  public PassReport pass(UUID controllerId) {
    Row row = controllers.findById(controllerId).orElse(null);
    if (row == null) {
      return new PassReport(false, 0, 0, 0, 0, "Contrôleur introuvable");
    }
    WifiControllerInventory inventory;
    try {
      inventory = source(row.kind()).read(readEndpoint(row));
    } catch (WifiControllerException e) {
      recordFailure(row, e);
      LOG.warn("Contrôleur Wi-Fi {} en échec : {}", row.name(), e.reason());
      return new PassReport(false, 0, 0, 0, 0, e.getMessage());
    }

    Instant now = clock.instant();
    int matched = 0;
    int proposed = 0;
    int disconnected = 0;
    for (AccessPoint ap : inventory.accessPoints()) {
      try {
        Optional<UUID> equipment = transaction.execute(s -> match(row, ap));
        if (equipment == null || equipment.isEmpty()) {
          controllers.propose(row.id(), ap.mac(), ap.ip(), ap.name(), now);
          proposed++;
          continue;
        }
        matched++;
        if (!ap.connected()) {
          disconnected++;
        }
        UUID id = equipment.get();
        transaction.executeWithoutResult(s -> apply(row, id, ap, now));
      } catch (RuntimeException e) {
        LOG.warn("Borne {} non traitée : {}", ap.mac(), e.getClass().getSimpleName());
      }
    }
    transaction.executeWithoutResult(
        s -> {
          controllers.markSuccess(row.id(), now);
          recoverController(row, now);
        });
    return new PassReport(
        true, inventory.accessPoints().size(), matched, proposed, disconnected, null);
  }

  /** Essai de connexion : lit l'inventaire sans rien écrire. */
  public PassReport test(UUID controllerId) {
    Row row = controllers.findById(controllerId).orElse(null);
    if (row == null) {
      return new PassReport(false, 0, 0, 0, 0, "Contrôleur introuvable");
    }
    try {
      int count = source(row.kind()).read(readEndpoint(row)).accessPoints().size();
      return new PassReport(true, count, 0, 0, 0, "Connexion réussie : " + count + " borne(s)");
    } catch (WifiControllerException e) {
      return new PassReport(false, 0, 0, 0, 0, e.getMessage());
    }
  }

  /** Borne reconnue par sa MAC, sinon par son adresse IP ; la proposition est alors oubliée. */
  private Optional<UUID> match(Row row, AccessPoint ap) {
    Optional<UUID> byMac = controllers.accessPointByMac(row.siteId(), ap.mac());
    if (byMac.isPresent()) {
      controllers.forgetProposal(row.id(), ap.mac());
      return byMac;
    }
    Optional<UUID> byAddress = controllers.accessPointByAddress(row.siteId(), ap.ip());
    byAddress.ifPresent(
        id -> {
          controllers.learnMac(id, ap.mac());
          controllers.forgetProposal(row.id(), ap.mac());
        });
    return byAddress;
  }

  private void apply(Row row, UUID equipmentId, AccessPoint ap, Instant now) {
    var equipment = equipments.findById(equipmentId).orElse(null);
    if (equipment == null || !equipment.isMonitoringEnabled()) {
      return;
    }
    controllers.recordBssids(equipmentId, ap.bssids(), now);
    ingestion.ingestObserved(equipmentId, measures(ap, now), ap.connected());
    if (!ap.connected()) {
      collectionAlerts.reportFailure(
          equipment, "Borne Wi-Fi " + ap.name() + " déconnectée du contrôleur " + row.name(), now);
    }
  }

  static List<MeasureInput> measures(AccessPoint ap, Instant at) {
    List<MeasureInput> list = new ArrayList<>();
    add(list, KEY_CONNECTED, ap.connected() ? 100.0 : 0.0, "state", at);
    if (ap.connected()) {
      add(list, "ap.clients", (double) ap.clients(), "count", at);
      add(list, "ap.channel.util.2g", ap.channelUtil2g(), "%", at);
      add(list, "ap.channel.util.5g", ap.channelUtil5g(), "%", at);
      add(
          list,
          "ap.uptime",
          ap.uptimeSeconds() == null ? null : ap.uptimeSeconds().doubleValue(),
          "s",
          at);
      add(list, "ap.satisfaction", ap.satisfaction(), "%", at);
    }
    return list;
  }

  private static void add(
      List<MeasureInput> list, String key, Double value, String unit, Instant at) {
    if (value != null && Double.isFinite(value)) {
      list.add(new MeasureInput(key, BigDecimal.valueOf(value), unit, null, at));
    }
  }

  // --- Échecs du contrôleur ---------------------------------------------------------------------

  private void recordFailure(Row row, WifiControllerException e) {
    Instant now = clock.instant();
    transaction.executeWithoutResult(
        s -> {
          int failures = controllers.markFailure(row.id(), e.getMessage(), now);
          if (!e.meansUnreachable() || failures < failureThreshold || row.equipmentId() == null) {
            return;
          }
          equipments
              .findById(row.equipmentId())
              .filter(eq -> eq.isMonitoringEnabled())
              .ifPresent(
                  eq ->
                      collectionAlerts.reportFailure(
                          eq,
                          "Contrôleur Wi-Fi "
                              + row.name()
                              + " injoignable depuis "
                              + failures
                              + " passages : "
                              + e.getMessage(),
                          now));
        });
  }

  private void recoverController(Row row, Instant now) {
    if (row.equipmentId() == null || row.consecutiveFailures() == 0) {
      return;
    }
    equipments
        .findById(row.equipmentId())
        .ifPresent(eq -> collectionAlerts.reportRecovery(eq, now));
  }

  // --- Points d'appel ----------------------------------------------------------------------------

  WifiControllerSource source(WifiControllerKind kind) throws WifiControllerException {
    return sources.stream()
        .filter(s -> s.kind() == kind)
        .findFirst()
        .orElseThrow(
            () ->
                new WifiControllerException(
                    Reason.INVALID_RESPONSE, "Aucun adaptateur pour les contrôleurs " + kind));
  }

  /** Point d'appel de lecture : la clé de redémarrage n'y figure jamais. */
  WifiControllerEndpoint readEndpoint(Row row) throws WifiControllerException {
    return endpoint(row, resolve(row.readTokenRef()), null);
  }

  /** Point d'appel de redémarrage (ADR 0062) : clé de redémarrage seulement, jamais de lecture. */
  public WifiControllerEndpoint restartEndpoint(Row row) throws WifiControllerException {
    if (row.restartTokenRef() == null || row.restartTokenRef().isBlank()) {
      throw new WifiControllerException(
          Reason.AUTH_REFUSED, "Aucune clé de redémarrage configurée pour ce contrôleur");
    }
    return endpoint(row, null, resolve(row.restartTokenRef()));
  }

  private WifiControllerEndpoint endpoint(Row row, String readSecret, String restartSecret)
      throws WifiControllerException {
    URI uri = URI.create(row.baseUrl());
    try {
      guard.resolveAll(uri.getHost());
    } catch (ProbeTargetException e) {
      throw new WifiControllerException(Reason.UNREACHABLE, e.getMessage());
    }
    return new WifiControllerEndpoint(
        uri, row.controllerSite(), readSecret, restartSecret, row.caCertificate(), timeout);
  }

  private String resolve(String reference) throws WifiControllerException {
    try {
      return secrets.resolve(reference);
    } catch (IllegalStateException e) {
      throw new WifiControllerException(Reason.AUTH_REFUSED, e.getMessage());
    }
  }
}
