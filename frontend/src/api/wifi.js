import apiClient from "./client.js";

/** État du Wi-Fi par zone, d'après les capteurs (ADR 0062). */
export async function listWifiZones(siteId) {
  const { data } = await apiClient.get("/wifi/zones", { params: siteId ? { siteId } : {} });
  return data;
}
