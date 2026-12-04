package sn.ept.transdic1.inventory.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/** Topologie du réseau : équipements (nœuds) et dépendances vers l'amont (liens). */
public final class TopologyDtos {
  private TopologyDtos() {}

  public record Node(
      UUID id,
      String name,
      String inventoryCode,
      String type,
      String status,
      UUID siteId,
      String siteName) {}

  /**
   * {@code equipmentId} dépend de {@code upstreamId}.
   *
   * @param lldp ce que le voisinage LLDP ou CDP récent en dit : {@code CONFIRME} (l'un voit l'autre
   *     au bout d'un port), {@code NON_REVU} (les deux parlent LLDP, aucun ne voit l'autre : câble
   *     déplacé, ou lien indirect par un commutateur non supervisé) ou {@code INCONNU}
   */
  public record Link(UUID id, UUID equipmentId, UUID upstreamId, String lldp) {
    public Link(UUID id, UUID equipmentId, UUID upstreamId) {
      this(id, equipmentId, upstreamId, LINK_UNKNOWN);
    }
  }

  public static final String LINK_CONFIRMED = "CONFIRME";
  public static final String LINK_NOT_SEEN = "NON_REVU";
  public static final String LINK_UNKNOWN = "INCONNU";

  public record Graph(List<Node> nodes, List<Link> links) {}

  public record LinkRequest(@NotNull UUID equipmentId, @NotNull UUID upstreamId) {}

  /**
   * Un voisin annoncé par LLDP (ADR 0034) : ce qu'un équipement dit voir au bout d'un de ses ports,
   * et ce que la plateforme a su en reconnaître.
   *
   * @param matchedEquipmentId l'équipement de l'inventaire reconnu, ou nul s'il n'y en a pas
   * @param matchReason comment il a été reconnu : {@code ADRESSE}, {@code NOM}, ou {@code
   *     NOM_AMBIGU} quand le nom annoncé est porté par plusieurs équipements (pas de rattachement)
   * @param suggestRemoteUpstream sens proposé pour le lien, que l'administrateur peut retourner
   * @param directionReason d'où vient ce sens : {@code BOUCLE} (l'autre sens serait refusé), {@code
   *     TYPE}, {@code TOPOLOGIE} (même type, un seul déjà relié vers le cœur) ou {@code
   *     INDETERMINE} ; nul pour un voisin non reconnu
   * @param alreadyLinked vrai si un lien existe déjà entre les deux, dans un sens ou dans l'autre
   * @param protocol LLDP, ou CDP pour un voisin lu en repli
   */
  public record Neighbour(
      UUID id,
      UUID equipmentId,
      String equipmentName,
      String localPort,
      String remoteSystemName,
      String remotePort,
      String remoteManagementAddress,
      String remoteChassisId,
      UUID matchedEquipmentId,
      String matchedEquipmentName,
      String matchReason,
      boolean suggestRemoteUpstream,
      String directionReason,
      boolean alreadyLinked,
      String protocol,
      java.time.Instant lastSeenAt) {}

  /** Sens choisi à l'acceptation d'un voisin. */
  public record NeighbourAcceptance(boolean remoteUpstream) {}

  /**
   * Équipements rendus injoignables par la panne de {@code equipmentId}, du plus proche au plus
   * loin.
   */
  public record Impact(UUID equipmentId, List<Node> dependents) {}
}
