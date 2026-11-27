# Les diagrammes d'origine

Ces diagrammes sont **les premiers que nous avons dessinés**, au tout début du projet (début
octobre 2026), avant d'écrire la moindre ligne de code. Ils sont reproduits ici tels quels
(dossier `docs/architecture`). Ils fixent le **besoin** : qui utilise la plateforme, pour faire
quoi, et comment une mesure devient une alerte traitée. Tout ce qui a été construit ensuite part de
là ; ce chapitre les commente et dit, pour chacun, ce que la réalisation en a fait.

## Pourquoi commencer par les cas d'utilisation

Un cas d'utilisation décrit **un objectif d'un acteur** vis-à-vis du système (« traiter une
alerte »), pas un écran ni un bouton. On commence par eux parce qu'ils sont compréhensibles par le
CRI, qui n'a pas à lire de code, et parce qu'ils délimitent le système : ce qui est dans le cadre est
à construire, ce qui est dehors est un acteur. Nous avons identifié **trois rôles humains**, qui
s'emboîtent par **généralisation** (un rôle plus élevé sait tout faire de ce que fait le rôle
inférieur) :

| Rôle | Qui, au CRI | Ce qu'il fait |
| --- | --- | --- |
| **Lecteur** | direction, enseignants, stagiaires | consulte l'état du parc, les alertes, les rapports |
| **Opérateur NOC** | technicien d'exploitation | gère l'inventaire et la collecte, traite les alertes |
| **Administrateur** | responsable du CRI | gère les comptes, les droits, les réglages globaux |

## Vue d'ensemble : trois rôles et neuf objectifs

![Cas d'utilisation global : Lecteur, Opérateur NOC et Administrateur liés par spécialisation, neuf objectifs dans la frontière du système](../images/mermaid-diagram.png)

Lecture : la flèche pointillée « spécialisation » va du rôle général vers le rôle spécialisé. Le
Lecteur accède à son compte et consulte la supervision ; l'Opérateur NOC y ajoute la gestion de
l'inventaire, de la collecte, des maintenances, le traitement des alertes et les rapports ;
l'Administrateur y ajoute l'audit et l'administration des utilisateurs et des paramètres globaux.

**Ce que la réalisation en a fait.** Les trois rôles sont exactement les rôles `VIEWER`, `NOC_OPERATOR`
et `ADMIN` du code (énumération `Role`), avec la même hiérarchie : Spring Security les traduit en
autorisations, et chaque route de l'API déclare le rôle minimal qu'elle exige. S'y est ajoutée une
seconde dimension que ce diagramme ne montrait pas : le **périmètre par site** (ADR 0018), qui
limite ce qu'un NOC voit et modifie aux sites qui lui sont confiés.

## Le Lecteur

![Cas d'utilisation du Lecteur : se connecter, réinitialiser un mot de passe, gérer son profil, se déconnecter, consulter le tableau de bord, ses sites et équipements, le détail d'un équipement, analyser les métriques, consulter les alertes et rechercher](../images/LecteurUSECASE.png)

Dix objectifs, tous en lecture, plus la gestion de son propre compte. **Réalisé** : le tableau de
bord se met à jour en direct (SSE), l'analyse des métriques passe par l'écran d'historique (courbes
par période, résumés horaires au-delà de deux jours), la recherche et les filtres sont présents sur
toutes les listes. La réinitialisation du mot de passe envoie un lien à usage unique dont seule
l'empreinte est conservée.

## L'Opérateur NOC

![Cas d'utilisation de l'Opérateur NOC, première version : ajouter, archiver ou supprimer un équipement, configurer SNMP, gérer les agents, collecte immédiate, règles, prise en charge, acquittement, résolution, sévérité, maintenance, rapports, audit](../images/UsecaseOpNOC.png)

La première version, qui montre déjà la spécialisation vers l'Administrateur. Elle a été détaillée
ensuite par groupes fonctionnels :

