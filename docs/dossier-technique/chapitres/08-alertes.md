# Les alertes, les incidents et la réaction

Une mesure stockée ne sert à rien si personne ne la regarde. Ce chapitre décrit comment une mesure devient une alerte, comment les alertes d'une même panne deviennent un incident, qui est prévenu et comment, et ce que la plateforme aide à faire ensuite : diagnostiquer, corriger, rendre compte.

## Les règles d'alerte

Une **règle** dit « ouvre une alerte quand tel indicateur franchit tel seuil assez longtemps ». Ce que l'on renseigne :

| Champ | Exemple | Rôle |
| --- | --- | --- |
| Nom | Processeur saturé | libellé de l'alerte |
| Indicateur | `cpu.usage` | la clé de mesure surveillée |
| Opérateur et seuil | supérieur à 90 % | condition d'ouverture |
| Seuil de retour | 80 % | **hystérésis** : l'alerte ne se ferme que sous 80 %, pour ne pas clignoter autour de 90 |
| Durée de confirmation | 5 minutes | le dépassement doit durer : un pic d'une seconde n'ouvre rien |
| Sévérité | Information, Avertissement, Critique | qui est prévenu et à quelle vitesse |
| Portée | tous les équipements, certains sites, certains équipements | où la règle s'applique |
| Seuil adaptatif (option) | sensibilité, limite absolue | chaque équipement reçoit son propre seuil, appris de son historique au même créneau (ADR 0049) |
| Action corrective (option) | `redemarrer-nginx`, automatique ou sur approbation | ce que l'agent doit tenter quand la règle s'ouvre |

Deux outils aident à régler une règle avant de l'activer : **l'essai sur l'historique** (combien d'alertes elle aurait ouvertes ces derniers jours, et quand) et **les seuils proposés** d'après les centiles de ce qui a été mesuré.

## De la mesure à l'alerte

`AlertEvaluationService` applique quatre règles à chaque mesure :

