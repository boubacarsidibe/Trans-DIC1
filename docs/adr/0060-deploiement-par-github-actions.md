# ADR-0060 — Déploiement de l'agent lancé depuis la plateforme par GitHub Actions

- Statut : accepté
- Date : 2026-12-01
- Précise : [ADR 0054](0054-inscription-automatique-des-agents.md), [ADR 0050](0050-actions-correctives.md)

## Contexte

Le déploiement de l'agent par Ansible (`deploy/ansible`) se lance hors de la plateforme, par l'équipe
de déploiement. L'administrateur crée le jeton d'inscription dans la plateforme, puis doit changer
d'outil pour déployer et suivre l'avancement. Le dépôt est sur GitHub et l'exemple de pipeline
(`deploy/ci/github-actions.example.yml`) existe déjà.

Contrainte posée par l'ADR 0050 : la plateforme ne devient pas un outil d'exécution de commandes sur
tout le parc. Installer l'agent exige des accès administrateur (SSH, WinRM) sur des centaines de
serveurs ; les confier à la plateforme ferait de sa compromission celle du parc.

## Options

| Option | Pour | Contre |
|---|---|---|
| A. Commandes et inventaire modèle affichés, l'équipe exécute | aucun secret, rien à configurer | l'administrateur change d'outil et ne voit pas l'avancement |
| B. La plateforme déclenche un workflow GitHub Actions et en lit les exécutions | un clic, avancement visible, les accès restent dans GitHub, la validation humaine de la production reste | un jeton GitHub à garder côté serveur ; dépend de GitHub |
| C. Le backend lance Ansible lui-même | tout dans l'interface | il détient les clés SSH et les mots de passe WinRM du parc ; Ansible ne tourne pas sous Windows ; contredit l'ADR 0050 |

## Décision

Option B, en gardant A dans la même page (commandes et inventaire modèle).

- Un workflow `.github/workflows/deployer-agent.yml`, déclenché à la main (`workflow_dispatch`), avec la
  vague (simulation, canari, production) et une version facultative. Il construit et teste l'agent,
  puis lance le playbook. La production passe par l'environnement protégé `production` : un relecteur
  la valide dans GitHub, le bouton de la plateforme ne la contourne pas.
- Backend, module `deployment` : `GET /api/v1/deploiement/agent` (état et dix dernières exécutions) et
  `POST /api/v1/deploiement/agent/vagues` (lancement, 202), réservés aux administrateurs. Le lancement
  est tracé (`AGENT_DEPLOY_REQUESTED`). Le client GitHub est derrière un port (`WorkflowGateway`),
  vérifié contre un faux GitHub local.
- Jeton : à granularité fine, limité au dépôt et au droit « Actions : écriture », référence de secret
  `env:` résolue à chaque appel, jamais en base, jamais dans une réponse, un journal ou une erreur
  (celle-ci ne cite que le code HTTP). Sans dépôt ni jeton, la fonction est désactivée et l'écran le dit.
- Interface : dans le bloc « Déployer avec Ansible » de **Inscription des agents**, trois boutons
  (confirmation avant la production), les dernières exécutions avec un lien vers GitHub.

## Conséquences

- Un jeton GitHub vit sur le serveur de la plateforme. S'il fuit, on peut lancer ce seul workflow, qui
  n'agit que sur les machines de l'inventaire et attend un relecteur pour la production. Il doit
  expirer et se renouveler.
- GitHub devient une dépendance du lancement (pas de la supervision) : s'il ne répond pas, l'écran le
  dit et les commandes manuelles restent disponibles.
- À faire une fois dans GitHub : secrets, environnements, jeton (voir `docs/devops/deploiement-a-grande-echelle.md`).
- Établi par `HttpGitHubActionsTests` (faux GitHub local) et `AgentDeploymentApiTests`. Le workflow lui-même
  n'a pas tourné dans GitHub.

