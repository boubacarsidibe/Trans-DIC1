import { useMemo, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { ArrowLeft } from "lucide-react";
import PageHeader from "../ui/PageHeader.jsx";

/** Liste complète ouverte par « Voir tout » (composant ShortList), avec un filtre. */
function FullListPage() {
  const { state } = useLocation();
  const items = Array.isArray(state?.items) ? state.items : [];
  const back = typeof state?.back === "string" && state.back.startsWith("/") ? state.back : "/tableau-de-bord";
  const [filter, setFilter] = useState("");

  const shown = useMemo(() => {
    const needle = filter.trim().toLocaleLowerCase("fr");
    return needle ? items.filter((item) => item.toLocaleLowerCase("fr").includes(needle)) : items;
  }, [items, filter]);

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader
          title={state?.title || "Liste complète"}
          description={`${items.length} élément${items.length > 1 ? "s" : ""}.`}
        />
        <p>
          <Link to={back} className="btn btn-secondary btn-sm">
            <ArrowLeft size={14} aria-hidden="true" />
            Retour
          </Link>
        </p>
        {items.length === 0 ? (
          <p className="notice notice-warn" role="status">
            Cette liste n'est plus disponible : revenez à la page d'origine et cliquez à nouveau sur « Voir tout ».
          </p>
        ) : (
          <section className="panel mt-4" aria-label={state?.title || "Liste complète"}>
            <label className="toolbar-field">
              Filtrer
              <input type="search" value={filter} onChange={(e) => setFilter(e.target.value)} />
            </label>
            <ol className="full-list">
              {shown.map((item, i) => (
                <li key={`${i}-${item}`}>{item}</li>
              ))}
            </ol>
            {shown.length === 0 && <p className="text-slate-400">Aucun élément ne correspond.</p>}
          </section>
        )}
      </div>
    </main>
  );
}

export default FullListPage;
