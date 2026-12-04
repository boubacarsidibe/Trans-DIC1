import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { ArrowLeft, Maximize, Minus, Plus } from "lucide-react";
import { downstream, getTopology } from "../api/topology.js";
import TopologyGraph, { layoutTopology } from "../ui/TopologyGraph.jsx";

const ZOOM_MIN = 0.2;
const ZOOM_MAX = 2;
const ZOOM_STEP = 1.25;
const clamp = (value) => Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, value));

/**
 * Plan de la topologie sur tout l'écran : le graphe garde une taille lisible, on le parcourt
 * en faisant glisser, on zoome avec les boutons ou Ctrl + molette, on réduit à un site.
 */
function TopologyPlanPage() {
  const [graph, setGraph] = useState({ nodes: [], links: [] });
  const [error, setError] = useState("");
  const [site, setSite] = useState("");
  const [selected, setSelected] = useState(null);
  const [zoom, setZoom] = useState(1);
  const canvas = useRef(null);
  const drag = useRef(null);
  // Point du plan à garder au centre de l'écran après un zoom (proportions 0..1), ou recentrage.
  const anchor = useRef({ x: 0.5, y: 0 });

  /** Change le zoom en gardant au centre ce que l'on regarde. */
  const zoomTo = useCallback((next) => {
    const box = canvas.current;
    if (box && box.scrollWidth > 0) {
      anchor.current = {
        x: (box.scrollLeft + box.clientWidth / 2) / box.scrollWidth,
        y: (box.scrollTop + box.clientHeight / 2) / box.scrollHeight,
        centred: true,
      };
    }
    setZoom((z) => clamp(typeof next === "function" ? next(z) : next));
  }, []);

  useEffect(() => {
    getTopology()
      .then(setGraph)
      .catch(() => setError("Impossible de charger la topologie."));
  }, []);

  const sites = useMemo(
    () => [...new Set(graph.nodes.map((n) => n.siteName))].sort((a, b) => a.localeCompare(b, "fr")),
    [graph.nodes],
  );

  // Un site : ses équipements et ceux dont ils dépendent directement, pour garder l'amont visible.
  const shown = useMemo(() => {
    if (!site) return graph;
    const ids = new Set(graph.nodes.filter((n) => n.siteName === site).map((n) => n.id));
    for (const l of graph.links) if (ids.has(l.equipmentId)) ids.add(l.upstreamId);
    return {
      nodes: graph.nodes.filter((n) => ids.has(n.id)),
      links: graph.links.filter((l) => ids.has(l.equipmentId) && ids.has(l.upstreamId)),
    };
  }, [graph, site]);

  // À l'ouverture et à chaque changement de site : le haut du plan, centré en largeur.
  const placed = useRef(null);
  useLayoutEffect(() => {
    const box = canvas.current;
    if (!box) return;
    if (placed.current !== shown) {
      placed.current = shown;
      anchor.current = { x: 0.5, y: 0 };
    }
    const { x, y, centred } = anchor.current;
    box.scrollLeft = x * box.scrollWidth - box.clientWidth / 2;
    box.scrollTop = centred ? y * box.scrollHeight - box.clientHeight / 2 : 0;
  }, [zoom, shown]);

  const impacted = useMemo(() => (selected ? downstream(selected, shown.links) : new Set()), [selected, shown.links]);
  const selectedNode = shown.nodes.find((n) => n.id === selected);

  const fit = useCallback(() => {
    const box = canvas.current;
    if (!box || shown.nodes.length === 0) return;
    const { width, height } = layoutTopology(shown.nodes, shown.links);
    zoomTo(Math.min(box.clientWidth / width, box.clientHeight / height));
  }, [shown, zoomTo]);

  // Ctrl + molette zoome ; la molette seule fait défiler comme d'habitude.
  useEffect(() => {
    const box = canvas.current;
    if (!box) return undefined;
    const onWheel = (event) => {
      if (!event.ctrlKey) return;
      event.preventDefault();
      zoomTo((z) => (event.deltaY < 0 ? z * 1.1 : z / 1.1));
    };
    box.addEventListener("wheel", onWheel, { passive: false });
    return () => box.removeEventListener("wheel", onWheel);
  }, [zoomTo]);

  function startDrag(event) {
    if (event.button !== 0 || event.target.closest(".topo-node")) return;
    const box = canvas.current;
    drag.current = { x: event.clientX, y: event.clientY, left: box.scrollLeft, top: box.scrollTop };
    box.classList.add("topo-plan-dragging");
  }

  function moveDrag(event) {
    if (!drag.current) return;
    const box = canvas.current;
    box.scrollLeft = drag.current.left - (event.clientX - drag.current.x);
    box.scrollTop = drag.current.top - (event.clientY - drag.current.y);
  }

  function endDrag() {
    drag.current = null;
    canvas.current?.classList.remove("topo-plan-dragging");
  }

  return (
    <main className="app-shell page topo-plan">
      <div className="topo-plan-bar">
        <Link to="/topologie" className="btn btn-secondary btn-sm">
          <ArrowLeft size={14} aria-hidden="true" />
          Topologie
        </Link>
        <h1 className="topo-plan-title">Plan de la topologie</h1>
        <label className="toolbar-field">
          Site
          <select
            value={site}
            onChange={(e) => {
              setSite(e.target.value);
              setSelected(null);
            }}
          >
            <option value="">Tous les sites</option>
            {sites.map((s) => (
              <option key={s} value={s}>
                {s}
              </option>
            ))}
          </select>
        </label>
        <div className="topo-plan-zoom" role="group" aria-label="Zoom">
          <button type="button" className="btn btn-secondary btn-sm" onClick={() => zoomTo((z) => z / ZOOM_STEP)} aria-label="Dézoomer">
            <Minus size={14} aria-hidden="true" />
          </button>
          <button type="button" className="btn btn-secondary btn-sm" onClick={() => zoomTo(1)} title="Taille réelle">
            {Math.round(zoom * 100)} %
          </button>
          <button type="button" className="btn btn-secondary btn-sm" onClick={() => zoomTo((z) => z * ZOOM_STEP)} aria-label="Zoomer">
            <Plus size={14} aria-hidden="true" />
          </button>
          <button type="button" className="btn btn-secondary btn-sm" onClick={fit}>
            <Maximize size={14} aria-hidden="true" />
            Tout afficher
          </button>
        </div>
      </div>

      {error && (
        <p role="alert" className="notice notice-bad">
          {error}
        </p>
      )}
      {selectedNode && (
        <p className="notice notice-warn" role="status">
          Si <strong>{selectedNode.name}</strong> tombe, {impacted.size} équipement(s) deviennent injoignables
          {impacted.size > 0 ? " (surlignés)." : "."}
        </p>
      )}

      <div
        ref={canvas}
        className="topo-canvas topo-plan-canvas"
        onMouseDown={startDrag}
        onMouseMove={moveDrag}
        onMouseUp={endDrag}
        onMouseLeave={endDrag}
      >
        {shown.nodes.length === 0 ? (
          <p className="text-slate-400 p-4">Aucun équipement.</p>
        ) : (
          <TopologyGraph
            nodes={shown.nodes}
            links={shown.links}
            selected={selected}
            impacted={impacted}
            onSelect={setSelected}
            zoom={zoom}
          />
        )}
      </div>
      <p className="text-sm text-slate-400 mt-2">
        Faites glisser pour vous déplacer, Ctrl + molette pour zoomer, cliquez un équipement pour voir l'impact de sa panne.
      </p>
    </main>
  );
}

export default TopologyPlanPage;
