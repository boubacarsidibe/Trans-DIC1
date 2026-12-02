package sn.ept.transdic1.inventory.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.dto.WifiDtos.AccessPoint;
import sn.ept.transdic1.inventory.dto.WifiDtos.GridCell;
import sn.ept.transdic1.inventory.dto.WifiDtos.Report;
import sn.ept.transdic1.inventory.dto.WifiDtos.ZoneReport;

/**
 * Bornes Wi-Fi et rapport de la période (ADR 0062) : ce que vivent les élèves zone par zone (part
 * du temps sans Wi-Fi, signal), quand les bornes saturent (grille heure × jour), et comment le
 * Wi-Fi revient après une coupure de courant.
 */
@Service
public class WifiReportService {
  static final Duration STALE = Duration.ofMinutes(15);
  static final Duration MAX_PERIOD = Duration.ofDays(92);
  static final String ZONE = "Africa/Dakar";

  private final NamedParameterJdbcTemplate jdbc;
  private final SiteScope scope;
  private final Clock clock;

  public WifiReportService(NamedParameterJdbcTemplate jdbc, SiteScope scope, Clock clock) {
    this.jdbc = jdbc;
    this.scope = scope;
    this.clock = clock;
  }

  /** Paramètres communs : site demandé et périmètre de l'utilisateur. */
  private MapSqlParameterSource params(UUID siteId) {
    var restriction = scope.restriction();
    return new MapSqlParameterSource("site", siteId)
        .addValue("restricted", restriction.isPresent())
        .addValue("sites", restriction.map(s -> (Object) s).orElse(List.of(new UUID(0, 0))));
  }

  private static String siteFilter(String alias) {
    return " (CAST(:site AS uuid) IS NULL OR "
        + alias
        + ".site_id = :site) AND (NOT :restricted OR "
        + alias
        + ".site_id IN (:sites))";
  }

  private boolean nothingVisible() {
    return scope.restriction().map(Set::isEmpty).orElse(false);
  }

  // --- Bornes ------------------------------------------------------------------------------------

  @Transactional(readOnly = true)
  public List<AccessPoint> accessPoints(UUID siteId) {
    if (nothingVisible()) {
      return List.of();
    }
    var params = params(siteId).addValue("since", Timestamp.from(clock.instant().minus(STALE)));
    var latest = new HashMap<UUID, Map<String, Double>>();
    var lastAt = new HashMap<UUID, Instant>();
    jdbc.query(
        "SELECT e.id, last.metric_key, last.metric_value, last.collected_at FROM equipment e"
            + " CROSS JOIN unnest(ARRAY['ap.connected','ap.clients','ap.channel.util.2g',"
            + "  'ap.channel.util.5g','ap.uptime','ap.satisfaction']) AS k(key)"
            + " JOIN LATERAL (SELECT m.metric_key, m.metric_value, m.collected_at FROM metric m"
            + "  WHERE m.equipment_id = e.id AND m.metric_key = k.key AND m.collected_at >= :since"
            + "  ORDER BY m.collected_at DESC LIMIT 1) last ON TRUE"
            + " WHERE e.equipment_type = 'WIFI_ACCESS_POINT' AND"
            + siteFilter("e"),
        params,
        rs -> {
          UUID id = rs.getObject("id", UUID.class);
          latest
              .computeIfAbsent(id, k -> new HashMap<>())
              .put(rs.getString("metric_key"), rs.getDouble("metric_value"));
          Instant at = rs.getTimestamp("collected_at").toInstant();
          lastAt.merge(id, at, (a, b) -> a.isAfter(b) ? a : b);
        });
    return jdbc.query(
        "SELECT e.id, e.name, e.site_id, s.name AS site_name, e.zone,"
            + " (SELECT count(*) FROM wifi_sensor_association a WHERE a.access_point_id = e.id)"
            + "  AS sensors"
            + " FROM equipment e JOIN site s ON s.id = e.site_id"
            + " WHERE e.equipment_type = 'WIFI_ACCESS_POINT' AND"
            + siteFilter("e")
            + " ORDER BY s.name, e.name",
        params,
        (rs, n) -> {
          UUID id = rs.getObject("id", UUID.class);
          Map<String, Double> m = latest.getOrDefault(id, Map.of());
          Double connected = m.get("ap.connected");
          Double clients = m.get("ap.clients");
          Double uptime = m.get("ap.uptime");
          return new AccessPoint(
              id,
              rs.getString("name"),
              rs.getObject("site_id", UUID.class),
              rs.getString("site_name"),
              rs.getString("zone"),
              connected == null ? null : connected >= 100,
              clients == null ? null : clients.intValue(),
              m.get("ap.channel.util.2g"),
              m.get("ap.channel.util.5g"),
              uptime == null ? null : uptime.longValue(),
              m.get("ap.satisfaction"),
              rs.getInt("sensors"),
              lastAt.get(id));
        });
  }

  // --- Rapport -----------------------------------------------------------------------------------

