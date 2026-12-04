import { useEffect, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import {
  createEquipment,
  deleteEquipment,
  listEquipment,
  listSites,
  updateEquipment,
} from "../api/equipment.js";
import { useAuth } from "../auth/AuthContext.jsx";
import { canManageEquipment } from "../auth/permissions.js";
import { useApi } from "../hooks/useApi.js";
import { useLiveUpdates } from "../hooks/useLiveUpdates.js";
import EquipmentForm from "./EquipmentForm.jsx";
import TemplateApplyPanel from "./TemplateApplyPanel.jsx";
import PageHeader from "../ui/PageHeader.jsx";
import Modal from "../ui/Modal.jsx";
import { Activity, LineChart, Pencil, ServerOff, Settings2, Trash2 } from "lucide-react";
import apiClient from "../api/client.js";
import { SeverityBadge, StatusBadge } from "../ui/Badges.jsx";
import { percent } from "../ui/dashboard/hostState.js";
import Pagination from "../ui/Pagination.jsx";
import { EQUIPMENT_STATUS, EQUIPMENT_TYPE, label } from "../ui/labels.js";

const EMPTY_PAGE = { content: [], page: { totalPages: 0 } };
const NO_LIVE = {};

/** État vivant de chaque hôte, indexé par identifiant : les mêmes chiffres que le tableau de bord. */
async function loadLive() {
  try {
    const response = await apiClient.get("/vue-ensemble/tableau");
    const hosts = Array.isArray(response?.data?.hosts) ? response.data.hosts : [];
    return Object.fromEntries(hosts.map((host) => [host.id, host]));
  } catch {
    return NO_LIVE;
  }
}

function EquipmentPage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const canManage = canManageEquipment(role);
  const [page, setPage] = useState(0);
  // Erreur d'une action (formulaire, suppression) ; celle du chargement vient de useApi.
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");
  const [editing, setEditing] = useState(null); // null | "new" | équipement
  const [sites, setSites] = useState([]);
  const [submitting, setSubmitting] = useState(false);
  const [pendingDelete, setPendingDelete] = useState(null);
  const [templating, setTemplating] = useState(null); // équipement du panneau « Appliquer un modèle »

  // Filtres dans l'adresse : un chiffre du tableau de bord ouvre la liste déjà filtrée.
  const [params, setParams] = useSearchParams();
  const status = params.get("statut") ?? "";
  const type = params.get("type") ?? "";
  const [search, setSearch] = useState("");
  const [text, setText] = useState("");
  useEffect(() => {
    const timer = setTimeout(() => {
      setActionError("");
      setText(search.trim());
      setPage(0);
    }, 250);
    return () => clearTimeout(timer);
  }, [search]);

  const {
    data = EMPTY_PAGE,
    error: loadError,
    loading,
    reload,
  } = useApi(() => listEquipment({ page, status, type, q: text }), [page, status, type, text]);
  // Comme avant : toute nouvelle lecture de la liste efface le message d'erreur précédent.
  const error =
    actionError || (loadError && !loading ? "Impossible de charger les équipements." : "");

  // État vivant de chaque ligne : lu une fois, puis à chaque changement d'alerte signalé par le
  // serveur et après une modification de l'inventaire. Changer de page ou de filtre ne le relit pas :
  // la vue d'ensemble couvre déjà tout le parc.
  const { data: live = NO_LIVE, reload: reloadLive } = useApi(loadLive, []);
  useLiveUpdates(reloadLive);

  function changePage(next) {
    setActionError("");
    setPage(next);
  }

  function refresh() {
    setActionError("");
    reload();
    reloadLive();
  }

  function filter(name, value) {
    changePage(0);
    const next = new URLSearchParams(params);
    if (value) next.set(name, value);
    else next.delete(name);
    setParams(next);
  }

  async function openForm(target) {
    setNotice("");
    try {
      setSites(await listSites());
      setEditing(target);
    } catch {
      setActionError("Impossible de charger la liste des sites.");
    }
  }

  async function save(values) {
    setSubmitting(true);
    setNotice("");
    try {
      if (editing === "new") {
        const created = await createEquipment(values);
        if (role === "ADMIN" && created?.id) {
          // Un équipement n'est utile que supervisé : on enchaîne sur le choix du mode.
          navigate(`/equipements/${created.id}/collecte`);
          return;
        }
      } else {
        await updateEquipment(editing.id, values);
      }
      setEditing(null);
      setNotice("Équipement enregistré.");
      refresh();
    } catch {
      setActionError("L'enregistrement a échoué. Vérifiez les champs et vos droits.");
    } finally {
      setSubmitting(false);
    }
  }

  async function confirmDelete() {
    const target = pendingDelete;
    setPendingDelete(null);
    setNotice("");
    try {
      await deleteEquipment(target.id);
      setNotice("Équipement supprimé.");
      const lastOnPage = data.content.length === 1 && page > 0;
      if (lastOnPage) {
        changePage(page - 1);
        reloadLive();
      } else {
        refresh();
      }
    } catch {
      setActionError("La suppression a échoué.");
    }
  }

  const items = data.content;
  // L'API renvoie les métadonnées de pagination dans data.page (format Spring Data en DTO).
  const totalPages = data.page?.totalPages ?? 0;

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader
          title="Équipements"
          description="Inventaire du parc supervisé."
          actions={canManage && !editing && (
          <button
            type="button"
            onClick={() => openForm("new")}
            className="btn btn-primary"
          >
            Ajouter un équipement
          </button>
        )}
        />

        <div className="toolbar">
          <label className="toolbar-field toolbar-grow">
            Rechercher
            <input
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Nom, code ou adresse"
            />
          </label>
          <label className="toolbar-field">
            Statut
            <select value={status} onChange={(event) => filter("statut", event.target.value)}>
              <option value="">Tous</option>
              {Object.entries(EQUIPMENT_STATUS).map(([value, text]) => (
                <option key={value} value={value}>
                  {text}
                </option>
              ))}
            </select>
          </label>
          <label className="toolbar-field">
            Type
            <select value={type} onChange={(event) => filter("type", event.target.value)}>
              <option value="">Tous</option>
              {Object.entries(EQUIPMENT_TYPE).map(([value, text]) => (
                <option key={value} value={value}>
                  {text}
                </option>
              ))}
            </select>
          </label>
        </div>

        {notice && (
          <p role="status" className="notice notice-ok">
            {notice}
          </p>
        )}
        {editing && (
          <Modal
            title={editing === "new" ? "Ajouter un équipement" : `Modifier ${editing.name}`}
            description={
              editing === "new"
                ? "Le mode de collecte (agent, SNMP, sondes) se choisit juste après l'enregistrement."
                : undefined
            }
            error={error}
            size="lg"
            onClose={() => {
              setEditing(null);
              setActionError("");
            }}
          >
            <EquipmentForm
              key={editing === "new" ? "new" : editing.id}
              initial={editing === "new" ? null : editing}
              sites={sites}
              submitting={submitting}
              onSubmit={save}
              onCancel={() => {
                setEditing(null);
                setActionError("");
              }}
            />
          </Modal>
        )}

        {templating && (
          <Modal
            label={`Appliquer un modèle à ${templating.name}`}
            size="lg"
            onClose={() => setTemplating(null)}
          >
            <TemplateApplyPanel
              key={templating.id}
              equipment={templating}
              onClose={() => setTemplating(null)}
            />
          </Modal>
        )}

        {error && !editing && (
          <p role="alert" className="notice notice-bad">
            {error}
          </p>
        )}

        <div className="panel panel-flush overflow-x-auto">
          <table className="data-table">
            <caption className="sr-only">Équipements supervisés</caption>
            <thead>
              <tr>
                <th scope="col">Équipement</th>
                <th scope="col">État</th>
                <th scope="col">Problèmes</th>
                <th scope="col">CPU</th>
                <th scope="col">RAM</th>
                <th scope="col">Disque</th>
                <th scope="col">Type</th>
                <th scope="col">Adresse</th>
                <th scope="col">Site</th>
                <th scope="col">
                  <span className="sr-only">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {loading && items.length === 0 && (
                <tr>
                  <td colSpan={10} className="empty-state">
                    Chargement…
                  </td>
                </tr>
              )}
              {!loading && !error && items.length === 0 && (
                <tr>
                  <td colSpan={10}>
                    <div className="empty-state">
                      <ServerOff size={28} aria-hidden="true" />
                      Aucun équipement.
                    </div>
                  </td>
                </tr>
              )}
              {items.map((e) => (
                <tr key={e.id}>
                  <td>
                    <Link to={`/equipements/${e.id}/historique`} className="cell-strong cell-link">
                      {e.name}
                    </Link>
                    <span className="cell-sub">{e.inventoryCode}</span>
                  </td>
                  <td>
                    <StatusBadge status={e.status} />
                  </td>
                  <td>
                    {live[e.id]?.activeAlerts ? (
                      <Link to={`/alertes?equipement=${e.id}&actives=1`}>
                        <SeverityBadge severity={live[e.id].worstSeverity} /> {live[e.id].activeAlerts}
                      </Link>
                    ) : (
                      "—"
                    )}
                  </td>
                  <td className="cell-num">{percent(live[e.id]?.cpu)}</td>
                  <td className="cell-num">{percent(live[e.id]?.memory)}</td>
                  <td className="cell-num">{percent(live[e.id]?.disk)}</td>
                  <td>{label(EQUIPMENT_TYPE, e.type)}</td>
                  <td className="cell-mono">{e.managementAddress}</td>
                  <td>{e.site}</td>
                  <td>
                    <div className="row-actions">
                      <Link
                        to={`/equipements/${e.id}/historique`}
                        aria-label={`Voir l'historique de ${e.name}`}
                        className="btn btn-secondary btn-sm btn-icon"
                        title="Graphes"
                      >
                        <LineChart size={15} aria-hidden="true" />
                      </Link>
                      <Link
                        to={`/equipements/${e.id}/sondes`}
                        aria-label={`Voir les sondes de ${e.name}`}
                        className="btn btn-secondary btn-sm btn-icon"
                        title="Sondes"
                      >
                        <Activity size={15} aria-hidden="true" />
                      </Link>
                      {canManage && (
                        <>
                          {role === "ADMIN" && (
                            <Link
                              to={`/equipements/${e.id}/collecte`}
                              aria-label={`Configurer la collecte de ${e.name}`}
                              className="btn btn-secondary btn-sm btn-icon"
                              title="Collecte"
                            >
                              <Settings2 size={15} aria-hidden="true" />
                            </Link>
                          )}
                          {role === "ADMIN" && (
                            <button
                              type="button"
                              onClick={() => setTemplating(e)}
                              aria-label={`Appliquer un modèle à ${e.name}`}
                              className="btn btn-secondary btn-sm"
                            >
                              Modèle
                            </button>
                          )}
                          <button
                            type="button"
                            onClick={() => openForm(e)}
                            aria-label={`Modifier ${e.name}`}
                            className="btn btn-secondary btn-sm btn-icon"
                            title="Modifier"
                          >
                            <Pencil size={15} aria-hidden="true" />
                          </button>
                          <button
                            type="button"
                            onClick={() => setPendingDelete(e)}
                            aria-label={`Supprimer ${e.name}`}
                            className="btn btn-danger btn-sm btn-icon"
                            title="Supprimer"
                          >
                            <Trash2 size={15} aria-hidden="true" />
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        <Pagination page={page} totalPages={totalPages} onChange={changePage} />

        {pendingDelete && (
          <div
            role="alertdialog"
            aria-modal="true"
            aria-label="Confirmer la suppression"
            className="modal-backdrop"
          >
            <div className="modal">
              <h2 className="modal-title">Supprimer l'équipement</h2>
              <p className="modal-text">
                Supprimer définitivement « {pendingDelete.name} » ? Son historique de mesures sera perdu.
              </p>
              <div className="modal-actions">
                <button
                  type="button"
                  onClick={confirmDelete}
                  className="btn btn-danger-solid"
                >
                  Confirmer la suppression
                </button>
                <button
                  type="button"
                  onClick={() => setPendingDelete(null)}
                  className="btn btn-secondary"
                >
                  Annuler
                </button>
              </div>
            </div>
          </div>
        )}
      </div>
    </main>
  );
}

export default EquipmentPage;
