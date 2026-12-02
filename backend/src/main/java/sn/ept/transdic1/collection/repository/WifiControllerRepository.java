package sn.ept.transdic1.collection.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import sn.ept.transdic1.inventory.domain.WifiControllerKind;

/** Contrôleurs Wi-Fi (ADR 0062) et bornes qu'ils proposent d'inventorier. */
@Repository
public class WifiControllerRepository {
  private static final String COLUMNS =
      "c.id, c.name, c.site_id, s.name AS site_name, c.kind, c.base_url, c.controller_site,"
          + " c.read_token_ref, c.restart_token_ref, c.ca_certificate, c.equipment_id,"
          + " c.vm_equipment_id, c.interval_seconds, c.enabled, c.auto_restart_after_power_return,"
          + " c.last_run_at, c.last_success_at, c.last_error, c.consecutive_failures";
  private static final String FROM = " FROM wifi_controller c JOIN site s ON s.id = c.site_id";

  /** Une ligne de configuration, telle que stockée. */
  public record Row(
      UUID id,
      String name,
      UUID siteId,
      String siteName,
      WifiControllerKind kind,
      String baseUrl,
      String controllerSite,
      String readTokenRef,
      String restartTokenRef,
      String caCertificate,
      UUID equipmentId,
      UUID vmEquipmentId,
      int intervalSeconds,
      boolean enabled,
      boolean autoRestartAfterPowerReturn,
      Instant lastRunAt,
      Instant lastSuccessAt,
      String lastError,
      int consecutiveFailures) {

    /** Vrai quand l'intervalle est écoulé depuis le dernier passage. */
    public boolean isDue(Instant now) {
      return lastRunAt == null || !lastRunAt.plusSeconds(intervalSeconds).isAfter(now);
    }
  }

  /** Ce que l'on enregistre ; les états de passage sont gérés à part. */
  public record Settings(
      String name,
      UUID siteId,
      WifiControllerKind kind,
      String baseUrl,
      String controllerSite,
      String readTokenRef,
      String restartTokenRef,
      String caCertificate,
      UUID equipmentId,
      UUID vmEquipmentId,
      int intervalSeconds,
      boolean enabled,
      boolean autoRestartAfterPowerReturn) {}

  /** Une borne vue par le contrôleur, absente de l'inventaire. */
  public record Proposal(String mac, String ip, String name, Instant seenAt) {}

  private final JdbcTemplate jdbc;

  public WifiControllerRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Row> findAll() {
    return jdbc.query(
        "SELECT " + COLUMNS + FROM + " ORDER BY s.name, c.name", WifiControllerRepository::row);
  }

  public List<Row> findBySites(List<UUID> siteIds) {
    if (siteIds.isEmpty()) {
      return List.of();
    }
    return jdbc.query(
        "SELECT " + COLUMNS + FROM + " WHERE c.site_id = ANY(?) ORDER BY s.name, c.name",
        WifiControllerRepository::row,
        (Object) siteIds.toArray(UUID[]::new));
  }

  public List<Row> findEnabled() {
    return jdbc.query(
        "SELECT " + COLUMNS + FROM + " WHERE c.enabled", WifiControllerRepository::row);
  }

  public Optional<Row> findById(UUID id) {
    return jdbc
        .query("SELECT " + COLUMNS + FROM + " WHERE c.id = ?", WifiControllerRepository::row, id)
        .stream()
        .findFirst();
  }

  /** Le contrôleur d'un site (le premier actif), pour relancer une borne de ce site. */
  public Optional<Row> findEnabledBySite(UUID siteId) {
    return jdbc
        .query(
            "SELECT " + COLUMNS + FROM + " WHERE c.enabled AND c.site_id = ? ORDER BY c.created_at",
            WifiControllerRepository::row,
            siteId)
        .stream()
        .findFirst();
  }

