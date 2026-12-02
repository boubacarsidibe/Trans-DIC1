import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App.jsx";
import apiClient from "../api/client.js";
import { AuthProvider } from "../auth/AuthContext.jsx";
import { clearSession, saveSession } from "../auth/session.js";

vi.mock("../api/client.js", () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}));
vi.mock("../api/live.js", () => ({ subscribe: vi.fn(() => () => {}) }));
vi.mock("../auth/refresh.js", () => ({ refreshSession: vi.fn() }));

function renderAt(path, role) {
  saveSession({ accessToken: "jeton", role, expiresIn: 3600 });
  return render(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider>
        <App />
      </AuthProvider>
    </MemoryRouter>,
  );
}

const menu = () => screen.getByRole("navigation", { name: "Navigation principale" });
const themes = () => screen.getAllByRole("heading", { level: 2 }).map((heading) => heading.textContent);
const card = (name) => screen.getByRole("link", { name: new RegExp(`^${name}`) });

beforeEach(() => {
  clearSession();
  vi.resetAllMocks();
  apiClient.get.mockResolvedValue({ data: [] });
});

describe("menu principal", () => {
  it("ne garde que le travail de tous les jours et met le paramétrage en bas", () => {
    renderAt("/tableau-de-bord", "ADMIN");
    const links = within(menu()).getAllByRole("link");
    expect(links.map((link) => link.textContent)).toContain("Alertes");
    expect(links.map((link) => link.textContent)).toContain("Topologie");
    for (const name of ["Jetons d'API", "Règles", "Utilisateurs", "Canaux", "Sites", "Modèles", "Hyperviseurs"]) {
      expect(within(menu()).queryByRole("link", { name })).not.toBeInTheDocument();
    }
    const last = links.at(-1);
    expect(last).toHaveTextContent("Paramétrage");
    expect(last).toHaveAttribute("href", "/parametrage");
  });

  it("allume « Paramétrage » sur une page de réglage, qui garde son adresse et propose d'y revenir", async () => {
    renderAt("/jetons", "VIEWER");
    expect(await screen.findByRole("heading", { name: "Jetons d'API" })).toBeInTheDocument();
    expect(within(menu()).getByRole("link", { name: "Paramétrage" })).toHaveClass("rail-link-here");
    expect(within(screen.getByRole("main")).getByRole("link", { name: "Paramétrage" })).toHaveAttribute(
      "href",
      "/parametrage",
    );
  });

  it("n'ajoute pas de retour au paramétrage sur une page du menu principal", async () => {
    renderAt("/astreinte", "ADMIN");
    expect(await screen.findByRole("heading", { name: "Astreinte" })).toBeInTheDocument();
    expect(within(screen.getByRole("main")).queryByRole("link", { name: "Paramétrage" })).not.toBeInTheDocument();
    expect(within(menu()).getByRole("link", { name: "Paramétrage" })).not.toHaveClass("rail-link-here");
  });
});

describe("page Paramétrage", () => {
  it("range les réglages par thème, chacun avec une phrase, et y mène en un clic", async () => {
    const user = userEvent.setup();
    renderAt("/parametrage", "ADMIN");
    expect(screen.getByRole("heading", { name: "Paramétrage", level: 1 })).toBeInTheDocument();
    expect(themes()).toEqual([
      "Mon compte",
      "Comptes et accès",
      "Parc et collecte",
      "Alertes et notifications",
      "Rapports et publication",
    ]);
    expect(card("Jetons d'API")).toHaveTextContent("sans votre mot de passe");
    expect(card("Utilisateurs")).toHaveAttribute("href", "/utilisateurs");
    expect(card("Plannings d'astreinte")).toHaveAttribute("href", "/astreinte");
    expect(card("Gestion des pages de statut")).toHaveAttribute("href", "/pages-statut");

    await user.click(card("Jetons d'API"));
    expect(await screen.findByRole("heading", { name: "Jetons d'API", level: 1 })).toBeInTheDocument();
  });

  it("ne montre au lecteur que les réglages qu'il peut ouvrir", () => {
    renderAt("/parametrage", "VIEWER");
    expect(themes()).toEqual(["Mon compte", "Parc et collecte", "Alertes et notifications"]);
    expect(card("Sites")).toHaveAttribute("href", "/sites");
    expect(card("Règles d'alerte")).toHaveAttribute("href", "/regles");
    for (const name of ["Utilisateurs", "Import CSV", "Découverte", "Canaux de notification", "Plannings d'astreinte"]) {
      expect(screen.queryByRole("link", { name: new RegExp(`^${name}`) })).not.toBeInTheDocument();
    }
  });

  it("ouvre l'import CSV à l'opérateur NOC, pas la découverte", () => {
    renderAt("/parametrage", "NOC_OPERATOR");
    expect(card("Import CSV")).toHaveAttribute("href", "/import");
    expect(screen.queryByRole("link", { name: /^Découverte/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Comptes et accès" })).not.toBeInTheDocument();
  });
});
