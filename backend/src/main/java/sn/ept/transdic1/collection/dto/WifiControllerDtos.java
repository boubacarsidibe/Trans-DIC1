package sn.ept.transdic1.collection.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import sn.ept.transdic1.inventory.domain.WifiControllerKind;

/** Contrôleurs Wi-Fi (ADR 0062) : configuration, état des passages, bornes proposées. */
public final class WifiControllerDtos {
  private WifiControllerDtos() {}

  /**
   * Réglage d'un contrôleur. Les clés sont des références {@code env:NOM}, jamais les clés
   * elles-mêmes ; la clé de redémarrage est facultative et distincte de la clé de lecture.
   */
  public record ControllerRequest(
      @NotBlank @Size(max = 120) String name,
      @NotNull UUID siteId,
      @NotNull WifiControllerKind kind,
      @NotBlank @Size(max = 255) String baseUrl,
      @Size(max = 64) String controllerSite,
      @NotBlank @Size(max = 255) String readTokenRef,
      @Size(max = 255) String restartTokenRef,
      @Size(max = 20000) String caCertificate,
      UUID equipmentId,
      UUID vmEquipmentId,
      @Min(60) @Max(3600) Integer intervalSeconds,
      Boolean enabled,
      Boolean autoRestartAfterPowerReturn) {}

  public record ControllerResponse(
      UUID id,
      String name,
      UUID siteId,
      String siteName,
      WifiControllerKind kind,
      String baseUrl,
      String controllerSite,
      String readTokenRef,
      String restartTokenRef,
      boolean hasCaCertificate,
      UUID equipmentId,
      UUID vmEquipmentId,
      int intervalSeconds,
      boolean enabled,
      boolean autoRestartAfterPowerReturn,
      Instant lastRunAt,
      Instant lastSuccessAt,
      String lastError,
      int consecutiveFailures) {}

  /** Bilan d'un passage de collecte ; jamais d'exception pour une erreur du contrôleur. */
  public record PassReport(
      boolean ok, int accessPoints, int matched, int proposed, int disconnected, String message) {}

  /** Borne vue par le contrôleur, absente de l'inventaire : à déclarer par un opérateur. */
  public record ProposalResponse(String mac, String ip, String name, Instant seenAt) {}

  /**
   * Bilan de reprise après un retour de courant : verdict {@code ALL_BACK}, {@code SOME_SILENT} ou
   * {@code UNKNOWN}, durée de reprise en minutes, alerte ouverte s'il y en a une.
   */
  public record ReviewResponse(
      UUID id,
      UUID siteId,
      String siteName,
      Instant detectedAt,
      String trigger,
      Instant reviewedAt,
      String verdict,
      Double recoveryMinutes,
      UUID alertId,
      java.util.List<ReviewAccessPoint> accessPoints) {}

  /** Une borne du bilan : {@code BACK}, {@code SILENT} ou {@code UNKNOWN}. */
  public record ReviewAccessPoint(UUID equipmentId, String name, String state) {}

  /** Demande de relance d'une borne par son contrôleur (ADR 0062). */
  public record RestartRequest(@NotBlank @Size(min = 3, max = 300) String motif) {}

  /**
   * Relance d'une borne : état {@code PENDING_APPROVAL}, {@code QUEUED}, {@code
   * WAITING_CONTROLLER}, {@code SENT}, {@code VERIFIED}, {@code INEFFECTIVE}, {@code FAILED} ou
   * {@code REJECTED}.
   */
  public record RestartResponse(
      UUID id,
      UUID accessPointId,
      String accessPointName,
      UUID siteId,
      String reason,
      String state,
      boolean automatic,
      boolean forcedApproval,
      String motive,
      String requestedBy,
      Instant requestedAt,
      String decidedBy,
      Instant sentAt,
      Instant finishedAt,
      String outcome) {}
}
