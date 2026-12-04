import { useState } from "react";
import { Check, Copy, KeyRound } from "lucide-react";
import { API_BASE_URL } from "../api/config.js";
import {
  AGENT_TYPES,
  APPROVAL_MODES,
  EMPTY_TOKEN,
  MAX_DAYS,
  REQUEST_STATES,
  TOKEN_STATES,
  ansibleCommands,
  ansibleInventory,
  approveRequests,
  createEnrollmentToken,
  installCommands,
  listEnrollmentRequests,
  listEnrollmentTokens,
  rejectRequests,
  revokeEnrollmentToken,
  toEnrollmentPayload,
  validateEnrollmentToken,
} from "../api/enrollment.js";
import { WAVES, getDeploymentStatus, launchWave, runFailed, runState } from "../api/deployment.js";
import { listSites } from "../api/equipment.js";
import { useApi } from "../hooks/useApi.js";
import PageHeader from "../ui/PageHeader.jsx";
import ShortList from "../ui/ShortList.jsx";

const formatDate = (value) => (value ? new Date(value).toLocaleString("fr-FR") : "—");
const serverUrl = () => API_BASE_URL.replace(/\/api\/v1\/?$/, "");
const NO_SITES = [];
const NOT_CONFIGURED = { configured: false, runs: [] };

async function loadEnrollment() {
  const [tokens, requests] = await Promise.all([listEnrollmentTokens(), listEnrollmentRequests()]);
  return { tokens, requests };
}

function CopyButton({ text, label }) {
  const [done, setDone] = useState(false);
  async function copy() {
    try {
      await navigator.clipboard?.writeText(text);
      setDone(true);
      setTimeout(() => setDone(false), 1500);
    } catch {
      setDone(false);
    }
  }
  return (
    <button type="button" onClick={copy} className="btn btn-secondary btn-sm" aria-label={label}>
      {done ? <Check size={14} aria-hidden="true" /> : <Copy size={14} aria-hidden="true" />}
      {done ? "Copié" : "Copier"}
    </button>
  );
}

function downloadInventory() {
  try {
    const url = URL.createObjectURL(new Blob([ansibleInventory()], { type: "text/yaml" }));
    const link = document.createElement("a");
    link.href = url;
    link.download = "inventaire.yml";
    link.click();
    URL.revokeObjectURL(url);
  } catch {
    // Sans téléchargement possible, le modèle reste lisible dans le dépôt (deploy/ansible).
  }
}

/**
 * Inscription automatique des agents (ADR 0054) : un jeton partagé par une vague de déploiement,
 * et la file des machines qui attendent une approbation. Ce menu n'est qu'un confort : chaque appel
 * est réservé aux administrateurs côté serveur.
 */
