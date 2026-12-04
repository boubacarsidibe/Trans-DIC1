import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { describe, expect, it } from "vitest";
import FullListPage from "../pages/FullListPage.jsx";
import ShortList from "./ShortList.jsx";

const NAMES = ["sw-01", "sw-02", "ap-01", "ap-02", "ap-03"];

function renderAt(items) {
  return render(
    <MemoryRouter initialEntries={["/topologie"]}>
      <Routes>
        <Route path="/topologie" element={<p>Impact : <ShortList title="Équipements touchés" items={items} /></p>} />
        <Route path="/liste" element={<FullListPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("ShortList", () => {
  it("affiche tout quand la liste a trois éléments au plus", () => {
    renderAt(NAMES.slice(0, 3));
    expect(screen.getByText("Impact : sw-01, sw-02, ap-01")).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Voir tout" })).not.toBeInTheDocument();
  });

  it("n'affiche que les trois premiers et ouvre la liste complète sur une autre page", async () => {
    renderAt(NAMES);
    expect(screen.getByText(/sw-01, sw-02, ap-01 et 2 autres/)).toBeInTheDocument();
    expect(screen.queryByText(/ap-03/)).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole("link", { name: "Voir tout" }));

    expect(screen.getByRole("heading", { name: "Équipements touchés" })).toBeInTheDocument();
    expect(screen.getAllByRole("listitem").map((li) => li.textContent)).toEqual(NAMES);
    expect(screen.getByRole("link", { name: "Retour" })).toHaveAttribute("href", "/topologie");
  });

  it("sans routeur, résume sans lien", () => {
    render(<ShortList items={NAMES} />);
    expect(screen.getByText("sw-01, sw-02, ap-01 et 2 autres")).toBeInTheDocument();
  });
});