## Limites et prérequis (mise à jour du 2026-12-01)

La décision a été prise sans tenir compte des points ci-dessous. Elle reste valable, mais le workflow ne
peut pas tourner en l'état. Le texte d'origine est conservé tel qu'il a été décidé.

- **GitHub Actions est bloqué.** Les workflows de CI ont été supprimés le 2026-10-31 parce que le compte
  GitHub est bloqué pour facturation ; les exécutions échouaient déjà avant l'allocation d'un runner
  (`startup_failure`, [github-configuration.md](../devops/github-configuration.md)). Tant que ce blocage
  dure, le lancement depuis la plateforme n'aboutit pas et le déploiement se fait par les commandes
  manuelles (option A). Le déploiement des agents dépend donc lui aussi du risque R2
  ([risks-and-technical-debt.md](../architecture/risks-and-technical-debt.md)).
- **Runner auto-hébergé obligatoire.** Un runner hébergé par GitHub est sur Internet ; les serveurs de
  l'EPT sont sur un réseau de campus privé, qu'il ne peut pas joindre. Les trois jobs tournent donc sur
  un runner auto-hébergé (`runs-on: [self-hosted, linux, trans-dic1-deploy]`) placé dans le VLAN de
  gestion de l'EPT. Il joint les serveurs en SSH et en WinRM sur le réseau interne et n'ouvre vers
  l'extérieur que des connexions sortantes en HTTPS : GitHub, plus PyPI et Ansible Galaxy tant qu'aucun
  miroir interne ne les remplace. Aucun port entrant. Ce runner n'existe pas encore, et l'accès du VLAN
  de gestion aux serveurs de chaque site n'a pas été vérifié (risque R16).
- **SSH et WinRM ne sont jamais exposés sur Internet.** Les ouvrir pour qu'un runner hébergé les atteigne
  est exclu, même temporairement : ce serait mettre les accès administrateur du parc à portée de tout
  Internet. WinRM reste en HTTPS (5986), avec Kerberos et certificat vérifié.
- **Compte bloqué et runner auto-hébergé : à vérifier.** Il reste à vérifier si un compte bloqué pour
  facturation peut encore lancer des workflows sur un runner auto-hébergé, et si cet usage est facturé
  sur le plan du compte. Ne pas compter sur ce chemin avant de l'avoir constaté.
- **Relecteur de production.** GitHub ne propose les relecteurs obligatoires d'un environnement, pour un
  dépôt privé, qu'avec GitHub Enterprise. Le dépôt est privé et son plan refuse déjà la protection de
  branche : la règle de l'environnement `production` serait ignorée et la vague partirait sur la seule
  confirmation de la plateforme. Avant toute vague de production : héberger le workflow dans une
  organisation qui dispose de cette fonction (celle du CRI, par exemple), ou lancer la production à la
  main. Depuis le 2026-12-01, la plateforme refuse elle-même la vague production (réponse 409) tant que
  `DEPLOYMENT_PRODUCTION_FROM_PLATFORM` n'est pas passé à `true` ; la simulation et le canari restent
  lançables depuis l'écran.
- **Variables de connexion.** L'inventaire des secrets est écrit dans `$RUNNER_TEMP` : les `group_vars`
  du dépôt, dont `windows.yml` (WinRM en HTTPS et Kerberos), ne s'y appliquent pas. `ANSIBLE_INVENTORY`
  doit reprendre ces variables de connexion.
- **Runner.** Compte dédié non administrateur, PowerShell 7 pour construire le paquet Windows, paquets
  Kerberos, cache d'outils accessible en écriture pour `actions/setup-python`. Les tests gardent
  Python 3.8 pour les anciens serveurs (ADR 0012), bien que cette version ne soit plus maintenue ; sa
  disponibilité pour la distribution du runner est à vérifier. La clé et l'inventaire sont effacés à la
  fin de chaque job, y compris en cas d'échec, car la machine du runner reste.
