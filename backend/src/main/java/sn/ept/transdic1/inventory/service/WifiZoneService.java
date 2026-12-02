package sn.ept.transdic1.inventory.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.dto.WifiDtos.Sensor;
import sn.ept.transdic1.inventory.dto.WifiDtos.Zone;
import sn.ept.transdic1.inventory.dto.WifiDtos.ZoneState;

/**
 * État du Wi-Fi par zone (ADR 0062), d'après le dernier relevé de chaque capteur de la zone.
 *
 * <p>Un relevé de plus de 15 minutes ne compte plus : une zone dont aucun capteur n'a mesuré
 * récemment est « inconnue », pas « en ligne ».
 */
@Service
public class WifiZoneService {
  static final Duration STALE = Duration.ofMinutes(15);
  private static final List<String> KEYS =
      List.of("wifi.ok", "wifi.signal", "wifi.dhcp.time", "wifi.gateway.loss");

  private final NamedParameterJdbcTemplate jdbc;
  private final SiteScope scope;
  private final Clock clock;

  public WifiZoneService(NamedParameterJdbcTemplate jdbc, SiteScope scope, Clock clock) {
    this.jdbc = jdbc;
    this.scope = scope;
    this.clock = clock;
  }

  private record SensorReading(UUID zoneId, UUID sensorId, String key, double value, Instant at) {}

  /** Zones visibles (périmètre par site), filtrées sur un site si {@code siteId} est donné. */
  @Transactional(readOnly = true)
  public List<Zone> zones(UUID siteId) {
    var restriction = scope.restriction();
    if (restriction.map(Set::isEmpty).orElse(false)) {
      return List.of();
    }
    var params =
        new MapSqlParameterSource("site", siteId)
            .addValue("restricted", restriction.isPresent())
            .addValue("sites", restriction.map(s -> (Object) s).orElse(List.of(new UUID(0, 0))))
            .addValue("since", Timestamp.from(clock.instant().minus(STALE)))
            .addValue("keys", KEYS);
    String filter =
        " WHERE (CAST(:site AS uuid) IS NULL OR z.site_id = :site)"
            + " AND (NOT :restricted OR z.site_id IN (:sites))";
    var zones = new LinkedHashMap<UUID, Object[]>();
    jdbc.query(
        "SELECT z.id, z.site_id, s.name AS site_name, z.name,"
            + " (SELECT count(*) FROM equipment e WHERE e.site_id = z.site_id AND e.zone = z.name"
            + "   AND e.equipment_type = 'WIFI_SENSOR') AS sensors"
            + " FROM wifi_zone z JOIN site s ON s.id = z.site_id"
            + filter
            + " ORDER BY s.name, z.name",
        params,
        rs -> {
          zones.put(
              rs.getObject("id", UUID.class),
              new Object[] {
                rs.getObject("site_id", UUID.class),
                rs.getString("site_name"),
                rs.getString("name"),
                rs.getInt("sensors")
              });
        });
    var sensorsByZone = new HashMap<UUID, List<Object[]>>();
    jdbc.query(
        "SELECT z.id AS zone_id, e.id, e.name FROM wifi_zone z"
            + " JOIN equipment e ON e.site_id = z.site_id AND e.zone = z.name"
            + "  AND e.equipment_type = 'WIFI_SENSOR'"
            + filter
            + " ORDER BY e.name",
        params,
        rs -> {
          sensorsByZone
              .computeIfAbsent(rs.getObject("zone_id", UUID.class), k -> new ArrayList<>())
              .add(new Object[] {rs.getObject("id", UUID.class), rs.getString("name")});
        });
    var readings = new ArrayList<SensorReading>();
    jdbc.query(
        "SELECT z.id AS zone_id, e.id AS sensor_id, last.metric_key, last.metric_value,"
            + " last.collected_at FROM wifi_zone z"
            + " JOIN equipment e ON e.site_id = z.site_id AND e.zone = z.name"
            + "  AND e.equipment_type = 'WIFI_SENSOR' AND e.monitoring_enabled"
            + " CROSS JOIN unnest(CAST(ARRAY[:keys] AS varchar[])) AS k(key)"
            + " JOIN LATERAL (SELECT m.metric_key, m.metric_value, m.collected_at FROM metric m"
            + "  WHERE m.equipment_id = e.id AND m.metric_key = k.key AND m.collected_at >= :since"
            + "  ORDER BY m.collected_at DESC LIMIT 1) last ON TRUE"
            + filter,
        params,
        rs -> {
          readings.add(
              new SensorReading(
                  rs.getObject("zone_id", UUID.class),
                  rs.getObject("sensor_id", UUID.class),
                  rs.getString("metric_key"),
                  rs.getDouble("metric_value"),
                  rs.getTimestamp("collected_at").toInstant()));
        });
    var result = new ArrayList<Zone>();
    zones.forEach(
        (id, row) -> {
          var mine = readings.stream().filter(r -> r.zoneId().equals(id)).toList();
          result.add(
              summarise(
                  id,
                  (UUID) row[0],
                  (String) row[1],
                  (String) row[2],
                  (int) row[3],
                  mine,
                  sensorsByZone.getOrDefault(id, List.of())));
        });
    return result;
  }

  private static Zone summarise(
      UUID id,
      UUID siteId,
      String siteName,
      String name,
      int sensors,
      List<SensorReading> rows,
      List<Object[]> declared) {
    Map<UUID, Boolean> ok = new HashMap<>();
    var signal = new ArrayList<Double>();
    var dhcp = new ArrayList<Double>();
    Double lossMax = null;
    Instant last = null;
    for (SensorReading r : rows) {
      switch (r.key()) {
        case "wifi.ok" -> ok.put(r.sensorId(), r.value() >= 100);
        case "wifi.signal" -> signal.add(r.value());
        case "wifi.dhcp.time" -> dhcp.add(r.value());
        case "wifi.gateway.loss" ->
            lossMax = lossMax == null ? r.value() : Math.max(lossMax, r.value());
        default -> {}
      }
      if (last == null || r.at().isAfter(last)) {
        last = r.at();
      }
    }
    int failing = (int) ok.values().stream().filter(v -> !v).count();
    return new Zone(
        id,
        siteId,
        siteName,
        name,
        state(ok.size(), failing),
        sensors,
        ok.size(),
        failing,
        median(signal),
        median(dhcp),
        lossMax,
        last,
        declared.stream()
            .map(s -> new Sensor((UUID) s[0], (String) s[1], ok.get((UUID) s[0])))
            .toList());
  }

  static ZoneState state(int measured, int failing) {
    if (measured == 0) {
      return ZoneState.UNKNOWN;
    }
    if (failing == measured) {
      return ZoneState.DOWN;
    }
    return failing > 0 ? ZoneState.DEGRADED : ZoneState.OK;
  }

  static Double median(List<Double> values) {
    if (values.isEmpty()) {
      return null;
    }
    var sorted = values.stream().sorted().toList();
    int middle = sorted.size() / 2;
    return sorted.size() % 2 == 1
        ? sorted.get(middle)
        : (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
  }
}
