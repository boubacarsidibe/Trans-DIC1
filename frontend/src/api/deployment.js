import apiClient from "./client.js";

/** Déploiement de l'agent par GitHub Actions (ADR 0060) : la plateforme lance, GitHub exécute. */
export const WAVES = {
  SIMULATION: { label: "Lancer la simulation", done: "Simulation lancée sur GitHub." },
  CANARI: { label: "Lancer le groupe de test", done: "Groupe de test lancé sur GitHub." },
  PRODUCTION: {
    label: "Lancer la production",
    done: "Production lancée sur GitHub : un relecteur doit la valider là-bas.",
  },
};

const RUN_STATES = {
  queued: "En file d'attente",
  in_progress: "En cours",
  waiting: "En attente de validation",
  requested: "Demandée",
  pending: "En attente",
};

const CONCLUSIONS = {
  success: "Réussie",
  failure: "Échec",
  cancelled: "Annulée",
  skipped: "Ignorée",
  timed_out: "Délai dépassé",
  action_required: "Action requise",
  neutral: "Terminée",
  stale: "Périmée",
};

export async function getDeploymentStatus() {
  const { data } = await apiClient.get("/deploiement/agent");
  return data;
}

export async function launchWave(wave) {
  await apiClient.post("/deploiement/agent/vagues", { wave });
}

export function runState(run) {
  if (run.status === "completed") return CONCLUSIONS[run.conclusion] ?? "Terminée";
  return RUN_STATES[run.status] ?? run.status;
}

/** Vrai si l'exécution a échoué : l'écran la met en évidence. */
export const runFailed = (run) =>
  run.status === "completed" && ["failure", "timed_out", "cancelled"].includes(run.conclusion);