![Cas d'utilisation de l'Opérateur NOC, version détaillée par groupes : inventaire, collecte, alertes et interventions, rapports et exploitation](../images/NOCuseCASE.png)

Quatre groupes : **inventaire** (sites, équipements, archivage, suppression définitive, import et
export), **collecte** (SNMP, installation et cycle de vie des agents, collecte immédiate),
**alertes et interventions** (règles, prise en charge, acquittement, résolution, sévérité,
chronologie, maintenances) et **rapports et exploitation** (rapport PDF, audit de son périmètre,
santé de la plateforme).

**Réalisé**, avec des ajouts importants que le besoin initial ne connaissait pas : la découverte
automatique d'une plage d'adresses, l'inscription automatique des agents par jeton partagé, les
incidents qui regroupent les alertes d'une même panne, le diagnostic et la cause racine, les actions
correctives, l'astreinte, la page de statut, la sécurité des postes. L'**archivage** a été conservé
comme suppression logique : un équipement archivé disparaît des écrans mais son historique reste
pour les rapports.

## L'Administrateur

![Cas d'utilisation de l'Administrateur : identités et autorisations, notifications et rapports, gouvernance](../images/adminUseCase.png)

Trois groupes : **identités et autorisations** (utilisateurs, rôles, sites et équipements
affectés, réinitialisation, révocation des sessions), **notifications et rapports** (courriel,
destinataires et sévérités, relance des envois échoués, rapports planifiés) et **gouvernance**
(assigner une alerte, audit global, paramètres, conservation, sauvegarde).

**Réalisé**, en particulier la révocation des sessions (chaque session est une ligne en base,
révocable une par une ou toutes ensemble), la file des notifications avec ses réessais visibles et
relançables, les rapports planifiés envoyés en PDF. La connexion par annuaire LDAP et par OIDC, la
double authentification TOTP et les jetons d'API sont venus s'ajouter.

## L'activité de bout en bout : de la collecte à l'audit

Le diagramme d'activité suivant est le plus important des diagrammes d'origine : il décrit le
**processus complet** en couloirs — planificateur, système de collecte, détection et gestion des
alertes, notifications, NOC, audit. Il est coupé en deux pour rester lisible.

![Diagramme d'activité, première moitié : déclenchement automatique ou à la demande, collecte par agent ou SNMP, validation, enregistrement, évaluation des règles, maintenance, déduplication](../images/DiagrammeActivite-1.png)

![Diagramme d'activité, seconde moitié : création de l'alerte, notifications avec tentatives, prise en charge, acquittement, résolution, audit, fin du cycle](../images/DiagrammeActivite-2.png)

Les décisions qu'il fixe, et que le code applique toujours :

1. **Deux déclenchements** : automatique (planifié) ou à la demande (« collecte immédiate »).
2. **Deux méthodes de collecte** : agent ou SNMP. S'y sont ajoutés depuis les sondes sans agent, le
   connecteur d'hyperviseur, le proxy de site, les traps, le syslog et NetFlow — mais tout aboutit
   toujours au **même point d'entrée** de validation et d'enregistrement.
3. **Une source injoignable** enregistre l'échec **sans secret** (jamais une communauté SNMP dans un
   message) et réessaie tant que c'est autorisé.
4. **Les valeurs invalides sont rejetées**, les valides enregistrées **en UTC**.
5. **Un dépassement doit durer** (« pendant la durée configurée ») avant d'ouvrir une alerte : c'est
   ce qui évite d'alerter sur un pic d'une seconde.
6. **La maintenance** coupe les notifications, pas l'enregistrement.
7. **Une seule alerte active par occurrence** : un dépassement qui continue met à jour l'alerte
   existante au lieu d'en créer une nouvelle.
8. **Le retour à la normale** résout automatiquement (`RETOUR_A_LA_NORMALE`).
9. **Chaque notification** est marquée envoyée ou en échec, avec ses tentatives restantes.
10. **Tout se termine dans l'audit** : auteur, date, action, identifiant de corrélation.