  /** Rapport de la période ; sans dates, les 30 derniers jours. */
  @Transactional(readOnly = true)
  public Report report(UUID siteId, Instant from, Instant to) {
    Instant end = to == null ? clock.instant() : to;
    Instant start = from == null ? end.minus(Duration.ofDays(30)) : from;
    if (!start.isBefore(end) || Duration.between(start, end).compareTo(MAX_PERIOD) > 0) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Période invalide (début avant fin, 92 jours au plus)");
    }
    if (nothingVisible()) {
      return new Report(start, end, List.of(), List.of(), 0, null, 0);
    }
    var params =
        params(siteId)
            .addValue("from", Timestamp.from(start))
            .addValue("to", Timestamp.from(end))
            .addValue("tz", ZONE);
    Object[] power = powerReturns(params);
    return new Report(
        start, end, zones(params), grid(params), (int) power[0], (Double) power[1], (int) power[2]);
  }

  private List<ZoneReport> zones(MapSqlParameterSource params) {
    var zones = new ArrayList<ZoneReport>();
    jdbc.query(
        "SELECT s.name AS site_name, z.name AS zone,"
            + " (SELECT count(*) FROM equipment c WHERE c.site_id = z.site_id AND c.zone = z.name"
            + "   AND c.equipment_type = 'WIFI_SENSOR') AS sensors,"
            + " count(m.metric_value) FILTER (WHERE m.metric_key = 'wifi.ok') AS samples,"
            + " count(m.metric_value) FILTER (WHERE m.metric_key = 'wifi.ok' AND m.metric_value < 100)"
            + "  AS failures,"
            + " percentile_cont(0.5) WITHIN GROUP (ORDER BY m.metric_value)"
            + "  FILTER (WHERE m.metric_key = 'wifi.signal') AS signal"
            + " FROM wifi_zone z JOIN site s ON s.id = z.site_id"
            + " LEFT JOIN equipment e ON e.site_id = z.site_id AND e.zone = z.name"
            + "  AND e.equipment_type = 'WIFI_SENSOR'"
            + " LEFT JOIN metric m ON m.equipment_id = e.id"
            + "  AND m.metric_key IN ('wifi.ok', 'wifi.signal')"
            + "  AND m.collected_at >= :from AND m.collected_at < :to"
            + " WHERE"
            + siteFilter("z")
            + " GROUP BY s.name, z.site_id, z.name ORDER BY s.name, z.name",
        params,
        rs -> {
          long samples = rs.getLong("samples");
          long failures = rs.getLong("failures");
          double signal = rs.getDouble("signal");
          zones.add(
              new ZoneReport(
                  rs.getString("site_name"),
                  rs.getString("zone"),
                  rs.getInt("sensors"),
                  samples,
                  samples == 0 ? null : Math.round(1000.0 * failures / samples) / 10.0,
                  rs.wasNull() ? null : signal));
        });
    return zones;
  }

  private List<GridCell> grid(MapSqlParameterSource params) {
    return jdbc.query(
        "SELECT CAST(extract(isodow FROM m.collected_at AT TIME ZONE :tz) AS int) AS weekday,"
            + " CAST(extract(hour FROM m.collected_at AT TIME ZONE :tz) AS int) AS hour,"
            + " avg(m.metric_value) FILTER (WHERE m.metric_key = 'ap.clients') AS clients,"
            + " avg(m.metric_value) FILTER (WHERE m.metric_key LIKE 'ap.channel.util.%')"
            + "  AS channel"
            + " FROM metric m JOIN equipment e ON e.id = m.equipment_id"
            + " WHERE e.equipment_type = 'WIFI_ACCESS_POINT'"
            + "  AND m.metric_key IN ('ap.clients', 'ap.channel.util.2g', 'ap.channel.util.5g')"
            + "  AND m.collected_at >= :from AND m.collected_at < :to AND"
            + siteFilter("e")
            + " GROUP BY 1, 2 ORDER BY 1, 2",
        params,
        (rs, n) -> {
          double clients = rs.getDouble("clients");
          Double c = rs.wasNull() ? null : round(clients);
          double channel = rs.getDouble("channel");
          Double u = rs.wasNull() ? null : round(channel);
          return new GridCell(rs.getInt("weekday"), rs.getInt("hour"), c, u);
        });
  }

  /** Retours de courant de la période, durée moyenne de reprise et bilans « non revenu ». */
  private Object[] powerReturns(MapSqlParameterSource params) {
    return jdbc.queryForObject(
        "SELECT count(*) AS returns,"
            + " avg(extract(epoch FROM r.recovered_at - p.detected_at) / 60.0)"
            + "  FILTER (WHERE r.verdict = 'ALL_BACK') AS recovery,"
            + " count(*) FILTER (WHERE r.verdict = 'SOME_SILENT') AS silent"
            + " FROM power_return_event p LEFT JOIN wifi_recovery_review r ON r.event_id = p.id"
            + " WHERE p.detected_at >= :from AND p.detected_at < :to AND"
            + siteFilter("p"),
        params,
        (rs, n) -> {
          double recovery = rs.getDouble("recovery");
          return new Object[] {
            rs.getInt("returns"), rs.wasNull() ? null : round(recovery), rs.getInt("silent")
          };
        });
  }

  private static double round(double value) {
    return Math.round(value * 10.0) / 10.0;
  }
}
