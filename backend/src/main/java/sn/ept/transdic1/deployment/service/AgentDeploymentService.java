package sn.ept.transdic1.deployment.service;

import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.audit.service.AuditService;
import sn.ept.transdic1.deployment.domain.Wave;
import sn.ept.transdic1.deployment.dto.DeploymentDtos.RunResponse;
import sn.ept.transdic1.deployment.dto.DeploymentDtos.Status;
import sn.ept.transdic1.deployment.github.WorkflowGateway;

/**
 * Lance le déploiement de l'agent par le workflow GitHub et en montre l'avancement.
 *
 * <p>La vague production n'est pas lancée depuis la plateforme par défaut. GitHub n'applique le
 * relecteur obligatoire d'un environnement que sur un dépôt public ou un compte GitHub Enterprise
 * (ADR 0060, risque R16). Sur le dépôt privé du projet, un clic suffirait donc à déployer tout le
 * parc. La production se lance à la main dans GitHub, sauf si l'exploitation l'autorise
 * explicitement ({@code deployment.production-from-platform=true}) une fois le relecteur garanti.
 */
@Service
public class AgentDeploymentService {
  private static final Logger log = LoggerFactory.getLogger(AgentDeploymentService.class);

  static final String PRODUCTION_REFUSED =
      "La vague production ne se lance pas depuis la plateforme : GitHub n'impose pas de relecteur"
          + " sur ce dépôt. Lancez-la à la main dans GitHub (Actions > Déployer l'agent).";

  private final WorkflowGateway gateway;
  private final AuditService audit;
  private final boolean productionFromPlatform;

  public AgentDeploymentService(
      WorkflowGateway gateway,
      AuditService audit,
      @Value("${deployment.production-from-platform:false}") boolean productionFromPlatform) {
    this.gateway = gateway;
    this.audit = audit;
    this.productionFromPlatform = productionFromPlatform;
  }

  public Status status() {
    if (!gateway.configured()) {
      return new Status(false, gateway.repository(), gateway.workflow(), List.of(), null);
    }
    try {
      List<RunResponse> runs =
          gateway.recentRuns().stream()
              .map(
                  r ->
                      new RunResponse(
                          r.id(), r.title(), r.status(), r.conclusion(), r.url(), r.createdAt()))
              .toList();
      return new Status(true, gateway.repository(), gateway.workflow(), runs, null);
    } catch (IOException | RuntimeException e) {
      log.warn("Lecture des exécutions GitHub impossible : {}", e.getMessage());
      return new Status(
          true,
          gateway.repository(),
          gateway.workflow(),
          List.of(),
          "GitHub n'a pas répondu : les exécutions ne peuvent pas être listées.");
    }
  }

  public void launch(Wave wave, String version) {
    if (wave == Wave.PRODUCTION && !productionFromPlatform) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, PRODUCTION_REFUSED);
    }
    if (!gateway.configured()) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT,
          "Le lien avec GitHub n'est pas configuré (dépôt et jeton du serveur).");
    }
    try {
      gateway.dispatch(wave, version);
    } catch (IOException | RuntimeException e) {
      log.warn("Lancement du workflow GitHub refusé : {}", e.getMessage());
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY,
          "GitHub a refusé ou n'a pas répondu : le déploiement n'a pas été lancé.");
    }
    audit.record(
        "AGENT_DEPLOY_REQUESTED",
        "DEPLOYMENT",
        null,
        "vague=" + wave + (version == null ? "" : " version=" + version));
  }
}
