package sn.ept.transdic1.inventory.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.audit.service.AuditService;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.inventory.dto.TopologyDtos;
import sn.ept.transdic1.inventory.dto.TopologyDtos.Graph;
import sn.ept.transdic1.inventory.dto.TopologyDtos.Impact;
import sn.ept.transdic1.inventory.dto.TopologyDtos.Link;
import sn.ept.transdic1.inventory.dto.TopologyDtos.Node;

/**
 * Topologie du réseau : qui dépend de qui. Les liens forment un graphe orienté sans cycle (un
 * équipement ne peut pas dépendre, même indirectement, de ses propres dépendants). L'impact d'une
 * panne se calcule par une requête récursive : tous les équipements en aval.
 */
@Service
public class TopologyService {
  private static final String NODE_SELECT =
      "SELECT e.id, e.name, e.inventory_code, e.equipment_type, e.operational_status, s.id, s.name"
          + " FROM equipment e"
          + " JOIN site s ON s.id = e.site_id";

  /** Équipements en aval d'un équipement (récursif), avec leur distance. */
  private static final String DOWNSTREAM =
      "WITH RECURSIVE down(id, depth) AS ("
          + " SELECT equipment_id, 1 FROM equipment_link WHERE upstream_id = ?"
          + " UNION SELECT l.equipment_id, d.depth + 1 FROM equipment_link l"
          + " JOIN down d ON l.upstream_id = d.id WHERE d.depth < 64)";

  private final JdbcTemplate jdbc;
  private final AuditService audit;
  private final SiteScope scope;
  private final Clock clock;

  /**
   * Âge au-delà duquel une lecture LLDP ne dit plus rien du câblage : trois intervalles de lecture,
   * pour qu'une lecture manquée ne fasse pas basculer l'état des liens.
   */
  private final Duration lldpFreshness;

