package sn.ept.transdic1.collection.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.inventory.domain.MacAddresses;

/**
 * Rattache un capteur Wi-Fi à la borne à laquelle il est associé (ADR 0062), d'après le BSSID qu'il
 * annonce dans son instantané.
 *
 * <p>D'abord les BSSID relevés par le connecteur de contrôleur ({@code wifi_ap_bssid}), sinon la
 * borne du même site dont l'adresse MAC partage les cinq premiers octets du BSSID (une borne
 * diffuse ses réseaux sur des adresses voisines de la sienne). Un préfixe partagé par deux bornes
 * ne rattache à aucune : mieux vaut « borne inconnue » qu'une mauvaise borne.
 */
@Service
public class WifiAssociationService {
  private final JdbcTemplate jdbc;

  public WifiAssociationService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Enregistre l'association du moment ; un BSSID nul efface la borne (capteur non associé). */
  @Transactional
  public void record(
      UUID sensorId, String bssid, String ssid, String band, Integer channel, Instant at) {
    String normalised = MacAddresses.normalise(bssid);
    UUID accessPoint =
        normalised == null ? null : resolveAccessPoint(sensorId, normalised).orElse(null);
    jdbc.update(
        """
        INSERT INTO wifi_sensor_association
            (sensor_id, access_point_id, bssid, ssid, band, channel, observed_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (sensor_id) DO UPDATE SET
            access_point_id = EXCLUDED.access_point_id, bssid = EXCLUDED.bssid,
            ssid = EXCLUDED.ssid, band = EXCLUDED.band, channel = EXCLUDED.channel,
            observed_at = EXCLUDED.observed_at
        """,
        sensorId,
        accessPoint,
        normalised,
        normalised == null ? null : ssid,
        normalised == null ? null : band,
        normalised == null ? null : channel,
        Timestamp.from(at));
  }

  /** Borne du site du capteur qui diffuse ce BSSID, si une seule correspond. */
  @Transactional(readOnly = true)
  public Optional<UUID> resolveAccessPoint(UUID sensorId, String bssid) {
    String normalised = MacAddresses.normalise(bssid);
    List<UUID> exact =
        jdbc.queryForList(
            """
            SELECT b.equipment_id FROM wifi_ap_bssid b
            JOIN equipment ap ON ap.id = b.equipment_id
            JOIN equipment s ON s.id = ? AND s.site_id = ap.site_id
            WHERE b.bssid = ?
            """,
            UUID.class,
            sensorId,
            normalised);
    if (!exact.isEmpty()) {
      return Optional.of(exact.get(0));
    }
    List<UUID> byPrefix =
        jdbc.queryForList(
            """
            SELECT ap.id FROM equipment ap
            JOIN equipment s ON s.id = ? AND s.site_id = ap.site_id
            WHERE ap.equipment_type = 'WIFI_ACCESS_POINT' AND ap.mac_address LIKE ?
            """,
            UUID.class,
            sensorId,
            MacAddresses.prefix(normalised) + ":%");
    return byPrefix.size() == 1 ? Optional.of(byPrefix.get(0)) : Optional.empty();
  }

  /** Borne associée enregistrée pour un capteur (vide si inconnue ou non associé). */
  @Transactional(readOnly = true)
  public Optional<UUID> accessPointOf(UUID sensorId) {
    return jdbc
        .queryForList(
            "SELECT access_point_id FROM wifi_sensor_association WHERE sensor_id = ? AND access_point_id IS NOT NULL",
            UUID.class,
            sensorId)
        .stream()
        .findFirst();
  }
}
