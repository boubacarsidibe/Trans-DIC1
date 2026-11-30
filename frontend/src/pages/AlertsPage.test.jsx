import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App.jsx";
import apiClient from "../api/client.js";
import { subscribe } from "../api/live.js";
import { AuthProvider } from "../auth/AuthContext.jsx";
import { clearSession, saveSession } from "../auth/session.js";

vi.mock("../api/client.js", () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}));
vi.mock("../api/live.js", () => ({ subscribe: vi.fn(() => () => {}) }));
vi.mock("../auth/refresh.js", () => ({ refreshSession: vi.fn() }));

const alert = (overrides = {}) => ({
  id: "a1",
  equipmentId: "e1",
  equipmentName: "Routeur cœur",
  ruleName: "CPU haut",
  type: "THRESHOLD",
  state: "OPEN",
  severity: "CRITICAL",
  message: "CPU haut : cpu.usage = 95 %",
  triggeredAt: "2026-10-28T10:00:00Z",
  takenAt: null,
  resolvedAt: null,
  assignee: null,
  ...overrides,
});

const pageOf = (content, totalPages = 1) => ({
  data: { content, page: { totalPages, number: 0, totalElements: content.length, size: 10 } },
});

function renderAlerts() {
  return render(
    <MemoryRouter initialEntries={["/alertes"]}>
      <AuthProvider>
        <App />
      </AuthProvider>
    </MemoryRouter>,
  );
}

function signIn(role) {
  saveSession({ accessToken: "jeton", role, expiresIn: 3600 });
}

beforeEach(() => {
  clearSession();
  vi.resetAllMocks();
});

