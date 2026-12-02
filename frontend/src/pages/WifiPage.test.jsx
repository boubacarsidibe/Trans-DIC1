import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App.jsx";
import apiClient from "../api/client.js";
import { validateEquipment } from "../api/equipment.js";
import { AuthProvider } from "../auth/AuthContext.jsx";
import { clearSession, saveSession } from "../auth/session.js";

vi.mock("../api/client.js", () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}));
vi.mock("../auth/refresh.js", () => ({ refreshSession: vi.fn() }));
vi.mock("../api/live.js", () => ({ subscribe: vi.fn(() => () => {}) }));

const ZONES = [
  {
    id: "z1",
    siteId: "s1",
    siteName: "Campus",
    zone: "Amphi 2",
    state: "DEGRADED",
    sensors: 2,
    sensorsMeasured: 2,
    sensorsFailing: 1,
    signalMedian: -67,
    dhcpTimeMedian: 820,
    lossMax: 6.5,
    lastMeasureAt: "2026-12-02T10:00:00Z",
    sensorList: [
      { id: "c1", name: "Capteur amphi 2 avant", ok: true },
      { id: "c2", name: "Capteur amphi 2 fond", ok: false },
    ],
  },
  {
    id: "z2",
    siteId: "s1",
    siteName: "Campus",
    zone: "Bibliothèque",
    state: "UNKNOWN",
    sensors: 1,
    sensorsMeasured: 0,
    sensorsFailing: 0,
    signalMedian: null,
    dhcpTimeMedian: null,
    lossMax: null,
    lastMeasureAt: null,
    sensorList: [{ id: "c3", name: "Capteur biblio", ok: null }],
  },
];

function mockApi(zones = ZONES) {
  apiClient.get.mockImplementation(async (url, config) => {
    if (url === "/wifi/zones") {
      const siteId = config?.params?.siteId;
      return { data: siteId === "s2" ? [] : zones };
    }
    if (url === "/wifi/bornes") {
      return {
        data: [
          {
            equipmentId: "b1",
            name: "Borne amphi 2",
            siteName: "Campus",
            zone: "Amphi 2",
            connected: false,
            clients: null,
            channelUtil2g: null,
            channelUtil5g: null,
            uptimeSeconds: null,
            sensorsAssociated: 2,
          },
        ],
      };
    }
    if (url === "/wifi/rapport") {
      return {
        data: {
          from: "2026-11-02T00:00:00Z",
          to: "2026-12-02T00:00:00Z",
          zones: [
            {
              siteName: "Campus",
              zone: "Amphi 2",
              sensors: 2,
              samples: 8,
              downtimeShare: 12.5,
              signalMedian: -63.5,
            },
          ],
          saturation: [{ weekday: 1, hour: 10, clientsAvg: 40, channelUtilAvg: 70 }],
          powerReturns: 0,
          meanRecoveryMinutes: null,
          notRecovered: 0,
        },
      };
    }
    if (url === "/wifi/relances") {
      return {
        data: [
          {
            id: "x1",
            accessPointName: "Borne hall",
            state: "PENDING_APPROVAL",
            automatic: true,
            forcedApproval: true,
            requestedBy: "système",
            requestedAt: "2026-11-20T08:20:00Z",
            outcome: null,
            motive: null,
          },
        ],
      };
    }
    if (url === "/wifi/bilans") {
      return {
        data: [
          {
            id: "r1",
            siteName: "Campus",
            detectedAt: "2026-11-20T08:04:00Z",
            trigger: "REBOOT_BURST",
            verdict: "SOME_SILENT",
            recoveryMinutes: null,
            accessPoints: [
              { equipmentId: "b1", name: "Borne amphi 2", state: "SILENT" },
              { equipmentId: "b2", name: "Borne hall", state: "BACK" },
            ],
          },
        ],
      };
    }
    if (url === "/sites") {
      return {
        data: {
          content: [
            { id: "s1", name: "Campus" },
            { id: "s2", name: "Annexe" },
          ],
        },
      };
    }
    return { data: [] };
  });
}

function renderPage(role = "VIEWER") {
  saveSession({ accessToken: "jeton", role, expiresIn: 3600 });
  return render(
    <MemoryRouter initialEntries={["/wifi"]}>
      <AuthProvider>
        <App />
      </AuthProvider>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  clearSession();
  vi.resetAllMocks();
});

