package sn.ept.transdic1.collection.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import sn.ept.transdic1.common.scheduling.JobGuard;

/**
 * Détection du retour du courant sur un site (ADR 0062, lot 3).
 *
 * <p>Deux déclencheurs : plusieurs équipements distincts du site qui redémarrent dans la fenêtre du
 * site (3 en 10 min par défaut ; trap {@code coldStart}/{@code warmStart} ou {@code system.uptime}
 * qui retombe), ou un onduleur qui repasse sur le secteur ({@code ups.input.voltage} ≥ 180 V après
 * une valeur &lt; 100 V). Un seul fait par fenêtre : les vagues suivantes d'une même coupure ne
 * refont pas de fait, donc pas de second bilan.
 *
 * <p>La passe planifiée relit les 15 dernières minutes à chaque fois : elle est idempotente
 * (signaux dédoublonnés, fait unique par fenêtre) et rattrape les mesures arrivées en retard.
 */
@Service
public class PowerReturnDetectionService {
  private static final Logger LOG = LoggerFactory.getLogger(PowerReturnDetectionService.class);
  static final double UPS_OFF_BELOW = 100.0;
  static final double UPS_BACK_FROM = 180.0;
  static final Duration LOOKBACK = Duration.ofMinutes(15);
  private static final List<String> REBOOT_TRAPS =
      List.of("1.3.6.1.6.3.1.1.5.1", "1.3.6.1.6.3.1.1.5.2");

  private final JdbcTemplate jdbc;
  private final JobGuard jobs;
  private final TransactionTemplate transaction;
  private final Clock clock;

  public PowerReturnDetectionService(
      JdbcTemplate jdbc, JobGuard jobs, TransactionTemplate transaction, Clock clock) {
    this.jdbc = jdbc;
    this.jobs = jobs;
    this.transaction = transaction;
    this.clock = clock;
  }

  /** Réglages du site : redémarrages, fenêtre et délai du bilan. */
  record SiteSettings(UUID siteId, int reboots, Duration window, Duration review) {}

  private record Signal(UUID equipmentId, Instant at, boolean ups) {}

  // --- Passe planifiée ---------------------------------------------------------------------------

  @Scheduled(fixedDelayString = "${wifi.power-return.tick-ms:60000}")
  public void scheduledScan() {
    jobs.run("wifi.power-return", Duration.ofMinutes(5), this::scan);
  }

