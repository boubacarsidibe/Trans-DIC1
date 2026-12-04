package sn.ept.transdic1.collection.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Liens VM → hôte posés par un connecteur d'hyperviseur (ADR 0055), dans la table de topologie
 * existante ({@code equipment_link}, ADR 0014 et 0039) : c'est elle qui range les alertes de
 * collecte d'une VM sous celle de son hôte. Seuls les liens vers les hôtes du connecteur sont
 * touchés ; un lien saisi à la main vers un autre équipement (un commutateur) n'est jamais retiré.
 */
@Repository
public class HypervisorLinkRepository {
  private final JdbcTemplate jdbc;

  public HypervisorLinkRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Parmi les candidats, ceux dont l'équipement dépend déjà. */
  public List<UUID> upstreamsAmong(UUID equipmentId, Collection<UUID> candidates) {
    if (candidates.isEmpty()) {
      return List.of();
    }
    String marks = String.join(",", candidates.stream().map(c -> "?").toList());
    Object[] args = new Object[candidates.size() + 1];
    args[0] = equipmentId;
    int i = 1;
    for (UUID candidate : candidates) {
      args[i++] = candidate;
    }
    return jdbc.queryForList(
        "SELECT upstream_id FROM equipment_link WHERE equipment_id = ? AND upstream_id IN ("
            + marks
            + ")",
        UUID.class,
        args);
  }

  /**
   * Pose le lien s'il n'existe pas et ne ferme aucune boucle ; retourne vrai s'il a été créé.
   *
   * <p>Même règle que la saisie à la main ({@code TopologyService.addLink}) : l'hôte ne doit pas
   * déjà dépendre, même indirectement, de la machine. Un inventaire d'hyperviseur mal rapproché (un
   * hôte pris pour une VM) ne doit pas pouvoir casser l'impact d'une panne ni le regroupement des
   * alertes, qui parcourent ces liens.
   */
  public boolean link(UUID equipmentId, UUID upstreamId) {
    if (equipmentId.equals(upstreamId) || dependsOn(upstreamId, equipmentId)) {
      return false;
    }
    return jdbc.update(
            "INSERT INTO equipment_link(id, equipment_id, upstream_id) VALUES (?, ?, ?)"
                + " ON CONFLICT (equipment_id, upstream_id) DO NOTHING",
            UUID.randomUUID(),
            equipmentId,
            upstreamId)
        == 1;
  }

  /** Vrai si {@code equipmentId} dépend, même indirectement, de {@code upstreamId}. */
  private boolean dependsOn(UUID equipmentId, UUID upstreamId) {
    Integer found =
        jdbc.queryForObject(
            "WITH RECURSIVE down(id, depth) AS ("
                + " SELECT equipment_id, 1 FROM equipment_link WHERE upstream_id = ?"
                + " UNION SELECT l.equipment_id, d.depth + 1 FROM equipment_link l"
                + " JOIN down d ON l.upstream_id = d.id WHERE d.depth < 64)"
                + " SELECT count(*) FROM down WHERE id = ?",
            Integer.class,
            upstreamId,
            equipmentId);
    return found != null && found > 0;
  }

  /** Retire le lien vers un ancien hôte (la VM a migré). */
  public int unlink(UUID equipmentId, UUID upstreamId) {
    return jdbc.update(
        "DELETE FROM equipment_link WHERE equipment_id = ? AND upstream_id = ?",
        equipmentId,
        upstreamId);
  }
}
