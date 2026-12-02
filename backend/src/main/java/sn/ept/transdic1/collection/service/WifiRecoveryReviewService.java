package sn.ept.transdic1.collection.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import sn.ept.transdic1.alerting.domain.Severity;
import sn.ept.transdic1.alerting.service.AlertChange;
import sn.ept.transdic1.alerting.service.EventAlertService;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ReviewAccessPoint;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ReviewResponse;
import sn.ept.transdic1.collection.repository.WifiControllerRepository;
import sn.ept.transdic1.collection.repository.WifiControllerRepository.Row;
import sn.ept.transdic1.common.scheduling.JobGuard;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;

/**
 * Bilan de reprise du Wi-Fi après un retour de courant (ADR 0062, lot 3) : au délai du site (10 min
 * par défaut), chaque borne du site est-elle revenue ?
 *
 * <ul>
 *   <li>Avec un contrôleur : d'après {@code ap.connected} lu depuis la coupure. Contrôleur sans
 *       passage réussi depuis la coupure → bornes « inconnues », jamais « muettes » : on ne relance
 *       pas une borne sur la foi d'un contrôleur lui-même tombé.
 *   <li>Sans contrôleur : d'après la sonde ICMP ({@code probe.up}) de la borne.
 *   <li>Borne en maintenance ou non supervisée : ignorée.
 * </ul>
 *
 * Au moins une borne muette → une seule alerte « Wi-Fi non revenu après coupure » pour le site,
 * avec la liste des bornes, puis {@link WifiRecoveryNeeded} pour proposer leur relance.
 */
@Service
public class WifiRecoveryReviewService {
  private static final Logger LOG = LoggerFactory.getLogger(WifiRecoveryReviewService.class);
  public static final UUID ALERT_RULE_ID = UUID.fromString("6a1f0062-0000-4000-8000-000000000001");

  public enum Verdict {
    ALL_BACK,
    SOME_SILENT,
    UNKNOWN
  }

  public enum ApState {
    BACK,
    SILENT,
    UNKNOWN
  }

  private final JdbcTemplate jdbc;
  private final WifiControllerRepository controllers;
  private final EquipmentRepository equipments;
  private final EventAlertService eventAlerts;
  private final ApplicationEventPublisher publisher;
  private final SiteScope scope;
  private final JobGuard jobs;
  private final TransactionTemplate transaction;
  private final Clock clock;

  public WifiRecoveryReviewService(
      JdbcTemplate jdbc,
      WifiControllerRepository controllers,
      EquipmentRepository equipments,
      EventAlertService eventAlerts,
      ApplicationEventPublisher publisher,
      SiteScope scope,
      JobGuard jobs,
      TransactionTemplate transaction,
      Clock clock) {
    this.jdbc = jdbc;
    this.controllers = controllers;
    this.equipments = equipments;
    this.eventAlerts = eventAlerts;
    this.publisher = publisher;
    this.scope = scope;
    this.jobs = jobs;
    this.transaction = transaction;
    this.clock = clock;
  }

  /** Une borne du site et son état au bilan. */
  record ApResult(UUID id, String name, ApState state, Instant backAt) {}

  // --- Passe planifiée ---------------------------------------------------------------------------

  @Scheduled(fixedDelayString = "${wifi.recovery-review.tick-ms:60000}")
  public void scheduledReviews() {
    jobs.run(
        "wifi.recovery-review",
        Duration.ofMinutes(5),
        () -> {
          List<UUID> due =
              jdbc.queryForList(
                  "SELECT id FROM power_return_event WHERE reviewed_at IS NULL"
                      + " AND review_due_at <= ? ORDER BY review_due_at LIMIT 50",
                  UUID.class,
                  Timestamp.from(clock.instant()));
          for (UUID id : due) {
            try {
              review(id);
            } catch (RuntimeException e) {
              LOG.warn("Bilan de reprise {} non fait : {}", id, e.getClass().getSimpleName());
            }
          }
          return due.size();
        });
  }

  // --- Bilan -------------------------------------------------------------------------------------

  /** Fait le bilan d'un retour de courant (une seule fois) ; rend l'identifiant du bilan. */
  public Optional<UUID> review(UUID eventId) {
    Optional<UUID> reviewId = transaction.execute(t -> reviewInTransaction(eventId));
    reviewId.ifPresent(
        id -> {
          List<UUID> silent =
              jdbc.queryForList(
                  "SELECT equipment_id FROM wifi_recovery_review_ap WHERE review_id = ?"
                      + " AND state = 'SILENT'",
                  UUID.class,
                  id);
          if (!silent.isEmpty()) {
            publisher.publishEvent(new WifiRecoveryNeeded(id, silent));
          }
        });
    return reviewId;
  }