  public TopologyService(
      JdbcTemplate jdbc,
      AuditService audit,
      SiteScope scope,
      Clock clock,
      @Value("${collection.snmp.lldp.interval-minutes:60}") long lldpIntervalMinutes) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.scope = scope;
    this.clock = clock;
    this.lldpFreshness = Duration.ofMinutes(3 * Math.max(5, lldpIntervalMinutes));
  }

  /**
   * Graphe visible par le compte. Chaque lien dit ce que le voisinage LLDP ou CDP récent en pense :
   * la topologie est saisie ou acceptée à la main, et un câble déplacé sans qu'elle suive
   * fausserait en silence l'impact, le regroupement et le diagnostic. {@code NON_REVU} ne prouve
   * pas que le lien est faux (il peut passer par un commutateur non supervisé) : il demande qu'on
   * le vérifie.
   */
  @Transactional(readOnly = true)
  public Graph graph() {
    // Périmètre d'accès : seuls les équipements visibles, et les liens entre deux d'entre eux.
    List<Node> nodes =
        jdbc.query(NODE_SELECT + " ORDER BY s.name, e.name", (rs, i) -> node(rs)).stream()
            .filter(n -> scope.allows(n.siteId()))
            .toList();
    var visible = nodes.stream().map(Node::id).collect(java.util.stream.Collectors.toSet());
    List<Link> links =
        jdbc.query(
            "SELECT id, equipment_id, upstream_id FROM equipment_link ORDER BY created_at",
            (rs, i) ->
                new Link(
                    rs.getObject(1, UUID.class),
                    rs.getObject(2, UUID.class),
                    rs.getObject(3, UUID.class)));
    LldpView lldp = lldpView();
    links =
        links.stream()
            .filter(l -> visible.contains(l.equipmentId()) && visible.contains(l.upstreamId()))
            .map(l -> new Link(l.id(), l.equipmentId(), l.upstreamId(), lldp.status(l)))
            .toList();
    return new Graph(nodes, links);
  }

  /**
   * Ce que disent les lectures LLDP et CDP récentes : les équipements qui en rendent (ils parlent
   * le protocole), et les paires qu'un des deux voit au bout d'un port. Un voisin écarté compte :
   * on a fait taire la proposition, le câble est toujours là.
   */
  private record LldpView(Set<UUID> listening, Set<List<UUID>> seen) {
    String status(Link link) {
      if (seen.contains(pair(link.equipmentId(), link.upstreamId()))) {
        return TopologyDtos.LINK_CONFIRMED;
      }
      if (listening.contains(link.equipmentId()) && listening.contains(link.upstreamId())) {
        return TopologyDtos.LINK_NOT_SEEN;
      }
      return TopologyDtos.LINK_UNKNOWN;
    }
  }

  private static List<UUID> pair(UUID first, UUID second) {
    return first.compareTo(second) < 0 ? List.of(first, second) : List.of(second, first);
  }

  private LldpView lldpView() {
    var listening = new HashSet<UUID>();
    var seen = new HashSet<List<UUID>>();
    jdbc.query(
        "SELECT equipment_id, matched_equipment_id FROM lldp_neighbour WHERE last_seen_at >= ?",
        (RowCallbackHandler)
            rs -> {
              UUID on = rs.getObject(1, UUID.class);
              listening.add(on);
              UUID sees = rs.getObject(2, UUID.class);
              if (sees != null) {
                seen.add(pair(on, sees));
              }
            },
        Timestamp.from(clock.instant().minus(lldpFreshness)));
    return new LldpView(listening, seen);
  }

  /** Vrai si {@code equipmentId} dépend, même indirectement, de {@code upstreamId}. */
  @Transactional(readOnly = true)
  public boolean dependsOn(UUID equipmentId, UUID upstreamId) {
    Integer found =
        jdbc.queryForObject(
            DOWNSTREAM + " SELECT count(*) FROM down WHERE id = ?",
            Integer.class,
            upstreamId,
            equipmentId);
    return found != null && found > 0;
  }

  /** Vrai si l'équipement dépend déjà d'au moins un amont. */
  @Transactional(readOnly = true)
  public boolean hasUpstream(UUID equipmentId) {
    Integer found =
        jdbc.queryForObject(
            "SELECT count(*) FROM equipment_link WHERE equipment_id = ?",
            Integer.class,
            equipmentId);
    return found != null && found > 0;
  }

  @Transactional
  public Link addLink(UUID equipmentId, UUID upstreamId) {
    if (equipmentId.equals(upstreamId)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Un équipement ne peut pas dépendre de lui-même");
    }
    requireEquipment(equipmentId);
    requireEquipment(upstreamId);
    // L'amont ne doit pas déjà dépendre (même indirectement) de l'équipement : ce serait un cycle.
    if (dependsOn(upstreamId, equipmentId)) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Ce lien créerait une boucle dans la topologie");
    }
    UUID id = UUID.randomUUID();
    try {
      jdbc.update(
          "INSERT INTO equipment_link(id, equipment_id, upstream_id) VALUES (?, ?, ?)",
          id,
          equipmentId,
          upstreamId);
    } catch (DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce lien existe déjà");
    }
    audit.record("TOPOLOGY_LINK_ADDED", "EQUIPMENT", equipmentId, "amont=" + upstreamId);
    return new Link(id, equipmentId, upstreamId);
  }

  @Transactional
  public void removeLink(UUID id) {
    var link =
        jdbc
            .query(
                "SELECT equipment_id, upstream_id FROM equipment_link WHERE id = ?",
                (rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)},
                id)
            .stream()
            .findFirst()
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lien introuvable"));
    jdbc.update("DELETE FROM equipment_link WHERE id = ?", id);
    audit.record("TOPOLOGY_LINK_REMOVED", "EQUIPMENT", link[0], "amont=" + link[1]);
  }

  /** Vrai si un lien existe déjà entre ces deux équipements, dans un sens ou dans l'autre. */
  @Transactional(readOnly = true)
  public boolean hasLink(UUID first, UUID second) {
    Integer found =
        jdbc.queryForObject(
            "SELECT count(*) FROM equipment_link WHERE (equipment_id = ? AND upstream_id = ?)"
                + " OR (equipment_id = ? AND upstream_id = ?)",
            Integer.class,
            first,
            second,
            second,
            first);
    return found != null && found > 0;
  }

  @Transactional(readOnly = true)
  public Impact impact(UUID equipmentId) {
    requireEquipment(equipmentId);
    List<Node> dependents =
        jdbc.query(
            DOWNSTREAM
                + ", nearest AS (SELECT id, min(depth) AS depth FROM down GROUP BY id) "
                + NODE_SELECT
                + " JOIN nearest n ON n.id = e.id ORDER BY n.depth, e.name",
            (rs, i) -> node(rs),
            equipmentId);
    return new Impact(
        equipmentId, dependents.stream().filter(n -> scope.allows(n.siteId())).toList());
  }

  private void requireEquipment(UUID id) {
    Integer found =
        jdbc.queryForObject("SELECT count(*) FROM equipment WHERE id = ?", Integer.class, id);
    if (found == null || found == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Équipement inconnu");
    }
    if (scope.restricted()) {
      UUID site = jdbc.queryForObject("SELECT site_id FROM equipment WHERE id = ?", UUID.class, id);
      scope.requireVisible(site, "Équipement inconnu");
    }
  }

  private static Node node(ResultSet rs) throws SQLException {
    return new Node(
        rs.getObject(1, UUID.class),
        rs.getString(2),
        rs.getString(3),
        rs.getString(4),
        rs.getString(5),
        rs.getObject(6, UUID.class),
        rs.getString(7));
  }
}