1. **Ouverture** : la valeur franchit le seuil, et le dépassement dure au moins la durée de confirmation (lue dans l'historique).
2. **Déduplication** : une seule alerte active par équipement, règle et service ; c'est garanti aussi par des **index uniques partiels** en base, donc même deux mesures traitées en même temps ne créent pas deux alertes.
3. **Résolution automatique** : la valeur revient au-delà du seuil de retour ; l'alerte passe « Résolue » (type de résolution `AUTOMATIC`).
4. **Rechute** : si la même anomalie revient avant l'archivage, l'alerte résolue est **rouverte** plutôt que dupliquée ; son historique garde chaque coupure.

**Les types d'alertes** ne viennent pas tous des règles :

| Type | Origine |
| --- | --- |
| `THRESHOLD` | une règle à seuil (fixe ou adaptatif) |
| `COLLECTION` | l'équipement ou son agent ne répond plus (sans règle, une seule par équipement) |
| `EVENT` | une règle d'événement (syslog, trap SNMP) |
| `ANOMALY` | un indicateur qui s'écarte de sa normale, ou un état d'ensemble inhabituel |
| `FORECAST` | un disque ou une mémoire qui sera saturé dans quelques jours |
| `PEER` | un équipement qui se comporte autrement que ses semblables |
| `NO_DATA` | un indicateur qui cesse d'arriver alors que l'équipement répond |
| `SECURITY` | attaque web, force brute, balayage réseau, comportement inhabituel |

## La vie d'une alerte

```mermaid
stateDiagram-v2
    direction LR
    [*] --> OPEN : mesure au-delà du seuil<br/>pendant la durée de confirmation
    OPEN --> IN_PROGRESS : prendre en charge
    OPEN --> RESOLVED : retour sous le seuil de retour<br/>ou résolution manuelle
    IN_PROGRESS --> RESOLVED : retour à la normale<br/>ou résolution manuelle
    RESOLVED --> OPEN : rechute avant archivage
    RESOLVED --> ARCHIVED : archiver
    OPEN --> DELETED : supprimer
    IN_PROGRESS --> DELETED : supprimer
    RESOLVED --> DELETED : supprimer
    ARCHIVED --> DELETED : supprimer
    ARCHIVED --> [*]
    DELETED --> [*]
```

*Machine à états ST-01 — Cycle de vie d'une alerte (`AlertState`). Chaque transition est vérifiée par `AlertWorkflowService`, ajoute un événement à la chronologie de l'alerte (`AlertEvent`) et une entrée au journal d'audit. La suppression est logique : l'alerte et son historique restent en base.*

L'assignation (à une ou plusieurs personnes), les commentaires, les changements de sévérité, les notifications et les escalades ne changent pas l'état : ils s'ajoutent à la **chronologie** de l'alerte.

## Une panne, un incident

Une panne en amont qui fait tomber cinq machines ouvrirait cinq alertes et réveillerait cinq fois l'équipe. Deux mécanismes l'empêchent :

- **la corrélation des alertes de collecte** (`AlertCorrelationService`) : si un équipement en amont dans la topologie a déjà une alerte de collecte, la nouvelle lui est **rattachée** ; la racine suspectée est l'amont en panne le plus éloigné. À défaut, une perte de collecte dans le même site dans les 5 dernières minutes sert de rattachement. Chaque rattachement porte sa raison en clair (« Voisin dans la topologie : Routeur de cœur, lien direct ») ;
- **le regroupement en incidents** (`IncidentGroupingService`, ADR 0039), pour tous les types d'alertes : même équipement, puis voisinage dans la topologie (deux liens au plus), puis même site avec la même règle ou des messages quasi identiques, dans une fenêtre de 10 minutes. **Une seule alerte prend la parole** pour l'incident ; si la gravité monte (d'avertissement à critique), l'incident reprend la parole et réveille de nouveau.

Une alerte qui s'ouvre et se ferme sans arrêt (4 ouvertures en 60 minutes) est déclarée **instable** : elle reste visible mais ne notifie plus jusqu'à ce qu'elle se calme. Pendant une **maintenance** planifiée sur son équipement ou son site, une alerte s'ouvre normalement mais ne notifie personne.

## Prévenir la bonne personne

### Les notifications : le motif *outbox*

Quand une alerte s'ouvre, les notifications sont **écrites dans une table d'envoi** (`notification`), dans la même transaction que l'alerte : les deux sont enregistrées ensemble ou pas du tout. Un travailleur séparé (`NotificationDispatchService`) envoie ensuite chaque notification sur son canal, hors de la transaction : si un service externe est lent ou en panne, l'ouverture de l'alerte n'est jamais bloquée. Chaque tentative est tracée ; 3 tentatives au plus, avec une attente qui grandit entre elles ; une notification en échec ne bloque jamais les suivantes.

**Les canaux** : e-mail (SMTP), Telegram, Microsoft Teams, Slack, webhook générique signé, syslog vers un SIEM. Chaque utilisateur choisit son canal et la sévérité minimale qui le concerne. Les messages viennent de **modèles** modifiables par un administrateur, et ne contiennent ni adresse IP ni secret.

### L'astreinte et l'escalade

Un **planning d'astreinte** couvre tous les sites ou certains. Il contient des **gardes** (une personne, un niveau principal ou secondaire, une fenêtre de temps), générées par des **rotations** (les membres se succèdent tous les N jours à une heure de relève, en tenant compte du fuseau et des changements d'heure) ou saisies à la main (remplacements). La chaîne d'escalade (`OnCallEscalationService`, ADR 0025) :

1. à l'ouverture d'une alerte (hors maintenance, sévérité au moins « Avertissement », site couvert), la personne **principale** est prévenue tout de suite ;
2. si l'alerte est toujours ouverte au bout de **10 minutes** (5 si elle est critique), la personne **secondaire** est prévenue ; si le principal n'a pas pu être joint (personne de garde, aucun canal, site hors de son périmètre), le secondaire l'est sans attendre ;
3. si personne ne l'a prise en charge au bout de **30 minutes** (10 si critique), les **administrateurs** sont prévenus : c'est le dernier niveau.

Prendre en charge ou résoudre arrête la chaîne. Chaque niveau n'est franchi qu'une fois par alerte (contrainte unique en base), même si le passage planifié tourne deux fois. La personne d'astreinte peut aussi **prendre en charge depuis Telegram**, d'un clic sur le message reçu.

### Diagramme de séquence : de la mesure à la personne d'astreinte

```mermaid
sequenceDiagram
    autonumber
    participant MI as «control» MeasureIngestionService
    participant AE as «control» AlertEvaluationService
    participant IG as «control» IncidentGroupingService
    participant NQ as «control» NotificationQueueService
    participant OC as «control» OnCallEscalationService
    participant RS as «control» RemediationService
    participant LU as «control» LiveUpdateService
    participant DB as «entity» Base PostgreSQL
    participant ND as «control» NotificationDispatchService
    participant Ch as Canal (e-mail, Telegram…)
    actor P as Personne d'astreinte
    MI->>AE: mesure cpu.usage = 96 %
    AE->>DB: règles applicables, historique de la durée de confirmation
    alt dépassement trop court
        AE-->>MI: rien
    else dépassement confirmé
        AE->>DB: INSERT alert (OPEN) + alert_event (OPENED)
        AE->>IG: rattacher à un incident ?
        IG->>DB: incident existant ou nouveau (raison en clair)
        AE-)NQ: AlertChangedEvent(OPENED)
        NQ->>DB: notifications en file (même transaction)
        AE-)OC: AlertChangedEvent(OPENED)
        OC->>DB: qui est de garde pour ce site ?
        OC->>DB: notification d'astreinte + étape PRIMARY
        AE-)RS: AlertChangedEvent(OPENED)
        RS->>DB: politique d'action corrective ? exécution en file
        Note over AE,DB: validation de la transaction
        AE-)LU: signal « les alertes ont changé » (SSE)
    end
    loop toutes les 30 secondes
        ND->>DB: notifications en attente
        ND->>Ch: envoi (hors transaction)
        alt envoi réussi
            Ch-->>P: message
            ND->>DB: état SENT + tentative tracée
        else échec
            ND->>DB: tentative tracée, nouvel essai plus tard (3 au plus)
        end
    end
    P->>P: prend en charge (écran ou Telegram) : la chaîne s'arrête
```

*Séquence SD-08 — De la mesure à la personne d'astreinte. Les écouteurs d'événements travaillent dans la transaction de l'alerte : si elle est annulée, aucune notification ni étape d'astreinte ne reste.*

## Comprendre : diagnostic et cause racine

### Le diagnostic d'une alerte

`DiagnosticService` (ADR 0024) explique une alerte au lieu de la lister. Il est **déterministe** : calculé à la demande, à partir des seules données en base, sans appel réseau ni modèle externe. Il cherche des **causes candidates**, chacune avec ses preuves en clair : un amont en panne dans la topologie, un événement réseau récent (syslog, trap), un changement récent (audit), un silence de collecte, une tendance (prévision), une anomalie. Chaque cause reçoit un score : *poids de la source × force de la preuve × décroissance avec l'écart de temps*. Il montre aussi **ce qui a bougé en même temps** (comparaison avant/après) et les **indicateurs liés** (corrélation de rang de Spearman, sur l'équipement et ses voisins directs), puis propose des **pistes de vérification** écrites à l'avance.