function AgentEnrollmentPage() {
  const [values, setValues] = useState(EMPTY_TOKEN);
  const [errors, setErrors] = useState({});
  const [created, setCreated] = useState(null);
  const [checked, setSelected] = useState([]);
  const [confirmRevoke, setConfirmRevoke] = useState(null);
  // Erreur d'une action ; celle du chargement vient de useApi.
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");
  const [saving, setSaving] = useState(false);
  const [launching, setLaunching] = useState("");
  const [confirmProduction, setConfirmProduction] = useState(false);
  const [deployNotice, setDeployNotice] = useState("");
  const [deployError, setDeployError] = useState("");

  const { data: enrollment, error: loadError, reload } = useApi(loadEnrollment, []);
  const tokens = enrollment?.tokens ?? null;
  const requests = enrollment?.requests ?? null;
  const error =
    actionError ||
    (loadError ? "Impossible de charger les jetons et les demandes d'inscription." : "");
  // Une demande qui a disparu de la file ne reste pas sélectionnée.
  const selected = requests ? checked.filter((id) => requests.some((r) => r.id === id)) : checked;

  const { data: sites = NO_SITES } = useApi(() => listSites().catch(() => NO_SITES), []);

  const { data: deployment = null, reload: reloadDeployment } = useApi(
    () => getDeploymentStatus().catch(() => NOT_CONFIGURED),
    [],
  );

  async function launch(wave) {
    setLaunching(wave);
    setDeployNotice("");
    setDeployError("");
    setConfirmProduction(false);
    try {
      await launchWave(wave);
      setDeployNotice(WAVES[wave].done);
      reloadDeployment();
    } catch (failure) {
      setDeployError(failure?.response?.data?.error ?? "Le lancement du déploiement a échoué.");
    } finally {
      setLaunching("");
    }
  }

  function change(field) {
    return (event) => setValues({ ...values, [field]: event.target.value });
  }

  async function submit(event) {
    event.preventDefault();
    const found = validateEnrollmentToken(values);
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    setSaving(true);
    setActionError("");
    setNotice("");
    try {
      setCreated(await createEnrollmentToken(toEnrollmentPayload(values)));
      setValues(EMPTY_TOKEN);
      reload();
    } catch (failure) {
      setActionError(failure?.response?.data?.error ?? "La création du jeton d'inscription a échoué.");
    } finally {
      setSaving(false);
    }
  }

  async function revoke(token) {
    setActionError("");
    setNotice("");
    try {
      await revokeEnrollmentToken(token.id);
      setConfirmRevoke(null);
      setNotice(
        `Jeton « ${token.nom} » révoqué : plus aucune machine ne peut s'inscrire avec lui. Les agents déjà inscrits gardent leur jeton.`,
      );
      reload();
    } catch {
      setActionError("La révocation a échoué.");
    }
  }

  async function decide(action) {
    if (selected.length === 0) return;
    setActionError("");
    setNotice("");
    try {
      const result =
        action === "approve" ? await approveRequests(selected) : await rejectRequests(selected);
      const verb = action === "approve" ? "approuvée(s)" : "refusée(s)";
      const skipped = result.ignorees?.length
        ? ` Ignorées : ${result.ignorees.join(" ; ")}.`
        : "";
      setNotice(`${result.traitees} demande(s) ${verb}.${skipped}`);
      setSelected([]);
      reload();
    } catch {
      setActionError("La décision n'a pas pu être enregistrée.");
    }
  }

  const pending = (requests ?? []).filter((r) => r.statut === "PENDING");
  const allSelected = pending.length > 0 && pending.every((r) => selected.includes(r.id));

  function toggle(id) {
    setSelected((current) =>
      current.includes(id) ? current.filter((value) => value !== id) : [...current, id],
    );
  }

  function toggleAll() {
    setSelected(allSelected ? [] : pending.map((r) => r.id));
  }

  const commands = installCommands(serverUrl());
  const ansible = ansibleCommands(serverUrl());
  const ansibleScript = [
    "cd deploy/ansible",
    ansible.token,
    ansible.simulation,
    ansible.canari,
    ansible.production,
  ].join("\n");

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader
          title="Inscription des agents"
          description="Un jeton par vague ; chaque agent inscrit reçoit ensuite le sien."
        />

        {error && (
          <p role="alert" className="notice notice-bad">
            {error}
          </p>
        )}
        {notice && (
          <p role="status" className="notice">
            {notice}
          </p>
        )}

        {created && (
          <section aria-labelledby="nouveau-jeton" className="panel mt-5 token-secret">
            <div className="panel-head">
              <h2 id="nouveau-jeton">
                <KeyRound size={18} aria-hidden="true" /> Jeton d'inscription « {created.nom} »
              </h2>
            </div>
            <p>
              Copiez-le maintenant dans le coffre de votre pipeline de déploiement : il ne sera plus
              affiché. Il ne permet que l'inscription, jamais l'envoi de mesures.
            </p>
            <p className="token-value">
              <code>{created.jeton}</code>
            </p>
            <div className="flex flex-wrap gap-3">
              <CopyButton text={created.jeton} label="Copier le jeton d'inscription" />
              <button type="button" className="btn btn-sm" onClick={() => setCreated(null)}>
                J'ai copié le jeton
              </button>
            </div>
            <p className="mt-3 text-sm">Installation sur une machine (jeton déposé dans un fichier) :</p>
            <ul className="mt-2 grid gap-2 text-sm">
              <li>
                Linux : <code>{commands.linux}</code>{" "}
                <CopyButton text={commands.linux} label="Copier la commande Linux" />
              </li>
              <li>
                Windows : <code>{commands.windows}</code>{" "}
                <CopyButton text={commands.windows} label="Copier la commande Windows" />
              </li>
            </ul>
          </section>
        )}

        <section aria-labelledby="creer-jeton" className="panel mt-5">
          <div className="panel-head">
            <h2 id="creer-jeton">Créer un jeton d'inscription</h2>
          </div>
          <form onSubmit={submit} noValidate className="mt-3 grid gap-4 md:grid-cols-3">
            <label className="block text-sm" htmlFor="enroll-name">
              Nom
              <input
                id="enroll-name"
                value={values.nom}
                onChange={change("nom")}
                placeholder="Vague 1 : serveurs du bâtiment A"
                maxLength={120}
                className="field mt-2"
                aria-invalid={Boolean(errors.nom)}
              />
              {errors.nom && <span className="block text-red-300">{errors.nom}</span>}
            </label>
            <label className="block text-sm" htmlFor="enroll-site">
              Site des machines inscrites
              <select
                id="enroll-site"
                value={values.siteId}
                onChange={change("siteId")}
                className="field mt-2"
                aria-invalid={Boolean(errors.siteId)}
              >
                <option value="">Choisir un site</option>
                {sites.map((site) => (
                  <option key={site.id} value={site.id}>
                    {site.name}
                  </option>
                ))}
              </select>
              {errors.siteId && <span className="block text-red-300">{errors.siteId}</span>}
            </label>
            <label className="block text-sm" htmlFor="enroll-type">
              Type d'équipement créé
              <select
                id="enroll-type"
                value={values.typeEquipement}
                onChange={change("typeEquipement")}
                className="field mt-2"
              >
                {AGENT_TYPES.map((type) => (
                  <option key={type.value} value={type.value}>
                    {type.label}
                  </option>
                ))}
              </select>
            </label>
            <label className="block text-sm" htmlFor="enroll-days">
              Validité (jours)
              <input
                id="enroll-days"
                value={values.days}
                onChange={change("days")}
                inputMode="numeric"
                className="field mt-2"
                aria-invalid={Boolean(errors.days)}
              />
              {errors.days && <span className="block text-red-300">{errors.days}</span>}
              <span className="block text-slate-400">{MAX_DAYS} jours au plus.</span>
            </label>
            <label className="block text-sm" htmlFor="enroll-uses">
              Nombre maximal de machines
              <input
                id="enroll-uses"
                value={values.utilisationsMax}
                onChange={change("utilisationsMax")}
                inputMode="numeric"
                className="field mt-2"
                aria-invalid={Boolean(errors.utilisationsMax)}
              />
              {errors.utilisationsMax && (
                <span className="block text-red-300">{errors.utilisationsMax}</span>
              )}
            </label>
            <label className="block text-sm" htmlFor="enroll-mode">
              Mode
              <select
                id="enroll-mode"
                value={values.mode}
                onChange={change("mode")}
                className="field mt-2"
              >
                {APPROVAL_MODES.map((mode) => (
                  <option key={mode.value} value={mode.value}>
                    {mode.label}
                  </option>
                ))}
              </select>
            </label>
            <label className="block text-sm md:col-span-2" htmlFor="enroll-ranges">
              Plages d'adresses autorisées (facultatif, une par ligne)
              <textarea
                id="enroll-ranges"
                value={values.plages}
                onChange={change("plages")}
                rows={2}
                placeholder="192.0.2.0/24"
                className="field mt-2"
                aria-invalid={Boolean(errors.plages)}
              />
              {errors.plages && <span className="block text-red-300">{errors.plages}</span>}
              <span className="block text-slate-400">Vide : toute adresse est acceptée.</span>
            </label>
            <div className="flex items-end">
              <button disabled={saving} className="btn btn-primary">
                Créer le jeton
              </button>
            </div>
          </form>
        </section>

        <section aria-labelledby="jetons-inscription" className="panel mt-5">
          <div className="panel-head">
            <h2 id="jetons-inscription">Jetons d'inscription</h2>
          </div>
          {tokens === null ? (
            <p className="dash-empty">Chargement…</p>
          ) : tokens.length === 0 ? (
            <p className="dash-empty">Aucun jeton d'inscription pour l'instant.</p>
          ) : (
            <table className="data-table mt-3">
              <thead>
                <tr>
                  <th>Nom</th>
                  <th>Site</th>
                  <th>Mode</th>
                  <th>Expire le</th>
                  <th>Utilisations</th>
                  <th>État</th>
                  <th aria-label="Actions" />
                </tr>
              </thead>
              <tbody>
                {tokens.map((token) => {
                  const state = TOKEN_STATES[token.etat] ?? { label: token.etat, tone: "off" };
                  return (
                    <tr key={token.id}>
                      <td className="cell-strong">{token.nom}</td>
                      <td>{token.siteNom}</td>
                      <td>{token.mode === "AUTO" ? "Automatique" : "Sur approbation"}</td>
                      <td>{formatDate(token.expireLe)}</td>
                      <td>
                        {token.utilisations} / {token.utilisationsMax}
                      </td>
                      <td>
                        <span className={`token-state token-${state.tone}`}>{state.label}</span>
                      </td>
                      <td>
                        {token.etat !== "REVOQUE" && confirmRevoke !== token.id && (
                          <button
                            type="button"
                            className="btn btn-sm btn-danger"
                            onClick={() => setConfirmRevoke(token.id)}
                          >
                            Révoquer
                          </button>
                        )}
                        {confirmRevoke === token.id && (
                          <span className="flex flex-wrap gap-2">
                            <button
                              type="button"
                              className="btn btn-sm btn-danger"
                              onClick={() => revoke(token)}
                            >
                              Confirmer la révocation de « {token.nom} »
                            </button>
                            <button
                              type="button"
                              className="btn btn-sm btn-secondary"
                              onClick={() => setConfirmRevoke(null)}
                            >
                              Annuler
                            </button>
                          </span>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </section>

        <section aria-labelledby="deployer-ansible" className="panel mt-5">
          <div className="panel-head">
            <h2 id="deployer-ansible">Déployer avec Ansible</h2>
          </div>
          <p className="text-sm">
            Pour installer l'agent sur beaucoup de machines, l'équipe de déploiement lance le playbook
            du dépôt (<code>deploy/ansible</code>) depuis une machine Linux de contrôle : la plateforme
            ne détient aucun accès aux serveurs. Elle fournit ici le jeton, les commandes et
            l'inventaire modèle ; les machines apparaissent ensuite dans le site du jeton.
          </p>
          <ol className="mt-3 grid gap-1 text-sm">
            <li>1. Créez le jeton ci-dessus et mettez-le dans la variable masquée du pipeline.</li>
            <li>2. Téléchargez l'inventaire modèle, puis remplacez ses adresses par celles de vos machines.</li>
            <li>3. Lancez la simulation, le groupe de test, puis la production.</li>
          </ol>
          <pre className="mt-3 overflow-x-auto text-xs">
            <code>{ansibleScript}</code>
          </pre>
          <p className="mt-2 text-sm">
            Avec un jeton en mode « sur approbation », ajoutez <code>{ansible.approval}</code> aux
            commandes, puis approuvez les machines dans « Demandes en attente » ci-dessous.
          </p>
          <div className="mt-3 flex flex-wrap gap-3">
            <CopyButton text={ansibleScript} label="Copier les commandes Ansible" />
            <button type="button" className="btn btn-secondary btn-sm" onClick={downloadInventory}>
              Télécharger l'inventaire modèle
            </button>
          </div>

          <h3 className="mt-5 text-base font-semibold">Lancer depuis la plateforme (GitHub Actions)</h3>
          {deployment && !deployment.configured && (
            <p className="mt-2 text-sm">
              Le lien avec GitHub n'est pas configuré : renseignez le dépôt et le jeton du serveur
              (variables <code>DEPLOYMENT_GITHUB_REPOSITORY</code> et{" "}
              <code>DEPLOYMENT_GITHUB_TOKEN</code>, voir l'ADR 0060). En attendant, lancez les
              commandes ci-dessus.
            </p>
          )}
          {deployment?.configured && (
            <>
              <p className="mt-2 text-sm">
                Le workflow <code>{deployment.workflow}</code> du dépôt <code>{deployment.repository}</code>{" "}
                exécute Ansible avec les secrets de GitHub : la plateforme ne fait que le lancer. La
                production attend la validation d'un relecteur dans GitHub.
              </p>
              {deployNotice && (
                <p role="status" className="notice notice-ok mt-3">
                  {deployNotice}
                </p>
              )}
              {deployError && (
                <p role="alert" className="notice notice-bad mt-3">
                  {deployError}
                </p>
              )}
              <div className="mt-3 flex flex-wrap gap-3">
                <button type="button" className="btn btn-secondary btn-sm" disabled={Boolean(launching)} onClick={() => launch("SIMULATION")}>
                  {WAVES.SIMULATION.label}
                </button>
                <button type="button" className="btn btn-secondary btn-sm" disabled={Boolean(launching)} onClick={() => launch("CANARI")}>
                  {WAVES.CANARI.label}
                </button>
                <button type="button" className="btn btn-primary btn-sm" disabled={Boolean(launching)} onClick={() => setConfirmProduction(true)}>
                  {WAVES.PRODUCTION.label}
                </button>
              </div>
              {confirmProduction && (
                <div role="alertdialog" aria-label="Confirmer le lancement en production" className="notice notice-bad mt-3">
                  <p>
                    La production déploie l'agent sur tout le parc, par vagues. Lancez d'abord le groupe de
                    test et vérifiez qu'il a réussi.
                  </p>
                  <div className="mt-2 flex gap-3">
                    <button type="button" className="btn btn-primary btn-sm" onClick={() => launch("PRODUCTION")}>
                      Confirmer le lancement en production
                    </button>
                    <button type="button" className="btn btn-secondary btn-sm" onClick={() => setConfirmProduction(false)}>
                      Annuler
                    </button>
                  </div>
                </div>
              )}
              {deployment.error && <p className="mt-3 text-sm">{deployment.error}</p>}
              {deployment.runs.length > 0 && (
                <ul className="mt-3 grid gap-2 text-sm" aria-label="Dernières exécutions">
                  {deployment.runs.map((run) => (
                    <li key={run.id} className="flex flex-wrap items-center gap-3">
                      <span>{run.title}</span>
                      <span className={runFailed(run) ? "badge badge-bad" : "badge badge-muted"}>{runState(run)}</span>
                      <span>{formatDate(run.createdAt)}</span>
                      <a href={run.url} target="_blank" rel="noreferrer noopener">
                        Voir sur GitHub
                      </a>
                    </li>
                  ))}
                </ul>
              )}
            </>
          )}
        </section>

        <section aria-labelledby="demandes" className="panel mt-5">
          <div className="panel-head">
            <h2 id="demandes">Demandes en attente</h2>
          </div>
          <p className="mt-2 text-sm text-slate-400">
            Machines inscrites avec un jeton en mode « sur approbation ». Approuver crée
            l'équipement ; l'agent reçoit son jeton à sa prochaine demande.
          </p>
          {requests === null ? (
            <p className="dash-empty">Chargement…</p>
          ) : requests.length === 0 ? (
            <p className="dash-empty">Aucune demande en attente.</p>
          ) : (
            <>
              <div className="mt-3 flex flex-wrap gap-3">
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={selected.length === 0}
                  onClick={() => decide("approve")}
                >
                  Approuver la sélection ({selected.length})
                </button>
                <button
                  type="button"
                  className="btn btn-danger btn-sm"
                  disabled={selected.length === 0}
                  onClick={() => decide("reject")}
                >
                  Refuser la sélection ({selected.length})
                </button>
              </div>
              <table className="data-table mt-3">
                <thead>
                  <tr>
                    <th>
                      <input
                        type="checkbox"
                        aria-label="Sélectionner toutes les demandes en attente"
                        checked={allSelected}
                        onChange={toggleAll}
                        disabled={pending.length === 0}
                      />
                    </th>
                    <th>Machine</th>
                    <th>Adresses</th>
                    <th>Système</th>
                    <th>Site</th>
                    <th>Jeton</th>
                    <th>Demandée le</th>
                    <th>État</th>
                  </tr>
                </thead>
                <tbody>
                  {requests.map((request) => (
                    <tr key={request.id}>
                      <td>
                        {request.statut === "PENDING" && (
                          <input
                            type="checkbox"
                            aria-label={`Sélectionner ${request.nomHote}`}
                            checked={selected.includes(request.id)}
                            onChange={() => toggle(request.id)}
                          />
                        )}
                      </td>
                      <td className="cell-strong">
                        {request.nomHote}
                        <span className="block text-xs text-slate-400">
                          identifiant {request.machine}…
                        </span>
                      </td>
                      <td>
                        <ShortList title="Adresses déclarées par l'agent" items={request.adresses} />
                        {request.adresseSource && (
                          <span className="block text-xs text-slate-400">
                            vue depuis {request.adresseSource}
                          </span>
                        )}
                      </td>
                      <td>
                        {request.systeme} {request.versionSysteme ?? ""}
                      </td>
                      <td>{request.siteNom}</td>
                      <td>{request.jetonNom ?? "—"}</td>
                      <td>{formatDate(request.demandeeLe)}</td>
                      <td>{REQUEST_STATES[request.statut] ?? request.statut}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </section>
      </div>
    </main>
  );
}

export default AgentEnrollmentPage;
