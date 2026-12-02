import apiClient from "./client.js";

/** État du Wi-Fi par zone, d'après les capteurs (ADR 0062). */
export async function listWifiZones(siteId) {
  const { data } = await apiClient.get("/wifi/zones", {
    params: siteId ? { siteId } : {},
  });
  return data;
}

/** Bornes Wi-Fi : dernier état lu sur le contrôleur et capteurs associés. */
export async function listAccessPoints(siteId) {
  const { data } = await apiClient.get("/wifi/bornes", {
    params: siteId ? { siteId } : {},
  });
  return data;
}

/** Rapport Wi-Fi des 30 derniers jours (ou de la période donnée). */
export async function getWifiReport(siteId) {
  const { data } = await apiClient.get("/wifi/rapport", {
    params: siteId ? { siteId } : {},
  });
  return data;
}

/** Bilans de reprise du Wi-Fi après les retours de courant. */
export async function listWifiReviews(siteId) {
  const { data } = await apiClient.get("/wifi/bilans", {
    params: siteId ? { siteId } : {},
  });
  return data;
}
