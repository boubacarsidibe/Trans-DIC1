package sn.ept.transdic1.collection.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Dernière tentative de lecture du voisinage LLDP ou CDP de chaque équipement (ADR 0034, mise à
 * jour du 2026-12-02), réussie, vide ou en échec. C'est elle qui date la lecture : un équipement
 * sans voisin ou injoignable n'a aucun voisin pour le faire.
 *
 * <p>En base et non en mémoire : deux instances peuvent partager la même base et se relayer sur la
 * tâche ({@code JobGuard}), et une mémoire propre à chacune ferait relire en double ; elle
 * repartirait aussi de zéro à chaque redémarrage.
 */
@Repository
public class LldpReadRepository {
  /** Voisins lus par LLDP. */
  public static final String LLDP = "LLDP";

  /** Voisins lus par CDP, en repli. */
  public static final String CDP = "CDP";

  /** L'équipement a répondu, sans aucun voisin ni en LLDP ni en CDP. */
  public static final String NONE = "AUCUN";

  /** L'équipement n'a pas répondu en SNMP. */
  public static final String FAILED = "ECHEC";

  private final JdbcTemplate jdbc;

  public LldpReadRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Date de la dernière tentative, quel qu'en soit le résultat. */
  public Optional<Instant> lastAttempt(UUID equipmentId) {
    return jdbc
        .query(
            "SELECT read_at FROM lldp_read WHERE equipment_id = ?",
            (rs, i) -> rs.getTimestamp(1).toInstant(),
            equipmentId)
        .stream()
        .findFirst();
  }

  /** Enregistre une tentative, en remplaçant la précédente. */
  public void record(UUID equipmentId, Instant readAt, String outcome) {
    jdbc.update(
        "INSERT INTO lldp_read(equipment_id, read_at, outcome) VALUES (?, ?, ?)"
            + " ON CONFLICT (equipment_id) DO UPDATE"
            + " SET read_at = EXCLUDED.read_at, outcome = EXCLUDED.outcome",
        equipmentId,
        Timestamp.from(readAt),
        outcome);
  }
}
