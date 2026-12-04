import { useMemo } from "react";
import { LLDP_NOT_SEEN, levels } from "../api/topology.js";
import { EQUIPMENT_STATUS, EQUIPMENT_TYPE, label } from "./labels.js";

const NODE_W = 168;
const NODE_H = 50;
const GAP_X = 22;
const GAP_Y = 64;
const STATUS_COLORS = { UP: "#1f8a5b", DEGRADED: "#c27b00", MAINTENANCE: "#1160a8", DOWN: "#c4302b", UNKNOWN: "#8a8f97" };
const short = (text, max = 22) => (text.length > max ? `${text.slice(0, max - 1)}…` : text);

/** Place les équipements en niveaux : l'amont en haut, l'aval en dessous. */
export function layoutTopology(nodes, links) {
  const depth = levels(nodes, links);
  const rows = [];
  for (const node of nodes) {
    const d = depth.get(node.id) ?? 0;
    (rows[d] ??= []).push(node);
  }
  rows.forEach((row) => row?.sort((a, b) => a.siteName.localeCompare(b.siteName) || a.name.localeCompare(b.name)));
  const widest = Math.max(1, ...rows.map((row) => row?.length ?? 0));
  const width = widest * (NODE_W + GAP_X) + GAP_X;
  const positions = new Map();
  rows.forEach((row, d) => {
    if (!row) return;
    const offset = (width - row.length * (NODE_W + GAP_X) + GAP_X) / 2;
    row.forEach((node, i) => positions.set(node.id, { x: offset + i * (NODE_W + GAP_X), y: GAP_X + d * (NODE_H + GAP_Y) }));
  });
  return { positions, width, height: rows.length * (NODE_H + GAP_Y) + GAP_X };
}

/**
 * Graphe des dépendances. Décoratif pour un lecteur d'écran (la page garde un tableau).
 * Sans `zoom`, le plan se réduit pour tenir dans la largeur ; avec un `zoom`, il garde
 * cette échelle et le conteneur défile.
 */
function TopologyGraph({ nodes, links, selected, impacted, onSelect, zoom }) {
  const layout = useMemo(() => layoutTopology(nodes, links), [nodes, links]);
  const size =
    zoom == null
      ? { width: "100%", style: { maxWidth: layout.width, height: "auto", display: "block" } }
      : { width: layout.width * zoom, height: layout.height * zoom, style: { display: "block" } };

  return (
    <svg viewBox={`0 0 ${layout.width} ${layout.height}`} {...size} role="presentation" aria-hidden="true">
      {links.map((link) => {
        const from = layout.positions.get(link.equipmentId);
        const to = layout.positions.get(link.upstreamId);
        if (!from || !to) return null;
        const hot = selected && (link.upstreamId === selected || impacted.has(link.upstreamId)) && impacted.has(link.equipmentId);
        const unseen = link.lldp === LLDP_NOT_SEEN;
        return (
          <path
            key={link.id}
            d={`M${from.x + NODE_W / 2} ${from.y} C${from.x + NODE_W / 2} ${from.y - GAP_Y / 2}, ${to.x + NODE_W / 2} ${to.y + NODE_H + GAP_Y / 2}, ${to.x + NODE_W / 2} ${to.y + NODE_H}`}
            className={hot ? "topo-link topo-link-hot" : unseen ? "topo-link topo-link-unseen" : "topo-link"}
          />
        );
      })}
      {nodes.map((node) => {
        const p = layout.positions.get(node.id);
        if (!p) return null;
        const isSelected = node.id === selected;
        const isImpacted = impacted.has(node.id);
        const dim = selected && !isSelected && !isImpacted;
        return (
          <g
            key={node.id}
            transform={`translate(${p.x} ${p.y})`}
            className={`topo-node${isSelected ? " topo-selected" : ""}${isImpacted ? " topo-impacted" : ""}${dim ? " topo-dim" : ""}`}
            onClick={() => onSelect(isSelected ? null : node.id)}
          >
            <rect width={NODE_W} height={NODE_H} rx="4" />
            <rect width="5" height={NODE_H} rx="2" fill={STATUS_COLORS[node.status] ?? "#8a8f97"} />
            <text x="14" y="20" className="topo-name">
              {short(node.name)}
            </text>
            <text x="14" y="38" className="topo-meta">
              {label(EQUIPMENT_STATUS, node.status)} · {short(label(EQUIPMENT_TYPE, node.type), 14)}
            </text>
            {/* Infobulle en dernier : le style vise le premier rectangle du nœud. */}
            <title>{`${node.name} — ${node.siteName}`}</title>
          </g>
        );
      })}
    </svg>
  );
}

export default TopologyGraph;