  public boolean existsByName(UUID siteId, String name, UUID exceptId) {
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM wifi_controller WHERE site_id = ? AND lower(name) = lower(?)"
                + " AND (CAST(? AS UUID) IS NULL OR id <> ?)",
            Integer.class,
            siteId,
            name,
            exceptId,
            exceptId);
    return count != null && count > 0;
  }

  public void insert(UUID id, Settings s) {
    jdbc.update(
        "INSERT INTO wifi_controller (id, name, site_id, kind, base_url, controller_site,"
            + " read_token_ref, restart_token_ref, ca_certificate, equipment_id, vm_equipment_id,"
            + " interval_seconds, enabled, auto_restart_after_power_return)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        id,
        s.name(),
        s.siteId(),
        s.kind().name(),
        s.baseUrl(),
        s.controllerSite(),
        s.readTokenRef(),
        s.restartTokenRef(),
        s.caCertificate(),
        s.equipmentId(),
        s.vmEquipmentId(),
        s.intervalSeconds(),
        s.enabled(),
        s.autoRestartAfterPowerReturn());
  }

  public void update(UUID id, Settings s) {
    jdbc.update(
        "UPDATE wifi_controller SET name = ?, site_id = ?, kind = ?, base_url = ?,"
            + " controller_site = ?, read_token_ref = ?, restart_token_ref = ?, ca_certificate = ?,"
            + " equipment_id = ?, vm_equipment_id = ?, interval_seconds = ?, enabled = ?,"
            + " auto_restart_after_power_return = ? WHERE id = ?",
        s.name(),
        s.siteId(),
        s.kind().name(),
        s.baseUrl(),
        s.controllerSite(),
        s.readTokenRef(),
        s.restartTokenRef(),
        s.caCertificate(),
        s.equipmentId(),
        s.vmEquipmentId(),
        s.intervalSeconds(),
        s.enabled(),
        s.autoRestartAfterPowerReturn(),
        id);
  }

  public boolean delete(UUID id) {
    return jdbc.update("DELETE FROM wifi_controller WHERE id = ?", id) > 0;
  }

  public void markSuccess(UUID id, Instant at) {
    jdbc.update(
        "UPDATE wifi_controller SET last_run_at = ?, last_success_at = ?, last_error = NULL,"
            + " consecutive_failures = 0 WHERE id = ?",
        Timestamp.from(at),
        Timestamp.from(at),
        id);
  }

  /** Note l'échec et rend le nombre d'échecs consécutifs. */
  public int markFailure(UUID id, String message, Instant at) {
    String text = message == null ? "Échec" : message;
    if (text.length() > 500) {
      text = text.substring(0, 500);
    }
    Integer failures =
        jdbc
            .query(
                "UPDATE wifi_controller SET last_run_at = ?, last_error = ?,"
                    + " consecutive_failures = consecutive_failures + 1 WHERE id = ?"
                    + " RETURNING consecutive_failures",
                (rs, n) -> rs.getInt(1),
                Timestamp.from(at),
                text,
                id)
            .stream()
            .findFirst()
            .orElse(0);
    return failures;
  }

  // --- Bornes ------------------------------------------------------------------------------------

  /** Borne inventoriée du site, par son adresse MAC. */
  public Optional<UUID> accessPointByMac(UUID siteId, String mac) {
    return jdbc
        .query(
            "SELECT id FROM equipment WHERE site_id = ? AND equipment_type = 'WIFI_ACCESS_POINT'"
                + " AND mac_address = ?",
            (rs, n) -> rs.getObject(1, UUID.class),
            siteId,
            mac)
        .stream()
        .findFirst();
  }

  /** Borne inventoriée du site, par son adresse IP, quand sa MAC n'est pas encore connue. */
  public Optional<UUID> accessPointByAddress(UUID siteId, String ip) {
    if (ip == null || ip.isBlank()) {
      return Optional.empty();
    }
    return jdbc
        .query(
            "SELECT id FROM equipment WHERE site_id = ? AND equipment_type = 'WIFI_ACCESS_POINT'"
                + " AND management_address = ? AND mac_address IS NULL",
            (rs, n) -> rs.getObject(1, UUID.class),
            siteId,
            ip)
        .stream()
        .findFirst();
  }

  /** Retient la MAC d'une borne trouvée par son adresse IP (si personne d'autre ne l'a). */
  public void learnMac(UUID equipmentId, String mac) {
    jdbc.update(
        "UPDATE equipment SET mac_address = ? WHERE id = ? AND mac_address IS NULL"
            + " AND NOT EXISTS (SELECT 1 FROM equipment o WHERE o.mac_address = ?)",
        mac,
        equipmentId,
        mac);
  }

  public void recordBssids(UUID equipmentId, List<String> bssids, Instant at) {
    for (String bssid : bssids) {
      jdbc.update(
          "INSERT INTO wifi_ap_bssid (bssid, equipment_id, seen_at) VALUES (?, ?, ?)"
              + " ON CONFLICT (bssid) DO UPDATE SET equipment_id = EXCLUDED.equipment_id,"
              + " seen_at = EXCLUDED.seen_at",
          bssid,
          equipmentId,
          Timestamp.from(at));
    }
  }

  public void propose(UUID controllerId, String mac, String ip, String name, Instant at) {
    String label = name != null && name.length() > 120 ? name.substring(0, 120) : name;
    String address = ip != null && ip.length() > 64 ? null : ip;
    jdbc.update(
        "INSERT INTO wifi_ap_proposal (controller_id, mac, ip, name, seen_at) VALUES (?, ?, ?, ?, ?)"
            + " ON CONFLICT (controller_id, mac) DO UPDATE SET ip = EXCLUDED.ip,"
            + " name = EXCLUDED.name, seen_at = EXCLUDED.seen_at",
        controllerId,
        mac,
        address,
        label,
        Timestamp.from(at));
  }

  public void forgetProposal(UUID controllerId, String mac) {
    jdbc.update(
        "DELETE FROM wifi_ap_proposal WHERE controller_id = ? AND mac = ?", controllerId, mac);
  }

  public List<Proposal> proposals(UUID controllerId) {
    return jdbc.query(
        "SELECT mac, ip, name, seen_at FROM wifi_ap_proposal WHERE controller_id = ?"
            + " ORDER BY name, mac",
        (rs, n) ->
            new Proposal(
                rs.getString("mac"),
                rs.getString("ip"),
                rs.getString("name"),
                rs.getTimestamp("seen_at").toInstant()),
        controllerId);
  }

  // --- Lecture
  // ------------------------------------------------------------------------------------

  private static Row row(ResultSet rs, int n) throws SQLException {
    return new Row(
        rs.getObject("id", UUID.class),
        rs.getString("name"),
        rs.getObject("site_id", UUID.class),
        rs.getString("site_name"),
        WifiControllerKind.valueOf(rs.getString("kind")),
        rs.getString("base_url"),
        rs.getString("controller_site"),
        rs.getString("read_token_ref"),
        rs.getString("restart_token_ref"),
        rs.getString("ca_certificate"),
        rs.getObject("equipment_id", UUID.class),
        rs.getObject("vm_equipment_id", UUID.class),
        rs.getInt("interval_seconds"),
        rs.getBoolean("enabled"),
        rs.getBoolean("auto_restart_after_power_return"),
        instant(rs, "last_run_at"),
        instant(rs, "last_success_at"),
        rs.getString("last_error"),
        rs.getInt("consecutive_failures"));
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    Timestamp t = rs.getTimestamp(column);
    return t == null ? null : t.toInstant();
  }
}
