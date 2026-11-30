package sn.ept.transdic1.alerting.dto;

import java.time.Instant;
import java.util.UUID;
import sn.ept.transdic1.alerting.domain.Alert;
import sn.ept.transdic1.alerting.domain.AlertState;
import sn.ept.transdic1.alerting.domain.AlertType;
import sn.ept.transdic1.alerting.domain.Severity;

/** Une alerte telle que l'affiche la liste du NOC. */
public record AlertResponse(
    UUID id,
    UUID equipmentId,
    String equipmentName,
    String ruleName,
    AlertType type,
    AlertState state,
    Severity severity,
    String message,
    Instant triggeredAt,
    Instant takenAt,
    Instant resolvedAt,
    String assignee,
    java.util.List<String> assignees,
    UUID parentAlertId,
    String correlationReason,
    String metricInstance,
    String context,
    @io.swagger.v3.oas.annotations.media.Schema(
            description =
                "Depuis quand l'alerte est tenue pour instable (ouvertures répétées) : elle reste"
                    + " visible mais ne notifie plus. Nulle si l'alerte est normale.")
        Instant flappingSince,
    @io.swagger.v3.oas.annotations.media.Schema(
            description = "Niveau de support courant (1 à 3, ADR 0060) ; nul si aucun.")
        Integer currentLevel,
    @io.swagger.v3.oas.annotations.media.Schema(
            description =
                "Dernière ouverture : égale à triggeredAt, ou plus tardive si l'alerte a été"
                    + " rouverte avant archivage (nouvelle panne). La liste est triée dessus.")
        Instant lastOpenedAt) {

  /** {@code assignee} reste le premier assigné, pour les clients qui n'en affichent qu'un. */
  public static AlertResponse from(Alert alert, java.util.List<String> assignees) {
    return from(alert, assignees, alert.getTriggeredAt());
  }

  public static AlertResponse from(
      Alert alert, java.util.List<String> assignees, Instant lastOpenedAt) {
    return new AlertResponse(
        alert.getId(),
        alert.getEquipment().getId(),
        alert.getEquipment().getName(),
        alert.getRule() == null ? null : alert.getRule().getName(),
        alert.getType(),
        alert.getState(),
        alert.getSeverity(),
        alert.getMessage(),
        alert.getTriggeredAt(),
        alert.getTakenAt(),
        alert.getResolvedAt(),
        assignees.isEmpty() ? null : assignees.get(0),
        java.util.List.copyOf(assignees),
        alert.getParentAlertId(),
        alert.getCorrelationReason(),
        alert.getMetricInstance(),
        alert.getContext(),
        alert.getFlappingSince(),
        alert.getCurrentLevel(),
        lastOpenedAt);
  }
}
