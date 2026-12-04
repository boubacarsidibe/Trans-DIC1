import apiClient from "./client.js";

export async function getTopology() {
  const { data } = await apiClient.get("/topologie");
  return data;
}

export async function addLink(equipmentId, upstreamId) {
  const { data } = await apiClient.post("/topologie/liens", { equipmentId, upstreamId });
  return data;
}

export async function removeLink(id) {
  await apiClient.delete(`/topologie/liens/${id}`);
}

/** Voisins annoncés par LLDP, et liens proposés. */
export async function getNeighbours() {
  const { data } = await apiClient.get("/topologie/voisins");
  return data;
}

/** Crée le lien correspondant à un voisin. `remoteUpstream` : le voisin est-il l'amont ? */
export async function acceptNeighbour(id, remoteUpstream) {
  await apiClient.post(`/topologie/voisins/${id}/accepter`, { remoteUpstream });
}

export async function ignoreNeighbour(id) {
  await apiClient.post(`/topologie/voisins/${id}/ignorer`);
}

/** Comment le voisin a été reconnu, en français. */
export function matchLabel(reason) {
  if (reason === "ADRESSE") return "reconnu par son adresse de gestion";
  if (reason === "NOM") return "reconnu par son nom";
  if (reason === "NOM_AMBIGU") return "nom porté par plusieurs équipements de l’inventaire : non rattaché";
  return "pas dans l’inventaire";
}

/** D'où vient le sens proposé pour le lien d'un voisin, en français. */
export function directionLabel(reason) {
  if (reason === "BOUCLE") return "sens imposé : l’autre sens fermerait une boucle";
  if (reason === "TOPOLOGIE") return "sens proposé : un seul des deux est déjà relié vers le cœur";
  if (reason === "TYPE") return "sens proposé d’après leur type";
  if (reason === "INDETERMINE") return "rien ne permet de proposer un sens : à vous de choisir";
  return "";
}

/** Les deux sens possibles pour le lien d'un voisin, celui proposé par le serveur en premier. */
export function neighbourDirections(neighbour) {
  const localDepends = {
    remoteUpstream: true,
    label: `${neighbour.equipmentName} dépend de ${neighbour.matchedEquipmentName}`,
  };
  const remoteDepends = {
    remoteUpstream: false,
    label: `${neighbour.matchedEquipmentName} dépend de ${neighbour.equipmentName}`,
  };
  return neighbour.suggestRemoteUpstream === false
    ? [remoteDepends, localDepends]
    : [localDepends, remoteDepends];
}

/** Ce que le voisinage LLDP récent dit d'un lien de la topologie (voir {@code TopologyDtos.Link}). */
export const LLDP_CONFIRMED = "CONFIRME";
export const LLDP_NOT_SEEN = "NON_REVU";

/** Équipements en aval de {@code id} (tous ceux que sa panne rend injoignables). */
export function downstream(id, links) {
  const children = new Map();
  for (const link of links) {
    if (!children.has(link.upstreamId)) children.set(link.upstreamId, []);
    children.get(link.upstreamId).push(link.equipmentId);
  }
  const seen = new Set();
  const queue = [...(children.get(id) ?? [])];
  while (queue.length) {
    const next = queue.shift();
    if (seen.has(next) || next === id) continue;
    seen.add(next);
    queue.push(...(children.get(next) ?? []));
  }
  return seen;
}

/**
 * Niveau de chaque équipement : 0 pour ceux qui ne dépendent de rien, sinon un de plus que leur
 * amont le plus profond. Les liens forment un graphe sans boucle (garanti par le serveur).
 */
export function levels(nodes, links) {
  const upstreams = new Map();
  for (const link of links) {
    if (!upstreams.has(link.equipmentId)) upstreams.set(link.equipmentId, []);
    upstreams.get(link.equipmentId).push(link.upstreamId);
  }
  const memo = new Map();
  const depth = (id, guard = 0) => {
    if (memo.has(id)) return memo.get(id);
    if (guard > 64) return 0;
    const ups = upstreams.get(id) ?? [];
    const value = ups.length ? 1 + Math.max(...ups.map((u) => depth(u, guard + 1))) : 0;
    memo.set(id, value);
    return value;
  };
  const result = new Map();
  for (const node of nodes) result.set(node.id, depth(node.id));
  return result;
}

/**
 * Liens entre équipements appris de l'historique des alertes (M9, ADR 0042). Ce ne sont que des
 * propositions : rien ne sert avant qu'un administrateur accepte.
 */
export async function getLearnedCorrelations() {
  const { data } = await apiClient.get("/correlations-apprises");
  return data;
}

export async function acceptLearnedCorrelation(id) {
  await apiClient.post(`/correlations-apprises/${id}/acceptation`);
}

export async function rejectLearnedCorrelation(id) {
  await apiClient.post(`/correlations-apprises/${id}/rejet`);
}

/**
 * Les deux sens possibles pour faire entrer un lien appris dans la topologie, celui proposé par le
 * serveur en premier ({@code amontProposeId} : l'équipement dont chaque panne entraîne l'autre).
 */
export function learnedDirections(correlation) {
  const firstDepends = {
    equipmentId: correlation.premierEquipementId,
    upstreamId: correlation.secondEquipementId,
    label: `${correlation.premierEquipement} dépend de ${correlation.secondEquipement}`,
  };
  const secondDepends = {
    equipmentId: correlation.secondEquipementId,
    upstreamId: correlation.premierEquipementId,
    label: `${correlation.secondEquipement} dépend de ${correlation.premierEquipement}`,
  };
  return correlation.amontProposeId === correlation.premierEquipementId
    ? [secondDepends, firstDepends]
    : [firstDepends, secondDepends];
}

/** « 6 fois sur 6 » : la confiance dite en nombres plutôt qu'en pourcentage abstrait. */
export function formatConfidence(correlation) {
  const together = Number(correlation?.ensemble) || 0;
  const windows = Math.min(
    Number(correlation?.fenetresPremier) || 0,
    Number(correlation?.fenetresSecond) || 0,
  );
  if (windows === 0) {
    return "—";
  }
  const percent = Math.round((Number(correlation?.confiance) || 0) * 100);
  return `${together} fois sur ${windows} (${percent} %)`;
}
