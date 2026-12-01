package sn.ept.transdic1.deployment.domain;

/**
 * Vague de déploiement de l'agent : la simulation ne change rien, le groupe de test passe d'abord,
 * la production vient ensuite (et attend la validation d'un relecteur dans GitHub).
 */
public enum Wave {
  SIMULATION,
  CANARI,
  PRODUCTION;

  /** Valeur attendue par le workflow GitHub (entrée « wave »). */
  public String workflowValue() {
    return name().toLowerCase(java.util.Locale.ROOT);
  }
}