  /** Relit les signaux récents et crée les faits ; rend le nombre de faits créés. */
  public int scan() {
    Instant now = clock.instant();
    Timestamp since = Timestamp.from(now.minus(LOOKBACK));
    Timestamp history = Timestamp.from(now.minus(LOOKBACK).minus(Duration.ofHours(2)));
    Timestamp until = Timestamp.from(now);
    List<Signal> signals = new ArrayList<>();
    jdbc.query(
        "SELECT equipment_id, received_at FROM network_event WHERE trap_oid IN (?, ?)"
            + " AND received_at > ? AND received_at <= ?",
        rs -> {
          signals.add(
              new Signal(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), false));
        },
        REBOOT_TRAPS.get(0),
        REBOOT_TRAPS.get(1),
        since,
        until);
    jdbc.query(
        "SELECT equipment_id, collected_at FROM (SELECT equipment_id, collected_at, metric_value,"
            + " lag(metric_value) OVER (PARTITION BY equipment_id ORDER BY collected_at) AS prev"
            + " FROM metric WHERE metric_key = 'system.uptime' AND collected_at > ?"
            + " AND collected_at <= ?) t"
            + " WHERE collected_at > ? AND prev IS NOT NULL AND metric_value < prev",
        rs -> {
          signals.add(
              new Signal(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), false));
        },
        history,
        until,
        since);
    jdbc.query(
        "SELECT equipment_id, collected_at FROM (SELECT equipment_id, collected_at, metric_value,"
            + " lag(metric_value) OVER (PARTITION BY equipment_id ORDER BY collected_at) AS prev"
            + " FROM metric WHERE metric_key = 'ups.input.voltage' AND collected_at > ?"
            + " AND collected_at <= ?) t"
            + " WHERE collected_at > ? AND prev < ? AND metric_value >= ?",
        rs -> {
          signals.add(
              new Signal(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), true));
        },
        history,
        until,
        since,
        UPS_OFF_BELOW,
        UPS_BACK_FROM);
    signals.sort(Comparator.comparing(Signal::at));
    int created = 0;
    for (Signal s : signals) {
      try {
        Optional<UUID> event =
            transaction.execute(
                t ->
                    s.ups()
                        ? onUpsBack(s.equipmentId(), s.at())
                        : onReboot(s.equipmentId(), s.at()));
        if (event != null && event.isPresent()) {
          created++;
        }
      } catch (RuntimeException e) {
        LOG.warn("Signal de courant non traité : {}", e.getClass().getSimpleName());
      }
    }
    return created;
  }

  // --- Signaux -----------------------------------------------------------------------------------

  /** Un équipement a redémarré ; rend le fait « retour de courant » s'il vient d'être créé. */
  @Transactional
  public Optional<UUID> onReboot(UUID equipmentId, Instant at) {
    Optional<SiteSettings> site = settingsOf(equipmentId);
    if (site.isEmpty()) {
      return Optional.empty();
    }
    SiteSettings s = site.get();
    record(equipmentId, s.siteId(), "REBOOT", at);
    Integer rebooted =
        jdbc.queryForObject(
            "SELECT count(DISTINCT equipment_id) FROM power_signal WHERE site_id = ?"
                + " AND kind = 'REBOOT' AND signalled_at > ? AND signalled_at <= ?",
            Integer.class,
            s.siteId(),
            Timestamp.from(at.minus(s.window())),
            Timestamp.from(at));
    if (rebooted == null || rebooted < s.reboots()) {
      return Optional.empty();
    }
    return create(s, at, "REBOOT_BURST", rebooted);
  }

  /** Un onduleur vient de repasser sur le secteur. */
  @Transactional
  public Optional<UUID> onUpsInput(
      UUID equipmentId, double previousVolts, double volts, Instant at) {
    if (!(previousVolts < UPS_OFF_BELOW && volts >= UPS_BACK_FROM)) {
      return Optional.empty();
    }
    return onUpsBack(equipmentId, at);
  }

  private Optional<UUID> onUpsBack(UUID equipmentId, Instant at) {
    Optional<SiteSettings> site = settingsOf(equipmentId);
    if (site.isEmpty()) {
      return Optional.empty();
    }
    record(equipmentId, site.get().siteId(), "UPS", at);
    return create(site.get(), at, "UPS", 1);
  }

  /** Crée le fait, sauf s'il en existe déjà un dans la fenêtre (même coupure, autre vague). */
  private Optional<UUID> create(SiteSettings s, Instant at, String trigger, int count) {
    jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {}, ("power:" + s.siteId()).hashCode());
    Integer recent =
        jdbc.queryForObject(
            "SELECT count(*) FROM power_return_event WHERE site_id = ? AND detected_at > ?"
                + " AND detected_at <= ?",
            Integer.class,
            s.siteId(),
            Timestamp.from(at.minus(s.window())),
            Timestamp.from(at.plus(s.window())));
    if (recent != null && recent > 0) {
      return Optional.empty();
    }
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO power_return_event (id, site_id, detected_at, trigger, equipment_count,"
            + " review_due_at) VALUES (?, ?, ?, ?, ?, ?)",
        id,
        s.siteId(),
        Timestamp.from(at),
        trigger,
        count,
        Timestamp.from(at.plus(s.review())));
    LOG.info("Retour de courant détecté sur le site {} ({})", s.siteId(), trigger);
    return Optional.of(id);
  }

  private void record(UUID equipmentId, UUID siteId, String kind, Instant at) {
    jdbc.update(
        "INSERT INTO power_signal (equipment_id, site_id, kind, signalled_at) VALUES (?, ?, ?, ?)"
            + " ON CONFLICT DO NOTHING",
        equipmentId,
        siteId,
        kind,
        Timestamp.from(at));
  }

  private Optional<SiteSettings> settingsOf(UUID equipmentId) {
    return jdbc
        .query(
            "SELECT s.id, s.power_return_reboots, s.power_return_window_minutes,"
                + " s.power_return_review_minutes FROM equipment e JOIN site s ON s.id = e.site_id"
                + " WHERE e.id = ?",
            (rs, n) ->
                new SiteSettings(
                    rs.getObject(1, UUID.class),
                    rs.getInt(2),
                    Duration.ofMinutes(rs.getInt(3)),
                    Duration.ofMinutes(rs.getInt(4))),
            equipmentId)
        .stream()
        .findFirst();
  }
}
