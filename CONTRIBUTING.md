# Contribuer à Trans-DIC1

Merci de contribuer à la plateforme de monitoring EPT. Les changements doivent rester reproductibles, testables et exempts d'informations sensibles.

## Installation du dépôt

1. Clonez le dépôt puis placez-vous à sa racine.
2. Copiez `.env.example` vers `.env` sans modifier le modèle versionné avec des secrets.
3. Installez les runtimes documentés par le composant concerné.
4. Exécutez `pwsh ./scripts/verify-repository.ps1`.
5. Avant chaque Pull Request, lancez `.\scripts\verify-all.ps1` : il enchaîne tous les contrôles ci-dessous (voir [verification-locale.md](docs/devops/verification-locale.md)).

## Branches

- `main` : versions stables et production.
- `develop` : intégration de la prochaine version.
- Branches temporaires : `feature/*`, `fix/*`, `hotfix/*`, `refactor/*`, `docs/*`, `test/*`, `chore/*`, `ci/*`.

Créez les branches de travail depuis `develop`, sauf les correctifs urgents de production qui partent de `main`.

## Commits

Utilisez Conventional Commits :

```text
feat(alerts): add incident acknowledgement
fix(snmp): handle unreachable devices
docs(readme): document local setup
ci(github): validate repository hygiene
```

Types acceptés : `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore` et `revert`.

## Hooks locaux et versions

Activez les hooks une fois par clone : `pwsh ./scripts/install-hooks.ps1` (ou `./scripts/install-hooks.sh`).

- `commit-msg` refuse un message qui ne suit pas Conventional Commits (`scripts/check-commit-message.mjs`).
- `pre-commit` lance le lint du frontend et la vérification Spotless du backend selon les fichiers indexés, et refuse un fichier d'environnement local.
- Sur `main`, release-please ouvre une Pull Request de version : elle fixe le numéro (Semantic Versioning) et complète `CHANGELOG.md` à partir des commits.
- `.github/CODEOWNERS` désigne les relecteurs par dossier.

## Qualité et tests

Avant chaque push :

1. exécutez le lint du composant ;
2. exécutez ses tests ;
3. vérifiez son build ;
4. exécutez `pwsh ./scripts/verify-repository.ps1` ;
5. inspectez `git status` et `git diff`.

### Contrôles de l'ancienne CI

Les workflows de CI GitHub Actions ont été supprimés le 2026-10-31 : **aucun de ces contrôles ne s'exécute plus automatiquement**. Le seul workflow restant, `.github/workflows/deployer-agent.yml`, est manuel et déploie l'agent sans contrôler le code ; il demande GitHub Actions rétabli et un runner auto-hébergé ([ADR 0060](docs/adr/0060-deploiement-par-github-actions.md)). `.\scripts\verify-all.ps1` les enchaîne en local (sans Docker) ; ce n'est pas une CI, rien n'impose de le lancer. Détail des étapes et limites : [docs/devops/verification-locale.md](docs/devops/verification-locale.md). Commandes individuelles :

| Contrôle | Échoue quand | Commande locale | Pour corriger |
|---|---|---|---|
| Tests backend | un test échoue | `cd backend && ./mvnw verify` | corriger le code ou le test |
| Couverture backend (JaCoCo) | lignes < 80 % ou branches < 60 % | `./mvnw verify`, rapport dans `backend/target/site/jacoco/index.html` | ajouter des tests |
| Format Java (Spotless) | un fichier **modifié par rapport à `origin/develop`** n'est pas au format Google Java Format | `./mvnw spotless:check` | `./mvnw spotless:apply` |
| Lint frontend | `oxlint` signale une erreur | `cd frontend && npm run lint` | corriger l'erreur signalée |
| Tests et couverture frontend (Vitest) | un test échoue ou la couverture passe sous 75 % (65 % pour les branches) | `npm run test:coverage` | ajouter des tests |
| Audit npm | une dépendance a une faille HIGH ou CRITICAL | `npm audit --audit-level=high` | `npm audit fix`, ou mettre à jour la dépendance |
| Secrets (Gitleaks) | un secret apparaît dans le code ou l'historique | — | retirer le secret, **le révoquer et en générer un nouveau** : le supprimer d'un commit ne suffit pas |
| Vulnérabilités (Trivy) | une dépendance Java ou npm a une faille HIGH ou CRITICAL corrigeable | — | mettre à jour la dépendance vers la version corrigée |

Spotless ne contrôle que les fichiers que vous modifiez : le code existant n'est pas reformaté d'un coup. Les seuils de couverture sont dans `backend/pom.xml` (JaCoCo) et `frontend/vite.config.js` ; ils ne doivent jamais être baissés pour faire passer une Pull Request. Seules les entités passives du modèle persistant (champs et accesseurs sans logique) sont exclues de la mesure JaCoCo, la liste est dans `backend/pom.xml` et leur mapping est testé par `PersistenceModelTests`. Les rapports de couverture sont écrits dans `backend/target/site/jacoco/` et `frontend/coverage/` ; plus aucun artefact de CI n'est publié.

Une nouvelle fonctionnalité doit inclure des tests proportionnés au risque. Une correction doit, si possible, contenir un test qui reproduit la régression.

## Pull Requests

- Ciblez `develop` pour le travail courant et `main` pour une release ou un hotfix.
- Gardez une PR centrée sur un seul objectif.
- Remplissez le modèle, documentez la méthode de test et signalez toute migration.
- Mettez à jour la documentation et `.env.example` lorsqu'une variable est ajoutée.
- Attendez le succès des contrôles requis et la résolution des conversations.

## Revue de code

La revue vérifie le comportement, les tests, la sécurité, les migrations, l'observabilité et les effets opérationnels. L'auteur ne doit pas approuver seul un changement sensible lorsque plusieurs mainteneurs sont disponibles.

## Documentation

Toute commande publiée doit avoir été exécutée. N'annoncez pas de workflow, de badge, de service ou d'environnement inexistant.

## Sécurité

N'ajoutez jamais de secret, donnée réseau interne, clé privée ou credential aux commits, logs, captures ou fixtures. Pour une vulnérabilité, suivez [SECURITY.md](SECURITY.md) et n'ouvrez pas d'Issue publique contenant des détails exploitables.