describe("page des alertes", () => {
  it("affiche l'état vide et l'erreur de chargement", async () => {
    signIn("VIEWER");
    apiClient.get.mockResolvedValueOnce(pageOf([]));
    const { unmount } = renderAlerts();
    expect(await screen.findByText("Aucune alerte.")).toBeInTheDocument();
    unmount();

    apiClient.get.mockRejectedValueOnce(new Error("boom"));
    renderAlerts();
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Impossible de charger les alertes.",
    );
  });

  it("n'offre aucune action à un lecteur", async () => {
    signIn("VIEWER");
    apiClient.get.mockResolvedValue(pageOf([alert()]));
    renderAlerts();

    await screen.findByText("Routeur cœur");
    expect(screen.getByRole("button", { name: /Historique/ })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Prendre en charge/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Résoudre/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Archiver/ })).not.toBeInTheDocument();
  });

  it("laisse un opérateur prendre en charge puis résoudre", async () => {
    signIn("NOC_OPERATOR");
    apiClient.get.mockResolvedValue(pageOf([alert()]));
    apiClient.post.mockResolvedValue({ data: alert({ state: "IN_PROGRESS" }) });
    renderAlerts();

    await userEvent.click(
      await screen.findByRole("button", { name: /Prendre en charge l'alerte/ }),
    );
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith("/alertes/a1/prise-en-charge"),
    );
    expect(await screen.findByRole("status")).toHaveTextContent("prise en charge");

    await userEvent.click(
      await screen.findByRole("button", { name: /Résoudre l'alerte/ }),
    );
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith("/alertes/a1/resolution", {}),
    );
    expect(screen.queryByRole("button", { name: /Archiver/ })).not.toBeInTheDocument();
  });

  it("réserve l'archivage d'une alerte résolue à l'administrateur", async () => {
    signIn("ADMIN");
    apiClient.get.mockResolvedValue(pageOf([alert({ state: "RESOLVED" })]));
    apiClient.post.mockResolvedValue({ data: alert({ state: "ARCHIVED" }) });
    renderAlerts();

    await userEvent.click(
      await screen.findByRole("button", { name: /Archiver l'alerte/ }),
    );
    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith("/alertes/a1/archivage"),
    );
  });

  it("explique un conflit d'état et recharge la liste", async () => {
    signIn("NOC_OPERATOR");
    apiClient.get.mockResolvedValue(pageOf([alert()]));
    apiClient.post.mockRejectedValue({ response: { status: 409 } });
    renderAlerts();

    await userEvent.click(
      await screen.findByRole("button", { name: /Prendre en charge l'alerte/ }),
    );

    expect(await screen.findByRole("alert")).toHaveTextContent("changé d'état");
    expect(apiClient.get.mock.calls.length).toBeGreaterThan(1);
  });

  it("filtre par état et pagine", async () => {
    signIn("VIEWER");
    apiClient.get.mockResolvedValue(pageOf([alert()], 2));
    renderAlerts();

    await userEvent.selectOptions(
      await screen.findByLabelText("État"),
      "RESOLVED",
    );
    await waitFor(() =>
      expect(apiClient.get).toHaveBeenLastCalledWith("/alertes", {
        params: { page: 0, size: 10, state: "RESOLVED" },
      }),
    );

    await userEvent.click(screen.getByRole("button", { name: "Suivant" }));
    await waitFor(() =>
      expect(apiClient.get).toHaveBeenLastCalledWith("/alertes", {
        params: { page: 1, size: 10, state: "RESOLVED" },
      }),
    );
  });

  it("affiche l'historique d'une alerte", async () => {
    signIn("VIEWER");
    apiClient.get.mockImplementation(async (url) =>
      url === "/alertes/a1"
        ? {
            data: {
              alert: alert(),
              events: [
                {
                  type: "OPENED",
                  newState: "OPEN",
                  author: null,
                  comment: null,
                  occurredAt: "2026-10-28T10:00:00Z",
                },
                {
                  type: "TAKEN",
                  newState: "IN_PROGRESS",
                  author: "khadija",
                  comment: "Je regarde",
                  occurredAt: "2026-10-28T10:05:00Z",
                },
              ],
            },
          }
        : pageOf([alert()]),
    );
    renderAlerts();

    await userEvent.click(
      await screen.findByRole("button", { name: /Historique de l'alerte/ }),
    );

    const history = await screen.findByRole("region", {
      name: "Historique de l'alerte",
    });
    expect(history).toHaveTextContent("Ouverte (automatique)");
    expect(history).toHaveTextContent("Prise en charge par khadija : Je regarde");
  });

  it("montre le diagnostic dans le détail et ouvre une alerte voisine", async () => {
    signIn("VIEWER");
    const neighbour = alert({ id: "a9", equipmentName: "Routeur amont" });
    apiClient.get.mockImplementation(async (url) => {
      if (url === "/alertes/a1/diagnostic") {
        return {
          data: {
            alerteId: "a1",
            fenetreMinutes: 30,
            resume: "Le routeur Routeur cœur est en alerte sur la règle « CPU haut » depuis 10:00.",
            impact: { racine: true, equipementsEnAval: 0, equipements: [], services: [], sites: [] },
            causesProbables: [],
            alertesVoisines: [
              { id: "a9", equipementId: "e9", equipementNom: "Routeur amont", type: "COLLECTION", severite: "CRITICAL", etat: "OPEN", message: "Plus de réponse", declencheeLe: "2026-10-28T09:59:00Z", relation: "AMONT" },
            ],
            evenementsRecents: [],
            changementsRecents: [],
            contexteMetrique: null,
            incidentsSimilaires: { nombre: 0, dernieres: [] },
            pistes: ["Consulter l'historique.", "Noter la résolution."],
          },
        };
      }
      if (url === "/alertes/a1") return { data: { alert: alert(), events: [] } };
      if (url === "/alertes/a9") return { data: { alert: neighbour, events: [] } };
      if (url === "/alertes/a9/diagnostic") return { data: { alerteId: "a9", resume: "Diagnostic du routeur amont." } };
      return pageOf([alert()]);
    });
    renderAlerts();

    await userEvent.click(await screen.findByRole("button", { name: /Historique de l'alerte/ }));
    const panel = await screen.findByRole("region", { name: "Diagnostic de l'alerte" });
    expect(panel).toHaveTextContent("est en alerte sur la règle « CPU haut »");

    await userEvent.click(screen.getByRole("button", { name: "Ouvrir l'alerte de Routeur amont" }));
    expect(await screen.findByText("Diagnostic du routeur amont.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Historique : Routeur amont" })).toBeInTheDocument();
  });

  it("se recharge quand le serveur signale un changement d'alerte", async () => {
    signIn("VIEWER");
    apiClient.get.mockResolvedValue(pageOf([alert()]));
    renderAlerts();
    await screen.findByText("Routeur cœur");
    const before = apiClient.get.mock.calls.length;

    apiClient.get.mockResolvedValue(pageOf([alert(), alert({ id: "a2", equipmentName: "Switch campus" })]));
    // Le dernier abonnement est celui de la page ; plusieurs signaux rapprochés n'en font qu'un.
    const onEvent = subscribe.mock.calls.at(-1)[0];
    onEvent({ name: "ready", data: "{}" });
    onEvent({ name: "alerts", data: "{}" });
    onEvent({ name: "alerts", data: "{}" });

    expect(await screen.findByText("Switch campus")).toBeInTheDocument();
    expect(apiClient.get.mock.calls.length - before).toBe(1);
  });

  it("indique si le flux en direct est connecté", async () => {
    signIn("VIEWER");
    apiClient.get.mockResolvedValue(pageOf([]));
    renderAlerts();
    await screen.findByText("Aucune alerte.");
    expect(screen.getByText(/Hors ligne/)).toBeInTheDocument();

    const options = subscribe.mock.calls.at(-1)[1];
    await waitFor(() => options.onStatus(true));

    expect(await screen.findByText(/En direct/)).toBeInTheDocument();
  });
});

describe("types d'alerte", () => {
  it("affiche en français le type d'une alerte de prévision, pas celui d'une alerte de seuil", async () => {
    signIn("VIEWER");
    apiClient.get.mockResolvedValue(
      pageOf([
        alert(),
        alert({
          id: "a3",
          equipmentName: "Serveur de fichiers",
          ruleName: null,
          type: "FORECAST",
          severity: "WARNING",
          message: "Disque plein dans ~12 jours (tendance +2,0 %/jour, confiance haute)",
        }),
      ]),
    );
    renderAlerts();

    const forecastRow = (await screen.findByText("Serveur de fichiers")).closest("tr");
    expect(forecastRow).toHaveTextContent("Prévision · Disque plein dans ~12 jours");
    const thresholdRow = screen.getByText("Routeur cœur").closest("tr");
    expect(thresholdRow).not.toHaveTextContent("Seuil ·");
  });
});

describe("alertes regroupées", () => {
  it("explique pourquoi une alerte est regroupée", async () => {
    saveSession({ accessToken: "jeton", role: "VIEWER", expiresIn: 3600 });
    apiClient.get.mockResolvedValue({
      data: {
        content: [
          { id: "a2", severity: "CRITICAL", state: "OPEN", equipmentName: "Commutateur", message: "Plus de réponse", triggeredAt: "2026-10-31T08:00:20Z", parentAlertId: "a1", correlationReason: "Amont injoignable : Routeur cœur" },
        ],
        page: { totalPages: 1 },
      },
    });
    render(
      <MemoryRouter initialEntries={["/alertes"]}>
        <AuthProvider>
          <App />
        </AuthProvider>
      </MemoryRouter>,
    );
    expect(await screen.findByText(/Regroupée, sans notification : Amont injoignable : Routeur cœur/)).toBeInTheDocument();
  });
});

describe("alertes rouvertes", () => {
  it("indique quand une alerte a été rouverte par une nouvelle panne", async () => {
    saveSession({ accessToken: "jeton", role: "VIEWER", expiresIn: 3600 });
    apiClient.get.mockResolvedValue({
      data: {
        content: [
          { id: "r1", severity: "CRITICAL", state: "OPEN", equipmentName: "SW-A", message: "Équipement injoignable", triggeredAt: "2026-11-29T15:09:00Z", lastOpenedAt: "2026-11-29T23:12:00Z" },
          { id: "r2", severity: "WARNING", state: "OPEN", equipmentName: "SW-B", message: "Disque plein", triggeredAt: "2026-11-29T22:30:00Z", lastOpenedAt: "2026-11-29T22:30:00Z" },
        ],
        page: { totalPages: 1 },
      },
    });
    render(
      <MemoryRouter initialEntries={["/alertes"]}>
        <AuthProvider>
          <App />
        </AuthProvider>
      </MemoryRouter>,
    );
    expect(await screen.findAllByText(/^Rouverte le /)).toHaveLength(1);
  });
});
