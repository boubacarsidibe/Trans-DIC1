package sn.ept.transdic1.alerting.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import sn.ept.transdic1.alerting.domain.*;

public interface AlertEventRepository extends JpaRepository<AlertEvent, UUID> {
  List<AlertEvent> findByAlertIdOrderByOccurredAtAsc(UUID alertId);

  /** Ouvertures d'une alerte depuis une date : sert à repérer une alerte instable. */
  int countByAlertIdAndTypeAndOccurredAtGreaterThanEqual(
      UUID alertId, AlertEventType type, java.time.Instant since);

  /** Dernier événement d'un type pour une alerte (dernière ouverture, fenêtre anti-rebond). */
  java.util.Optional<AlertEvent> findFirstByAlertIdAndTypeOrderByOccurredAtDesc(
      UUID alertId, AlertEventType type);

  /** Dernière ouverture de chaque alerte d'une page : [identifiant de l'alerte, date]. */
  @org.springframework.data.jpa.repository.Query(
      "select e.alert.id, max(e.occurredAt) from AlertEvent e where e.alert.id in :alertIds"
          + " and e.type = sn.ept.transdic1.alerting.domain.AlertEventType.OPENED"
          + " group by e.alert.id")
  List<Object[]> findLastOpenings(
      @org.springframework.data.repository.query.Param("alertIds")
          java.util.Collection<UUID> alertIds);

  /**
   * Événements d'ouverture et de clôture des alertes d'un type jusqu'à une date, regroupés par
   * alerte puis dans l'ordre du temps : de quoi reconstituer chaque coupure.
   */
  @org.springframework.data.jpa.repository.Query(
      "select e from AlertEvent e join fetch e.alert a join fetch a.equipment q join fetch q.site"
          + " where a.type = :type and e.type in :eventTypes and e.occurredAt < :until"
          + " order by a.id asc, e.occurredAt asc")
  List<AlertEvent> findOutageEvents(
      @org.springframework.data.repository.query.Param("type") AlertType type,
      @org.springframework.data.repository.query.Param("eventTypes")
          java.util.Collection<AlertEventType> eventTypes,
      @org.springframework.data.repository.query.Param("until") java.time.Instant until);
}