describe("Wi-Fi", () => {
  it("montre une ligne par zone avec son état en clair", async () => {
    mockApi();
    renderPage();

    const amphi = (await screen.findByText("Amphi 2")).closest("tr");
    expect(within(amphi).getByText("Perturbé")).toBeInTheDocument();
    expect(within(amphi).getByText("1 en échec sur 2")).toBeInTheDocument();
    expect(within(amphi).getByText("-67 dBm")).toBeInTheDocument();
    expect(within(amphi).getByText("6.5 %")).toBeInTheDocument();

    const biblio = screen.getByText("Bibliothèque").closest("tr");
    expect(within(biblio).getByText("Inconnu")).toBeInTheDocument();
    expect(within(biblio).getByText("aucun relevé récent")).toBeInTheDocument();
  });

  it("chaque capteur mène à l'historique de ses mesures", async () => {
    mockApi();
    renderPage();

    const link = await screen.findByRole("link", {
      name: "Capteur amphi 2 fond",
    });
    expect(link).toHaveAttribute("href", "/equipements/c2/historique");
  });

  it("filtre par site", async () => {
    mockApi();
    renderPage();
    await screen.findByText("Amphi 2");

    await userEvent.selectOptions(screen.getByLabelText("Site"), "s2");

    expect(await screen.findByText(/Aucun capteur Wi-Fi/)).toBeInTheDocument();
    expect(apiClient.get).toHaveBeenCalledWith("/wifi/zones", {
      params: { siteId: "s2" },
    });
  });

  it("dit quoi faire quand aucun capteur n'est déclaré", async () => {
    mockApi([]);
    renderPage();

    expect(await screen.findByText(/Aucun capteur Wi-Fi/)).toBeInTheDocument();
  });

  it("exige une zone pour un capteur et une adresse MAC valide", () => {
    const base = {
      inventoryCode: "CAP-1",
      name: "Capteur",
      managementAddress: "10.0.0.5",
      type: "WIFI_SENSOR",
      status: "UP",
      siteId: "s1",
    };
    expect(validateEquipment({ ...base, zone: "" }).zone).toMatch(/zone/);
    expect(validateEquipment({ ...base, zone: "Amphi", macAddress: "zz" }).macAddress).toMatch(/MAC/);
    expect(
      validateEquipment({
        ...base,
        zone: "Amphi",
        macAddress: "AA-BB-CC-DD-EE-FF",
      }),
    ).toEqual({});
  });

  it("l'onglet Bornes montre une borne déconnectée et ses capteurs", async () => {
    mockApi();
    renderPage();
    await screen.findByText("Amphi 2");

    await userEvent.click(screen.getByRole("tab", { name: "Bornes" }));

    const row = (await screen.findByRole("link", { name: "Borne amphi 2" })).closest("tr");
    expect(within(row).getByText("Déconnectée")).toBeInTheDocument();
    expect(within(row).getByText("2")).toBeInTheDocument();
  });

  it("l'onglet Rapport montre le temps sans Wi-Fi et la grille de saturation", async () => {
    mockApi();
    renderPage();
    await screen.findByText("Amphi 2");

    await userEvent.click(screen.getByRole("tab", { name: "Rapport" }));

    expect(await screen.findByText("12.5 %")).toBeInTheDocument();
    const grid = screen.getByRole("table", {
      name: "Saturation par heure et jour",
    });
    expect(within(grid).getByText("40")).toBeInTheDocument();
    expect(screen.getByText(/Aucun retour de courant/)).toBeInTheDocument();
  });

  it("l'onglet Après coupure liste les bornes restées muettes", async () => {
    mockApi();
    renderPage();
    await screen.findByText("Amphi 2");

    await userEvent.click(screen.getByRole("tab", { name: "Après coupure" }));

    expect(await screen.findByText("Bornes muettes")).toBeInTheDocument();
    expect(screen.getByText("Borne amphi 2 · muette")).toBeInTheDocument();
    expect(screen.getByText("Borne hall · revenue")).toBeInTheDocument();
  });

  it("un opérateur demande la relance d'une borne déconnectée", async () => {
    mockApi();
    apiClient.post.mockResolvedValue({ data: { id: "x2", state: "PENDING_APPROVAL" } });
    renderPage("NOC_OPERATOR");
    await screen.findByText("Amphi 2");
    await userEvent.click(screen.getByRole("tab", { name: "Bornes" }));

    await userEvent.click(await screen.findByRole("button", { name: "Demander la relance" }));

    expect(apiClient.post).toHaveBeenCalledWith("/wifi/bornes/b1/relance", {
      motif: expect.stringContaining("relance"),
    });
    expect(await screen.findByText(/doit l'approuver/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Approuver" })).not.toBeInTheDocument();
  });

  it("un administrateur approuve une relance en attente", async () => {
    mockApi();
    apiClient.post.mockResolvedValue({ data: { id: "x1", state: "SENT" } });
    renderPage("ADMIN");
    await screen.findByText("Amphi 2");
    await userEvent.click(screen.getByRole("tab", { name: "Bornes" }));

    const list = await screen.findByRole("table", { name: "Relances des bornes" });
    expect(within(list).getByText("approbation imposée")).toBeInTheDocument();
    await userEvent.click(within(list).getByRole("button", { name: "Approuver" }));

    expect(apiClient.post).toHaveBeenCalledWith("/wifi/relances/x1/approbation");
  });

  it("un lecteur ne voit ni bouton de relance ni liste des relances", async () => {
    mockApi();
    renderPage("VIEWER");
    await screen.findByText("Amphi 2");
    await userEvent.click(screen.getByRole("tab", { name: "Bornes" }));

    await screen.findByRole("link", { name: "Borne amphi 2" });
    expect(screen.queryByRole("button", { name: "Demander la relance" })).not.toBeInTheDocument();
    expect(screen.queryByRole("table", { name: "Relances des bornes" })).not.toBeInTheDocument();
  });
});