  private Optional<UUID> reviewInTransaction(UUID eventId) {
    var event =
        jdbc
            .query(
                "SELECT site_id, detected_at, reviewed_at FROM power_return_event WHERE id = ?"
                    + " FOR UPDATE",
                (rs, n) ->
                    new Object[] {
                      rs.getObject(1, UUID.class),
                      rs.getTimestamp(2).toInstant(),
                      rs.getTimestamp(3)
                    },
                eventId)
            .stream()
            .findFirst();
    if (event.isEmpty() || event.get()[2] != null) {
      return Optional.empty();
    }
    UUID siteId = (UUID) event.get()[0];
    Instant detectedAt = (Instant) event.get()[1];
    Instant now = clock.instant();
    Optional<Row> controller = controllers.findEnabledBySite(siteId);
    boolean controllerBlind =
        controller
            .map(
                c ->
                    c.consecutiveFailures() > 0
                        || c.lastSuccessAt() == null
                        || c.lastSuccessAt().isBefore(detectedAt))
            .orElse(false);

    List<ApResult> results = new ArrayList<>();
    Map<UUID, String> aps = new LinkedHashMap<>();
    jdbc.query(
        "SELECT id, name FROM equipment WHERE site_id = ? AND equipment_type = 'WIFI_ACCESS_POINT'"
            + " AND monitoring_enabled AND operational_status <> 'MAINTENANCE' ORDER BY name",
        rs -> {
          aps.put(rs.getObject(1, UUID.class), rs.getString(2));
        },
        siteId);
    String key = controller.isPresent() ? "ap.connected" : "probe.up";
    aps.forEach(
        (id, name) -> {
          if (controllerBlind) {
            results.add(new ApResult(id, name, ApState.UNKNOWN, null));
            return;
          }
          Double latest = latest(id, key, detectedAt);
          Instant backAt = firstBack(id, key, detectedAt);
          ApState state;
          if (latest == null) {
            // Contrôleur qui a répondu sans voir la borne : elle n'est pas revenue. Sans
            // contrôleur et sans sonde, on ne sait pas.
            state = controller.isPresent() ? ApState.SILENT : ApState.UNKNOWN;
          } else {
            state = latest >= 100 ? ApState.BACK : ApState.SILENT;
          }
          results.add(new ApResult(id, name, state, state == ApState.BACK ? backAt : null));
        });

    Verdict verdict = verdict(results);
    Instant recoveredAt =
        results.stream()
            .map(ApResult::backAt)
            .filter(java.util.Objects::nonNull)
            .max(Instant::compareTo)
            .orElse(null);
    UUID reviewId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO wifi_recovery_review (id, event_id, site_id, reviewed_at, verdict,"
            + " recovered_at) VALUES (?, ?, ?, ?, ?, ?)",
        reviewId,
        eventId,
        siteId,
        Timestamp.from(now),
        verdict.name(),
        recoveredAt == null ? null : Timestamp.from(recoveredAt));
    for (ApResult r : results) {
      jdbc.update(
          "INSERT INTO wifi_recovery_review_ap (review_id, equipment_id, state, back_at)"
              + " VALUES (?, ?, ?, ?)",
          reviewId,
          r.id(),
          r.state().name(),
          r.backAt() == null ? null : Timestamp.from(r.backAt()));
    }
    jdbc.update(
        "UPDATE power_return_event SET reviewed_at = ? WHERE id = ?", Timestamp.from(now), eventId);
    if (verdict == Verdict.SOME_SILENT) {
      openAlert(siteId, controller, results, now)
          .ifPresent(
              alertId ->
                  jdbc.update(
                      "UPDATE wifi_recovery_review SET alert_id = ? WHERE id = ?",
                      alertId,
                      reviewId));
    }
    return Optional.of(reviewId);
  }

  static Verdict verdict(List<ApResult> results) {
    if (results.stream().anyMatch(r -> r.state() == ApState.SILENT)) {
      return Verdict.SOME_SILENT;
    }
    if (results.isEmpty() || results.stream().anyMatch(r -> r.state() == ApState.UNKNOWN)) {
      return Verdict.UNKNOWN;
    }
    return Verdict.ALL_BACK;
  }