## L'activité du moteur d'alertes

![Diagramme d'activité de l'alerting : échéance de collecte, mode de collecte, tentatives, validation, enregistrement, évaluation, maintenance, notifications, résolution automatique, prochaine exécution](../images/activite_alerting.png)

Ce second diagramme d'activité, centré sur l'alerting, ajoute la **boucle** : après chaque passage,
la prochaine exécution est calculée selon l'intervalle configuré, puis le planificateur attend
l'échéance suivante. Il distingue aussi l'**alerte technique** (la collecte elle-même a échoué après
toutes ses tentatives) de l'alerte métier (une valeur a dépassé un seuil). Dans le code, ce sont les
types d'alerte `COLLECTION` et `THRESHOLD`, et l'alerte de collecte d'un équipement devient l'**alerte
racine** de ses autres alertes (ADR 0014) : quand un serveur ne répond plus, on ne reçoit pas en plus
une alerte par indicateur muet.

## Les séquences d'origine

### Obtenir une alerte

![Séquence « avoir une alerte » : planificateur, configuration de collecte, orchestrateur, agent, équipement SNMP, base, moteur d'alertes, service de notification, serveur de courriel](../images/sequence_avoir_alerte.png)

Neuf participants, de la configuration de collecte au serveur de courriel. Les fragments : `loop`
pour chaque configuration arrivée à échéance ; `alt` entre mode agent et mode SNMP ; `alt` entre
collecte réussie et échec ; `opt` « aucune maintenance active » autour des notifications ; `opt`
« résolution automatique activée » autour du retour à la normale ; `loop` des tentatives en cas
d'échec. **Une différence majeure avec la réalisation** : ici l'orchestrateur **interroge** l'agent
(« demander les valeurs configurées »). Nous avons inversé ce sens : l'agent **pousse** ses mesures
en HTTPS sortant (ADR 0006). La raison est la sécurité et la simplicité réseau : aucun port à ouvrir
sur les serveurs supervisés, aucune règle de pare-feu entrante, et un agent derrière un NAT
fonctionne sans configuration.

### Gérer une alerte

![Séquence « gestion d'une alerte » : opérateur NOC, administrateur, interface web, API, service métier, base, notification, audit](../images/sequence_gestion_alerte.png)

Trois temps : **consulter** (la liste ne contient que les alertes autorisées, c'est-à-dire du
périmètre de la personne), **prendre en charge ou assigner** (fragment `alt` : prise par le NOC
lui-même, avec verrouillage et **conflit** si l'alerte est déjà prise ; ou assignation par un
administrateur, qui termine l'affectation précédente et notifie le NOC choisi), puis **résoudre**
(état `RESOLUE`, fin de l'affectation, événement de résolution, notification, audit). Les routes
dessinées — `POST /alertes/{id}/prise-en-charge`, `/assignation`, `/resolution` — sont
exactement celles de l'API réalisée (`/api/v1/alertes/...`). Le « verrouillage » est réalisé en deux
barrières : le service n'accepte une prise en charge que d'une alerte encore **ouverte** (sinon
réponse 409, conflit), et un **index unique partiel** en base (`uq_alert_assignment_one_active`,
une seule affectation active par personne et par alerte) empêche deux écritures concurrentes de
créer un doublon même si elles passent la première barrière au même instant.

## Ce que ces diagrammes ont apporté

Ils ont servi trois fois : pour **valider le besoin** avec le CRI (issue #5, relevé
`VALIDATION-S0.md`), pour **découper le travail** en histoires utilisateur (US05 à US23), et pour
**écrire les tests** : chaque branche d'un diagramme d'activité est devenue au moins un cas de test
(par exemple « une alerte pendant une maintenance n'est pas notifiée », « un second NOC qui prend une
alerte déjà prise reçoit un conflit »). Le chapitre suivant reprend les diagrammes de conception qui
les ont suivis.
