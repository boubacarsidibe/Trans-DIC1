import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it } from "vitest";
import Honeycomb, { hiveDensity } from "./Honeycomb.jsx";

const hosts = (count) =>
  Array.from({ length: count }, (_, i) => ({
    id: `h${i}`,
    name: `hote-${String(i).padStart(3, "0")}`,
    status: "UP",
    activeAlerts: 2,
    lastSeen: new Date().toISOString(),
  }));

function renderHive(count) {
  return render(
    <MemoryRouter>
      <Honeycomb hosts={hosts(count)} />
    </MemoryRouter>,
  );
}

describe("carte du parc en alvéoles", () => {
  it("rétrécit les alvéoles quand le parc grandit", () => {
    expect(hiveDensity(30)).toBe("large");
    expect(hiveDensity(31)).toBe("medium");
    expect(hiveDensity(90)).toBe("medium");
    expect(hiveDensity(91)).toBe("compact");
  });

  it("nomme les alvéoles d'un petit parc et montre le nombre d'alertes", () => {
    renderHive(3);
    expect(screen.getByRole("list", { name: "Carte du parc" })).toHaveClass("hive-large");
    expect(screen.getByText("hote-000")).toBeInTheDocument();
    expect(screen.getAllByText("2")).toHaveLength(3);
  });

  it("garde le nom au survol et pour les lecteurs d'écran dans un grand parc", () => {
    renderHive(120);
    expect(screen.getByRole("list", { name: "Carte du parc" })).toHaveClass("hive-compact");
    expect(screen.queryByText("hote-000")).not.toBeInTheDocument();
    const cell = screen.getByRole("link", { name: /^hote-000 : / });
    expect(cell).toHaveAttribute("title", expect.stringContaining("hote-000"));
    expect(cell).toHaveAttribute("href", "/equipements/h0/historique");
  });
});
