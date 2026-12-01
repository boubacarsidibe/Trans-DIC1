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
