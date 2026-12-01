package sn.ept.transdic1.deployment.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import sn.ept.transdic1.deployment.dto.DeploymentDtos.Status;
import sn.ept.transdic1.deployment.dto.DeploymentDtos.WaveRequest;
import sn.ept.transdic1.deployment.service.AgentDeploymentService;

@Tag(
    name = "Déploiement de l'agent",
    description =
        "Lance le déploiement de l'agent par le workflow GitHub Actions et en montre les"
            + " exécutions. Administrateurs seulement ; la plateforme ne détient aucun accès aux"
            + " serveurs.")
@RestController
@RequestMapping("/api/v1/deploiement/agent")
@PreAuthorize("hasRole('ADMIN')")
public class AgentDeploymentController {
  private final AgentDeploymentService service;

  public AgentDeploymentController(AgentDeploymentService service) {
    this.service = service;
  }

  @Operation(
      summary = "État du lien avec GitHub et dernières exécutions",
      description =
          "Dépôt et workflow visés, et les dix dernières exécutions lancées à la main. Si GitHub"
              + " ne répond pas, la liste est vide et le champ error le dit.")
  @GetMapping
  public Status status() {
    return service.status();
  }

  @Operation(
      summary = "Lancer une vague de déploiement",
      description =
          "Déclenche le workflow : simulation, groupe de test (CANARI) ou production. La"
              + " production attend la validation d'un relecteur dans GitHub. Tracé dans le"
              + " journal d'audit.")
  @ApiResponse(responseCode = "202", description = "Workflow lancé", content = @Content)
  @ApiResponse(responseCode = "400", description = "Vague ou version invalide", content = @Content)
  @ApiResponse(
      responseCode = "409",
      description = "Lien avec GitHub non configuré",
      content = @Content)
  @ApiResponse(
      responseCode = "502",
      description = "GitHub a refusé ou n'a pas répondu",
      content = @Content)
  @PostMapping("/vagues")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public void launch(@Valid @RequestBody WaveRequest request) {
    service.launch(request.wave(), request.version());
  }
}