Les poids, fixés au départ par raisonnement, **s'ajustent** aux confirmations de l'opérateur (bouton « C'était la vraie cause ») : plus il y a de confirmations, plus le poids appris l'emporte sur le poids initial (ADR 0045).

### La cause racine

`RootCauseService` (ADR 0056) répond à « pourquoi l'ENT est-il tombé ? » en **descendant la chaîne** : du service en panne vers les services dont il dépend, puis vers l'équipement où ils tournent, vers ses ressources saturées, vers son hôte (pour une VM) et vers son amont réseau. La cause racine est la panne **la plus basse** de la chaîne au même moment. Plusieurs causes possibles sont classées avec les poids du diagnostic. Le résultat s'affiche dans le diagnostic de l'alerte et dans le détail de l'incident ; un élément hors du périmètre de l'utilisateur n'est jamais nommé.

## Corriger : les actions correctives

**Le principe de sécurité** (ADR 0050) : le serveur ne transmet jamais une commande, seulement un **nom d'action** (`redemarrer-nginx`). L'agent associe ce nom à une commande écrite dans **sa propre configuration**, sur la machine, par son administrateur, et refuse tout nom qu'il ne connaît pas. Une plateforme compromise ne peut donc faire exécuter qu'une action que l'exploitant de la machine a lui-même écrite. La commande est lancée **sans interpréteur** (`;`, `&&`, `|` ne sont que du texte), avec une durée bornée et une sortie tronquée.

**Les garde-fous** : une action ne tourne jamais deux fois à la fois sur un équipement ; un délai de grâce empêche une alerte qui clignote de la relancer en boucle ; une demande que l'agent ne prend pas à temps expire ; rien ne part pendant une maintenance ; jamais d'action sur un routeur, un commutateur ou une borne Wi-Fi ; chaque étape est dans l'audit.

**La vérification et la limite de fréquence** (ADR 0057) : si la politique le prévoit, l'alerte doit être résolue au bout d'un délai, sinon la correction est jugée **inefficace** et l'astreinte est prévenue tout de suite ; une action inefficace n'est jamais relancée seule. Au-delà de N exécutions automatiques sur une fenêtre (3 en 24 heures par défaut), l'approbation est imposée.

```mermaid
sequenceDiagram
    autonumber
    participant AE as «control» AlertEvaluationService
    participant RS as «control» RemediationService
    participant DB as «entity» Base PostgreSQL
    participant Ag as Agent
    actor O as Opérateur NOC
    participant OC as «control» OnCallEscalationService
    AE-)RS: AlertChangedEvent(OPENED)
    RS->>DB: politique de la règle, agent actif, action annoncée ?
    RS->>DB: équipement réseau ? délai de grâce ? déjà en cours ?
    RS->>DB: inefficace récemment ou limite de fréquence atteinte ?
    alt mode automatique et aucune limite atteinte
        RS->>DB: exécution QUEUED
    else approbation (choisie ou imposée)
        RS->>DB: exécution PENDING_APPROVAL (+ raison)
        RS-)OC: RemediationNeedsHuman (si imposée)
        O->>RS: approuve (écran)
        RS->>DB: exécution QUEUED
    end
    Ag->>RS: POST /api/v1/agent/actions (noms connus)
    RS->>DB: exécution RUNNING
    RS-->>Ag: { id, action : "redemarrer-nginx" }
    Ag->>Ag: commande locale, sans shell, durée bornée
    Ag->>RS: POST /api/v1/agent/actions/{id}/resultat (code 0, sortie)
    RS->>DB: SUCCEEDED, échéance de vérification
    Note over RS,DB: au bout du délai de vérification
    alt alerte résolue
        RS->>DB: verdict EFFECTIVE
    else alerte toujours ouverte
        RS->>DB: verdict INEFFECTIVE
        RS-)OC: RemediationNeedsHuman : l'astreinte est prévenue tout de suite
    end
```

*Séquence SD-09 — Action corrective déclenchée par une alerte, avec vérification après l'action.*

**Le redémarrage d'une VM figée** passe par l'hyperviseur, jamais par l'agent (qui ne répond plus) : désactivé par défaut, un second jeton Proxmox distinct au seul droit `VM.PowerMgmt`, une demande motivée par un administrateur et l'approbation d'un **autre** administrateur, une demande non décidée qui expire.

## Voir venir : les détections avancées

Au-delà des seuils, la plateforme détecte ce qu'un seuil fixe ne voit pas. Toutes ces méthodes sont **écrites à la main**, sans bibliothèque d'apprentissage, et **explicables** : chaque alerte dit sur quoi elle s'appuie.

| Détection | Méthode | Ce qu'elle voit |
| --- | --- | --- |
| Anomalie par indicateur | moyenne des 15 dernières minutes comparée à la normale du même créneau (même jour, même heure, sur 4 semaines), écart de 3,5 écarts-types | le trafic anormal un dimanche à 3 h du matin |
| Bande de tolérance | lissage exponentiel du niveau et de l'écart, mesures écrêtées avant d'entrer dans le lissage | les taux réseau port par port, en quelques dizaines de mesures |
| Anomalie multivariée | forêt d'isolement et distance de Mahalanobis sur toutes les mesures d'un équipement | la machine peu chargée qui répond lentement |
| Rupture de niveau | détection de changement de régime (CUSUM) | le lien passé de 1 Gb/s à 100 Mb/s, la fuite mémoire lente |
| Prévision de saturation | droite des moindres carrés ou Holt-Winters (cycle journalier), choisie par épreuve | « le disque sera plein dans 9 jours » |
| Absence de donnée | un indicateur régulier qui cesse d'arriver | un disque démonté, un service disparu |
| Comparaison aux semblables | médiane et écart absolu médian des équipements de même modèle ou type sur le site | un commutateur à 80 % quand les autres sont à 10 % |
| Budget d'erreur | objectif de disponibilité d'une sonde, consommation sur 30 jours et vitesse sur une heure | « il a dépensé un tiers de son budget dans l'heure » |
| Corrélation apprise | règles d'association (support, confiance) sur 30 jours d'alertes | deux équipements qui tombent ensemble sans lien déclaré |
| Risque de panne à 24 h | régression logistique apprise chaque nuit sur 60 jours, évaluée (AUC, Brier) | probabilité de panne de chaque équipement demain, et pourquoi |

## Rendre compte

- **Rapports** de disponibilité et d'incidents, à l'écran, en CSV (ouvrable dans un tableur) et en PDF ; **rapports planifiés** envoyés par e-mail (quotidiens, hebdomadaires, mensuels) en pièce jointe.
- **Indicateurs de service** du NOC : MTTA (temps moyen de prise en charge), MTTR (temps moyen de résolution, moyenne et médiane), MTBF des équipements, par sévérité, site, opérateur et semaine.
- **Post-mortem** automatique d'un incident : chronologie complète, délais clés, impact, constats chiffrés, en PDF.
- **Pages de statut** : ce que voient les usagers (« Messagerie : opérationnelle »), publiques ou internes, avec disponibilité sur 90 jours et incidents.