  private Double latest(UUID equipmentId, String key, Instant since) {
    return jdbc
        .query(
            "SELECT metric_value FROM metric WHERE equipment_id = ? AND metric_key = ?"
                + " AND collected_at >= ? ORDER BY collected_at DESC LIMIT 1",
            (rs, n) -> rs.getDouble(1),
            equipmentId,
            key,
            Timestamp.from(since))
        .stream()
        .findFirst()
        .orElse(null);
  }

  private Instant firstBack(UUID equipmentId, String key, Instant since) {
    return jdbc
        .query(
            "SELECT collected_at FROM metric WHERE equipment_id = ? AND metric_key = ?"
                + " AND collected_at >= ? AND metric_value >= 100 ORDER BY collected_at LIMIT 1",
            (rs, n) -> rs.getTimestamp(1).toInstant(),
            equipmentId,
            key,
            Timestamp.from(since))
        .stream()
        .findFirst()
        .orElse(null);
  }

  /**
   * Une seule alerte pour le site, portée par l'équipement du contrôleur s'il est déclaré, sinon
   * par la première borne muette.
   */
  private Optional<UUID> openAlert(
      UUID siteId, Optional<Row> controller, List<ApResult> results, Instant now) {
    List<ApResult> silent = results.stream().filter(r -> r.state() == ApState.SILENT).toList();
    UUID carrier =
        controller.map(Row::equipmentId).filter(equipments::existsById).orElse(silent.get(0).id());
    String names = silent.stream().map(ApResult::name).collect(Collectors.joining(", "));
    String message =
        "Wi-Fi non revenu après coupure : "
            + silent.size()
            + " borne(s) muette(s) sur "
            + results.size()
            + " — "
            + names;
    if (message.length() > 1000) {
      message = message.substring(0, 997) + "…";
    }
    String text = message;
    return equipments
        .findById(carrier)
        .flatMap(
            eq ->
                eventAlerts.raise(
                    eq, siteId, ALERT_RULE_ID, Severity.WARNING, text, Duration.ofMinutes(30), now))
        .map(AlertChange::alertId);
  }

  // --- Lecture -----------------------------------------------------------------------------------

  /** Les 50 derniers bilans visibles, les plus récents d'abord. */
  @Transactional(readOnly = true)
  public List<ReviewResponse> reviews(UUID siteId) {
    var restriction = scope.restriction();
    if (restriction.map(Set::isEmpty).orElse(false)) {
      return List.of();
    }
    List<Object[]> rows =
        jdbc.query(
            "SELECT r.id, r.site_id, s.name, e.detected_at, e.trigger, r.reviewed_at, r.verdict,"
                + " r.recovered_at, r.alert_id FROM wifi_recovery_review r"
                + " JOIN power_return_event e ON e.id = r.event_id JOIN site s ON s.id = r.site_id"
                + " WHERE (CAST(? AS uuid) IS NULL OR r.site_id = ?)"
                + " ORDER BY r.reviewed_at DESC LIMIT 200",
            (rs, n) ->
                new Object[] {
                  rs.getObject(1, UUID.class),
                  rs.getObject(2, UUID.class),
                  rs.getString(3),
                  rs.getTimestamp(4).toInstant(),
                  rs.getString(5),
                  rs.getTimestamp(6).toInstant(),
                  rs.getString(7),
                  rs.getTimestamp(8),
                  rs.getObject(9, UUID.class)
                },
            siteId,
            siteId);
    List<ReviewResponse> result = new ArrayList<>();
    for (Object[] r : rows) {
      UUID site = (UUID) r[1];
      if (restriction.map(ids -> !ids.contains(site)).orElse(false)) {
        continue;
      }
      UUID id = (UUID) r[0];
      Instant detected = (Instant) r[3];
      Timestamp recovered = (Timestamp) r[7];
      List<ReviewAccessPoint> aps =
          jdbc.query(
              "SELECT a.equipment_id, e.name, a.state FROM wifi_recovery_review_ap a"
                  + " JOIN equipment e ON e.id = a.equipment_id WHERE a.review_id = ?"
                  + " ORDER BY a.state DESC, e.name",
              (rs, n) ->
                  new ReviewAccessPoint(
                      rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)),
              id);
      result.add(
          new ReviewResponse(
              id,
              site,
              (String) r[2],
              detected,
              (String) r[4],
              (Instant) r[5],
              (String) r[6],
              recovered == null
                  ? null
                  : Math.round(Duration.between(detected, recovered.toInstant()).toSeconds() / 6.0)
                      / 10.0,
              (UUID) r[8],
              aps));
      if (result.size() == 50) {
        break;
      }
    }
    return result;
  }
}
