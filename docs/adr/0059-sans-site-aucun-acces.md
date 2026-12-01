# ADR-0059 — Sans site attribué, aucun accès

- Statut : accepté
- Date : 2026-12-01
- Remplace : la règle du compte sans site de l'[ADR 0018](0018-perimetre-par-site.md)

## Contexte

L'ADR 0018 laissait un compte sans site voir tout le parc, pour ne couper personne à l'arrivée du
périmètre. Conséquence : un compte nouveau ou mal configuré voyait tout. La règle demandée est :
seul l'administrateur voit tout.

## Options

| Option | Pour | Contre |
|---|---|---|
| A. Sans site, rien, dès la mise à jour | la règle est vraie pour tous ; un oubli ne donne aucun accès | les comptes existants sans site perdent leur accès tant que l'administrateur ne les a pas réglés |
| B. Migration attribuant les sites actuels aux comptes existants | personne n'est coupé | accès large maintenu ; les futurs sites ne seraient pas ajoutés |

## Décision

Option A.

- Un **administrateur** voit tout. Les tâches internes (sans utilisateur connecté) et les jetons
  techniques (agents, proxys, enrôlement, métriques) ne sont pas limités.
- Tout autre compte ne voit que ses sites ; sans site, il ne voit rien, n'est pas notifié, ne peut
  pas être assigné et ne voit aucun planning d'astreinte, même « tous les sites ».
- Les jetons d'API gardent le périmètre de leur propriétaire.
- La configuration commune (règles d'alerte) reste lisible, comme dans l'ADR 0018.

## Conséquences

- **À la mise à jour** : attribuer leurs sites aux comptes opérateur et lecteur (page Utilisateurs,
  bouton **Sites**). Cela vaut aussi pour tout nouveau compte, y compris créé par l'annuaire ou OIDC.
- Une astreinte confiée à un compte sans site ne reçoit rien.
- Établi par `SiteScopeTests`, dont un balayage de toutes les lectures sans paramètre de chemin : ni
  erreur serveur, ni donnée d'un site.
