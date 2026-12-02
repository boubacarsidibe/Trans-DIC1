# Support de soutenance (Trans-DIC1)

Deux fichiers sont générés :

- `deliverables/Trans-DIC1-soutenance-finale.pptx` (`final.mjs` et `animate.mjs`) : **celui à présenter**,
  peu de texte, diagrammes essentiels, apparitions au clic, texte à dire dans les notes ;
- `deliverables/Trans-DIC1-soutenance-complete.pptx` (`build.mjs`, `features.mjs`) : version de référence
  avec tous les diagrammes, utile pour les questions.

## Version complète

`deliverables/Trans-DIC1-soutenance-complete.pptx` est généré : modifier les sources puis reconstruire.

| Fichier | Rôle |
| --- | --- |
| `features.mjs` | les fonctionnalités (usage, étapes, réalisation) : c'est ici qu'on ajoute ou retire |
| `build.mjs` | le plan et les autres diapositives |
| `lib.mjs` | thème, mises en page, schémas natifs |
| `render-diagrams.mjs` | rend les diagrammes Mermaid du rapport complet dans `diagrams/` |
| `photos/` | photos Wikimedia Commons ; auteurs et licences dans `credits.json` |

## Reconstruire (depuis la racine du dépôt, Git Bash)

    npm --prefix docs/soutenance/deck-v2 install
    NODE_PATH="$PWD/docs/soutenance/deck-v2/node_modules" node docs/soutenance/deck-v2/build.mjs

La mise au thème utilise le skill `.claude/skills/pptx`. Relecture visuelle :
`docs/soutenance/deck/export-slides.ps1 -Deck <pptx> -Out <dossier>`.

Les chiffres (tests, modules, ADR) viennent du rapport complet du 27 novembre 2026.
