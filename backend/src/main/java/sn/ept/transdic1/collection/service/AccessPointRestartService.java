package sn.ept.transdic1.collection.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.alerting.service.CollectionAlertService;
import sn.ept.transdic1.audit.service.AuditService;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.RestartResponse;
import sn.ept.transdic1.collection.port.WifiControllerException;
import sn.ept.transdic1.collection.port.WifiControllerSource;
import sn.ept.transdic1.collection.repository.WifiControllerRepository;
import sn.ept.transdic1.collection.repository.WifiControllerRepository.Row;
import sn.ept.transdic1.common.scheduling.JobGuard;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;

/**
 * Relance d'une borne Wi-Fi par son contrôleur (ADR 0062, amendement de l'ADR 0057) : la seule
 * action permise sur un équipement réseau, et seulement par le contrôleur, avec sa clé de
 * redémarrage.
 *
 * <ul>
 *   <li>Seulement une borne ({@code WIFI_ACCESS_POINT}) d'un site dont le contrôleur a une clé de
 *       redémarrage ; jamais un commutateur, un routeur ni le contrôleur.
 *   <li>Automatique seulement après un bilan de reprise et si le contrôleur l'autorise ; sinon,
 *       approbation par un administrateur autre que le demandeur.
 *   <li>Deux relances automatiques par borne et par 24 h, puis approbation d'office ; une relance
 *       inefficace (borne toujours muette 5 min après) met aussi la suivante sous approbation et
 *       ouvre une alerte pour l'astreinte.
 *   <li>Cinq relances en même temps au plus par site : les suivantes attendent leur tour.
 *   <li>Contrôleur injoignable : la borne attend son retour, et la relance de la VM du contrôleur
 *       est demandée (sous approbation, ADR 0055) si elle est déclarée.
 * </ul>
 */
@Service
public class AccessPointRestartService {
  private static final Logger LOG = LoggerFactory.getLogger(AccessPointRestartService.class);
  private static final String AUDIT_TARGET = "WIFI_ACCESS_POINT";
  public static final String SYSTEM = "système";
  static final int AUTO_PER_DAY = 2;
  static final int CONCURRENT_PER_SITE = 5;
  static final Duration VERIFY_WITHIN = Duration.ofMinutes(5);

  /** Une mesure « connectée » prise trop tôt après l'ordre peut précéder le redémarrage. */
  static final Duration SETTLE = Duration.ofSeconds(60);

  private static final List<String> OPEN =
      List.of("PENDING_APPROVAL", "QUEUED", "WAITING_CONTROLLER", "SENT");

  public enum Reason {
    POWER_RETURN_REVIEW,
    MANUAL
  }

  private final JdbcTemplate jdbc;
  private final WifiControllerRepository controllers;
  private final WifiControllerCollectionService collection;
  private final HypervisorActionService vmActions;
  private final EquipmentRepository equipments;
  private final CollectionAlertService collectionAlerts;
  private final AuditService audit;
  private final SiteScope scope;
  private final JobGuard jobs;
  private final TransactionTemplate transaction;
  private final Clock clock;

  public AccessPointRestartService(
      JdbcTemplate jdbc,
      WifiControllerRepository controllers,
      WifiControllerCollectionService collection,
      HypervisorActionService vmActions,
      EquipmentRepository equipments,
      CollectionAlertService collectionAlerts,
      AuditService audit,
      SiteScope scope,
      JobGuard jobs,
      TransactionTemplate transaction,
      Clock clock) {
    this.jdbc = jdbc;
    this.controllers = controllers;
    this.collection = collection;
    this.vmActions = vmActions;
    this.equipments = equipments;
    this.collectionAlerts = collectionAlerts;
    this.audit = audit;
    this.scope = scope;
    this.jobs = jobs;
    this.transaction = transaction;
    this.clock = clock;
  }

  // --- Demandes ----------------------------------------------------------------------------------

  /** Après un bilan de reprise : une demande par borne muette (refus silencieux sinon). */
  @EventListener
  public void onRecoveryNeeded(WifiRecoveryNeeded event) {
    for (UUID ap : event.silentAccessPoints()) {
      try {
        request(ap, Reason.POWER_RETURN_REVIEW, SYSTEM, null, event.reviewId());
      } catch (ResponseStatusException e) {
        LOG.info("Relance de la borne {} non demandée : {}", ap, e.getReason());
      }
    }
  }

