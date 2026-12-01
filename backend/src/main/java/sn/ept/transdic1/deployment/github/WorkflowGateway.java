package sn.ept.transdic1.deployment.github;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import sn.ept.transdic1.deployment.domain.Wave;

/**
 * Port vers l'outil qui exécute le déploiement (GitHub Actions). La plateforme ne fait que le
 * lancer et lire ses dernières exécutions : elle ne détient aucun accès aux serveurs.
 */
public interface WorkflowGateway {

  /** Vrai si le dépôt et le jeton sont renseignés et le jeton résolu. */
  boolean configured();

  /** Dépôt visé, au format {@code propriétaire/nom}. */
  String repository();

  /** Fichier du workflow, par exemple {@code deployer-agent.yml}. */
  String workflow();

  /**
   * Lance le workflow.
   *
   * @param version version de l'agent, ou {@code null} pour celle du dépôt
   * @throws IOException si GitHub refuse ou ne répond pas ; le message cite le code HTTP, jamais le
   *     jeton
   */
  void dispatch(Wave wave, String version) throws IOException;

  /** Les dernières exécutions lancées à la main, la plus récente d'abord. */
  List<Run> recentRuns() throws IOException;

  /** Une exécution du workflow. {@code conclusion} est nulle tant qu'elle n'est pas terminée. */
  record Run(
      long id, String title, String status, String conclusion, String url, Instant createdAt) {}
}
