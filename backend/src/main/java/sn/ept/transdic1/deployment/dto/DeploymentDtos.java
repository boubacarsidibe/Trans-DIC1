package sn.ept.transdic1.deployment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import sn.ept.transdic1.deployment.domain.Wave;

/** Déploiement de l'agent : état du lien avec GitHub Actions et lancement d'une vague. */
public final class DeploymentDtos {
  private DeploymentDtos() {}

  public record WaveRequest(
      @NotNull Wave wave, @Pattern(regexp = "\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}") String version) {}

  public record RunResponse(
      long id, String title, String status, String conclusion, String url, Instant createdAt) {}

  public record Status(
      boolean configured,
      String repository,
      String workflow,
      List<RunResponse> runs,
      String error) {}
}
