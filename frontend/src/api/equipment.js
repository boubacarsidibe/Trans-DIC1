import apiClient from "./client.js";

export const EQUIPMENT_TYPES = [
  "SERVER",
  "ROUTER",
  "SWITCH",
  "VIRTUAL_MACHINE",
  "WIFI_ACCESS_POINT",
  "WIFI_SENSOR",
];

export const EQUIPMENT_STATUSES = [
  "UP",
  "DOWN",
  "DEGRADED",
  "MAINTENANCE",
  "UNKNOWN",
];

export const PAGE_SIZE = 10;

export async function listEquipment({ page = 0, size = PAGE_SIZE, status, type, siteId, q } = {}) {
  const params = { page, size };
  if (status) params.status = status;
  if (type) params.type = type;
  if (siteId) params.siteId = siteId;
  if (q) params.q = q;
  const { data } = await apiClient.get("/equipements", { params });
  return data;
}

// Tous les équipements (identifiant et nom), page par page : filtres et portées ne s'arrêtent pas
// aux 200 premiers. Plafond de sécurité à 50 pages (10 000 équipements).
export async function listAllEquipment() {
  const all = [];
  for (let page = 0; page < 50; page += 1) {
    const data = await listEquipment({ page, size: 200 });
    all.push(...(data.content ?? []).map(({ id, name }) => ({ id, name })));
    if (page + 1 >= (data.page?.totalPages ?? 0)) break;
  }
  return all;
}

// Les sites viennent de l'API /sites : un site sans équipement doit pouvoir recevoir le premier.
export async function listSites() {
  const { data } = await apiClient.get("/sites", {
    params: { page: 0, size: 200, status: "ACTIVE" },
  });
  return (data.content ?? []).map(({ id, name }) => ({ id, name }));
}

export async function createEquipment(payload) {
  const { data } = await apiClient.post("/equipements", payload);
  return data;
}

export async function updateEquipment(id, payload) {
  const { data } = await apiClient.put(`/equipements/${id}`, payload);
  return data;
}

export async function deleteEquipment(id) {
  await apiClient.delete(`/equipements/${id}`);
}

// Import CSV (FEAT-07) : l'aperçu ne crée rien, l'import refait la validation côté serveur.
const CSV_HEADERS = { headers: { "Content-Type": "text/csv" }, timeout: 30_000 };

export async function previewImport(csv) {
  const { data } = await apiClient.post("/equipements/import/apercu", csv, CSV_HEADERS);
  return data;
}

export async function importEquipment(csv) {
  const { data } = await apiClient.post("/equipements/import", csv, CSV_HEADERS);
  return data;
}

const MAC = /^[0-9a-f]{2}([:-][0-9a-f]{2}){5}$|^[0-9a-f]{12}$/i;

const LIMITS = { inventoryCode: 64, name: 120, managementAddress: 45 };
const LABELS = {
  inventoryCode: "Le code d'inventaire",
  name: "Le nom",
  managementAddress: "L'adresse de gestion",
};

// Règles alignées sur EquipmentRequest côté backend.
export function validateEquipment(values) {
  const errors = {};
  Object.entries(LIMITS).forEach(([field, max]) => {
    const value = (values[field] ?? "").trim();
    if (!value) errors[field] = `${LABELS[field]} est obligatoire.`;
    else if (value.length > max)
      errors[field] = `${LABELS[field]} ne doit pas dépasser ${max} caractères.`;
  });
  if (!values.type) errors.type = "Le type est obligatoire.";
  if (!values.status) errors.status = "Le statut est obligatoire.";
  if (!values.siteId) errors.siteId = "Le site est obligatoire.";
  if ((values.zone ?? "").trim().length > 120)
    errors.zone = "La zone ne doit pas dépasser 120 caractères.";
  const mac = (values.macAddress ?? "").trim();
  if (mac && !MAC.test(mac))
    errors.macAddress = "Adresse MAC attendue au format aa:bb:cc:dd:ee:ff.";
  if (values.type === "WIFI_SENSOR" && !(values.zone ?? "").trim())
    errors.zone = "Un capteur Wi-Fi doit indiquer sa zone (salle, bâtiment).";
  return errors;
}