  /** Demande manuelle d'un opérateur, toujours sous approbation. */
  public RestartResponse requestManual(UUID accessPointId, String motive) {
    String by = currentUsername();
    return request(accessPointId, Reason.MANUAL, by == null ? "inconnu" : by, motive, null);
  }

  /** Crée la demande ; la relance part tout de suite si elle est automatique et qu'il y a place. */
  public RestartResponse request(
      UUID accessPointId, Reason reason, String requestedBy, String motive, UUID reviewId) {
    UUID id =
        transaction.execute(t -> create(accessPointId, reason, requestedBy, motive, reviewId));
    dispatch();
    return get(id);
  }

  private UUID create(
      UUID accessPointId, Reason reason, String requestedBy, String motive, UUID reviewId) {
    var ap =
        jdbc
            .query(
                "SELECT site_id, equipment_type, name, mac_address FROM equipment WHERE id = ?",
                (rs, n) ->
                    new String[] {
                      rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)
                    },
                accessPointId)
            .stream()
            .findFirst()
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Équipement introuvable"));
    UUID siteId = UUID.fromString(ap[0]);
    if (reason == Reason.MANUAL) {
      scope.requireAssignable(siteId);
    }
    if (!"WIFI_ACCESS_POINT".equals(ap[1])) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT,
          "Seule une borne Wi-Fi peut être relancée, et par son contrôleur : jamais un"
              + " commutateur, un routeur ni un contrôleur (ADR 0057).");
    }
    Row controller =
        controllers
            .findEnabledBySite(siteId)
            .filter(c -> c.restartTokenRef() != null)
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Aucun contrôleur Wi-Fi avec clé de redémarrage pour le site de cette"
                            + " borne."));
    if (accessPointId.equals(controller.equipmentId())) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Le contrôleur ne se relance pas lui-même.");
    }
    jdbc.query(
        "SELECT pg_advisory_xact_lock(?)", rs -> {}, ("ap-restart:" + accessPointId).hashCode());
    if (count(
            "SELECT count(*) FROM wifi_ap_restart WHERE access_point_id = ? AND state IN ("
                + placeholders(OPEN.size())
                + ")",
            concat(accessPointId, OPEN))
        > 0) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Une relance est déjà en cours pour cette borne.");
    }
    Instant now = clock.instant();
    Timestamp dayAgo = Timestamp.from(now.minus(Duration.ofHours(24)));
    boolean wantsAuto =
        reason == Reason.POWER_RETURN_REVIEW && controller.autoRestartAfterPowerReturn();
    boolean forced = false;
    if (wantsAuto) {
      int autoToday =
          count(
              "SELECT count(*) FROM wifi_ap_restart WHERE access_point_id = ? AND automatic"
                  + " AND requested_at > ?",
              accessPointId,
              dayAgo);
      int ineffective =
          count(
              "SELECT count(*) FROM wifi_ap_restart WHERE access_point_id = ?"
                  + " AND state = 'INEFFECTIVE' AND requested_at > ?",
              accessPointId,
              dayAgo);
      forced = autoToday >= AUTO_PER_DAY || ineffective > 0;
    }
    boolean automatic = wantsAuto && !forced;
    String state;
    if (!automatic) {
      state = "PENDING_APPROVAL";
    } else if (controller.consecutiveFailures() > 0) {
      state = "WAITING_CONTROLLER";
    } else {
      state = "QUEUED";
    }
    UUID id = UUID.randomUUID();
    String outcome = null;
    if ("WAITING_CONTROLLER".equals(state)) {
      outcome = askVmRestart(controller);
    }
    jdbc.update(
        "INSERT INTO wifi_ap_restart (id, access_point_id, controller_id, site_id, review_id,"
            + " reason, state, automatic, forced_approval, motive, requested_by, requested_at,"
            + " outcome) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        id,
        accessPointId,
        controller.id(),
        siteId,
        reviewId,
        reason.name(),
        state,
        automatic,
        forced,
        motive == null ? null : truncate(motive.strip(), 300),
        truncate(requestedBy, 64),
        Timestamp.from(now),
        outcome);
    audit.record(
        "AP_RESTART_REQUESTED",
        AUDIT_TARGET,
        accessPointId,
        "borne=" + ap[2] + " motif=" + reason + " automatique=" + automatic);
    if (forced) {
      audit.record(
          "AP_RESTART_FORCED_APPROVAL",
          AUDIT_TARGET,
          accessPointId,
          "borne=" + ap[2] + " : limite de relances automatiques ou relance inefficace");
    }
    return id;
  }

  /** Contrôleur injoignable : demander d'abord la relance de sa VM, si elle est déclarée. */
  private String askVmRestart(Row controller) {
    if (controller.vmEquipmentId() == null) {
      return "Contrôleur injoignable : la relance partira à son retour.";
    }
    var vm =
        jdbc.query(
            "SELECT id, connector_id FROM hypervisor_resource WHERE equipment_id = ?"
                + " AND kind = 'VM' AND status = 'PRESENT'",
            (rs, n) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)},
            controller.vmEquipmentId());
    if (vm.isEmpty()) {
      return "Contrôleur injoignable et VM introuvable chez l'hyperviseur : relancez-la à la main.";
    }
    try {
      vmActions.request(
          vm.get(0)[1],
          vm.get(0)[0],
          "Contrôleur Wi-Fi " + controller.name() + " injoignable : bornes en attente de relance");
      return "Contrôleur injoignable : relance de sa VM demandée (à approuver dans Hyperviseurs).";
    } catch (RuntimeException e) {
      return "Contrôleur injoignable : relance de sa VM à demander dans Hyperviseurs.";
    }
  }

  // --- Décisions ---------------------------------------------------------------------------------

  public RestartResponse approve(UUID id) {
    String by = currentUsername();
    transaction.executeWithoutResult(
        t -> {
          Pending p = pending(id);
          if (by != null && by.equals(p.requestedBy())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT, "Un autre administrateur que le demandeur doit approuver.");
          }
          Row controller = controllers.findById(p.controllerId()).orElse(null);
          boolean waiting = controller == null || controller.consecutiveFailures() > 0;
          jdbc.update(
              "UPDATE wifi_ap_restart SET state = ?, decided_by = ?, decided_at = ?, outcome = ?"
                  + " WHERE id = ?",
              waiting ? "WAITING_CONTROLLER" : "QUEUED",
              by,
              Timestamp.from(clock.instant()),
              waiting && controller != null ? askVmRestart(controller) : null,
              id);
        });
    dispatch();
    return get(id);
  }

  public RestartResponse reject(UUID id) {
    String by = currentUsername();
    transaction.executeWithoutResult(
        t -> {
          pending(id);
          Instant now = clock.instant();
          jdbc.update(
              "UPDATE wifi_ap_restart SET state = 'REJECTED', decided_by = ?, decided_at = ?,"
                  + " finished_at = ? WHERE id = ?",
              by,
              Timestamp.from(now),
              Timestamp.from(now),
              id);
        });
    return get(id);
  }

  private record Pending(UUID controllerId, UUID siteId, String requestedBy) {}

  private Pending pending(UUID id) {
    Pending p =
        jdbc
            .query(
                "SELECT controller_id, site_id, requested_by FROM wifi_ap_restart WHERE id = ?"
                    + " AND state = 'PENDING_APPROVAL' FOR UPDATE",
                (rs, n) ->
                    new Pending(
                        rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)),
                id)
            .stream()
            .findFirst()
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Aucune demande en attente de décision"));
    scope.requireAssignable(p.siteId());
    return p;
  }

  // --- Envoi et vérification ---------------------------------------------------------------------

  @Scheduled(fixedDelayString = "${wifi.ap-restart.tick-ms:30000}")
  public void scheduledRun() {
    jobs.run(
        "wifi.ap-restart",
        Duration.ofMinutes(5),
        () -> {
          int sent = dispatch();
          verify();
          return sent;
        });
  }

  /**
   * Remet en file les bornes dont le contrôleur répond de nouveau, puis envoie les relances en
   * attente, cinq en même temps au plus par site. Rend le nombre d'ordres envoyés.
   */
  public int dispatch() {
    jdbc.update(
        "UPDATE wifi_ap_restart r SET state = 'QUEUED' FROM wifi_controller c"
            + " WHERE c.id = r.controller_id AND r.state = 'WAITING_CONTROLLER'"
            + " AND c.consecutive_failures = 0 AND c.last_success_at IS NOT NULL");
    List<UUID> queued =
        jdbc.queryForList(
            "SELECT id FROM wifi_ap_restart WHERE state = 'QUEUED' ORDER BY requested_at LIMIT 200",
            UUID.class);
    int sent = 0;
    for (UUID id : queued) {
      Optional<String[]> claimed = transaction.execute(t -> claim(id));
      if (claimed == null || claimed.isEmpty()) {
        continue;
      }
      if (send(id, claimed.get())) {
        sent++;
      }
    }
    return sent;
  }

  /** Réserve une place parmi les cinq du site ; rend la MAC de la borne et le contrôleur. */
  private Optional<String[]> claim(UUID id) {
    var row =
        jdbc
            .query(
                "SELECT r.site_id, r.controller_id, e.mac_address, e.name FROM wifi_ap_restart r"
                    + " JOIN equipment e ON e.id = r.access_point_id"
                    + " WHERE r.id = ? AND r.state = 'QUEUED' FOR UPDATE OF r",
                (rs, n) ->
                    new String[] {
                      rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)
                    },
                id)
            .stream()
            .findFirst();
    if (row.isEmpty()) {
      return Optional.empty();
    }
    UUID siteId = UUID.fromString(row.get()[0]);
    jdbc.query(
        "SELECT pg_advisory_xact_lock(?)", rs -> {}, ("ap-restart-site:" + siteId).hashCode());
    int inFlight =
        count("SELECT count(*) FROM wifi_ap_restart WHERE site_id = ? AND state = 'SENT'", siteId);
    if (inFlight >= CONCURRENT_PER_SITE) {
      return Optional.empty();
    }
    Instant now = clock.instant();
    jdbc.update(
        "UPDATE wifi_ap_restart SET state = 'SENT', sent_at = ?, verify_due_at = ? WHERE id = ?",
        Timestamp.from(now),
        Timestamp.from(now.plus(VERIFY_WITHIN)),
        id);
    return row;
  }

  /** L'ordre au contrôleur, hors transaction. */
  private boolean send(UUID id, String[] row) {
    UUID controllerId = UUID.fromString(row[1]);
    String mac = row[2];
    Row controller = controllers.findById(controllerId).orElse(null);
    try {
      if (controller == null) {
        throw new WifiControllerException(
            sn.ept.transdic1.collection.port.HypervisorSourceException.Reason.INVALID_RESPONSE,
            "Contrôleur supprimé");
      }
      if (mac == null) {
        throw new WifiControllerException(
            sn.ept.transdic1.collection.port.HypervisorSourceException.Reason.INVALID_RESPONSE,
            "Adresse MAC de la borne inconnue : le contrôleur ne l'a pas encore vue");
      }
      WifiControllerSource source = collection.source(controller.kind());
      source.restart(collection.restartEndpoint(controller), mac);
      jdbc.update(
          "UPDATE wifi_ap_restart SET outcome = ? WHERE id = ?",
          "Ordre accepté par le contrôleur",
          id);
      return true;
    } catch (WifiControllerException e) {
      Instant now = clock.instant();
      if (e.meansUnreachable()) {
        jdbc.update(
            "UPDATE wifi_ap_restart SET state = 'WAITING_CONTROLLER', sent_at = NULL,"
                + " verify_due_at = NULL, outcome = ? WHERE id = ?",
            truncate("Contrôleur injoignable : " + e.getMessage(), 500),
            id);
      } else {
        jdbc.update(
            "UPDATE wifi_ap_restart SET state = 'FAILED', finished_at = ?, outcome = ? WHERE id = ?",
            Timestamp.from(now),
            truncate("Ordre refusé : " + e.getMessage(), 500),
            id);
      }
      LOG.warn("Relance de la borne {} non envoyée : {}", row[3], e.reason());
      return false;
    }
  }

  /** Borne revenue dans les 5 min → efficace ; sinon inefficace, et alerte pour l'astreinte. */
  public int verify() {
    Instant now = clock.instant();
    List<Object[]> sent =
        jdbc.query(
            "SELECT r.id, r.access_point_id, r.sent_at, r.verify_due_at, e.name"
                + " FROM wifi_ap_restart r JOIN equipment e ON e.id = r.access_point_id"
                + " WHERE r.state = 'SENT'",
            (rs, n) ->
                new Object[] {
                  rs.getObject(1, UUID.class),
                  rs.getObject(2, UUID.class),
                  rs.getTimestamp(3).toInstant(),
                  rs.getTimestamp(4).toInstant(),
                  rs.getString(5)
                });
    int done = 0;
    for (Object[] r : sent) {
      UUID id = (UUID) r[0];
      UUID ap = (UUID) r[1];
      Instant sentAt = (Instant) r[2];
      Instant due = (Instant) r[3];
      String name = (String) r[4];
      boolean back =
          count(
                  "SELECT count(*) FROM metric WHERE equipment_id = ? AND metric_key = 'ap.connected'"
                      + " AND metric_value >= 100 AND collected_at >= ?",
                  ap,
                  Timestamp.from(sentAt.plus(SETTLE)))
              > 0;
      if (back) {
        transaction.executeWithoutResult(
            t -> {
              jdbc.update(
                  "UPDATE wifi_ap_restart SET state = 'VERIFIED', finished_at = ?,"
                      + " outcome = 'Borne revenue après la relance' WHERE id = ?",
                  Timestamp.from(now),
                  id);
              audit.record("AP_RESTART_DONE", AUDIT_TARGET, ap, "borne=" + name + " efficace");
            });
        done++;
      } else if (!now.isBefore(due)) {
        transaction.executeWithoutResult(
            t -> {
              jdbc.update(
                  "UPDATE wifi_ap_restart SET state = 'INEFFECTIVE', finished_at = ?,"
                      + " outcome = 'Borne toujours muette 5 min après la relance' WHERE id = ?",
                  Timestamp.from(now),
                  id);
              audit.record("AP_RESTART_DONE", AUDIT_TARGET, ap, "borne=" + name + " inefficace");
              equipments
                  .findById(ap)
                  .ifPresent(
                      eq ->
                          collectionAlerts.reportFailure(
                              eq,
                              "Borne Wi-Fi "
                                  + name
                                  + " toujours muette après sa relance : intervention sur place"
                                  + " nécessaire",
                              now));
            });
        done++;
      }
    }
    return done;
  }

  // --- Lecture -----------------------------------------------------------------------------------

  public RestartResponse get(UUID id) {
    return jdbc.query(SELECT + " WHERE r.id = ?", AccessPointRestartService::row, id).stream()
        .findFirst()
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Relance introuvable"));
  }

  /** Les 100 dernières relances visibles. */
  public List<RestartResponse> list(UUID siteId) {
    var restriction = scope.restriction();
    if (restriction.map(Set::isEmpty).orElse(false)) {
      return List.of();
    }
    return jdbc
        .query(
            SELECT
                + " WHERE (CAST(? AS uuid) IS NULL OR r.site_id = ?)"
                + " ORDER BY r.requested_at DESC LIMIT 300",
            AccessPointRestartService::row,
            siteId,
            siteId)
        .stream()
        .filter(r -> restriction.map(ids -> ids.contains(r.siteId())).orElse(true))
        .limit(100)
        .toList();
  }

  private static final String SELECT =
      "SELECT r.id, r.access_point_id, e.name, r.site_id, r.reason, r.state, r.automatic,"
          + " r.forced_approval, r.motive, r.requested_by, r.requested_at, r.decided_by,"
          + " r.sent_at, r.finished_at, r.outcome FROM wifi_ap_restart r"
          + " JOIN equipment e ON e.id = r.access_point_id";

  private static RestartResponse row(ResultSet rs, int n) throws SQLException {
    return new RestartResponse(
        rs.getObject("id", UUID.class),
        rs.getObject("access_point_id", UUID.class),
        rs.getString("name"),
        rs.getObject("site_id", UUID.class),
        rs.getString("reason"),
        rs.getString("state"),
        rs.getBoolean("automatic"),
        rs.getBoolean("forced_approval"),
        rs.getString("motive"),
        rs.getString("requested_by"),
        rs.getTimestamp("requested_at").toInstant(),
        rs.getString("decided_by"),
        instant(rs, "sent_at"),
        instant(rs, "finished_at"),
        rs.getString("outcome"));
  }

  // --- Outils ------------------------------------------------------------------------------------

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    Timestamp t = rs.getTimestamp(column);
    return t == null ? null : t.toInstant();
  }

  private int count(String sql, Object... args) {
    Integer n = jdbc.queryForObject(sql, Integer.class, args);
    return n == null ? 0 : n;
  }

  private static String placeholders(int n) {
    return String.join(", ", java.util.Collections.nCopies(n, "?"));
  }

  private static Object[] concat(Object first, List<String> rest) {
    Object[] all = new Object[rest.size() + 1];
    all[0] = first;
    for (int i = 0; i < rest.size(); i++) {
      all[i + 1] = rest.get(i);
    }
    return all;
  }

  private static String truncate(String value, int max) {
    return value == null || value.length() <= max ? value : value.substring(0, max);
  }

  private static String currentUsername() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getName() == null) {
      return null;
    }
    return truncate(auth.getName(), 64);
  }
}
