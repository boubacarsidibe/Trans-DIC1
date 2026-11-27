# L'inventaire : savoir ce que l'on supervise

L'inventaire est le socle : une mesure, une alerte ou un événement n'a de sens que rattaché à un équipement connu, dans un site connu. Ce chapitre décrit ce que l'on renseigne, les quatre façons de remplir l'inventaire et la topologie qui relie les équipements.

## Ce que l'on renseigne

### Un site

Un **site** regroupe des équipements : un bâtiment, une salle serveurs, un laboratoire. Il sert à trois choses : ranger, **limiter l'accès** (un compte peut ne voir que certains sites) et regrouper les alertes (un incident de site).

| Champ | Exemple | Rôle |
| --- | --- | --- |
| Code | `BAT-A` | identifiant court, unique |
| Nom | Bâtiment A | libellé affiché |
| Adresse, description | — | informations libres |
| Statut | actif | un site fermé n'est plus proposé |
| Objectif de disponibilité (SLA) | 99,5 % | cible utilisée par les rapports de disponibilité |

### Un équipement

| Champ | Exemple | Rôle |
| --- | --- | --- |
| Code d'inventaire | `RTR-CORE-01` | identifiant unique, le même que dans la gestion de parc du CRI |
| Nom | Routeur de cœur | libellé affiché |
| Adresse de gestion | `192.0.2.1` | adresse par laquelle on le joint (SNMP, sondes) **et** par laquelle on reconnaît ses syslog, traps et flux |
| Site | Salle serveurs | rattachement et périmètre d'accès |
| Type | Routeur, Commutateur, Serveur, Machine virtuelle, Point d'accès Wi-Fi, Pare-feu, Imprimante, Autre | ordonne les écrans, choisit les modèles proposés, compare les semblables |
| Statut | En service, Hors service, Dégradé, En maintenance, Inconnu | tenu à jour par la collecte (un équipement muet passe hors service) |
| Constructeur, modèle, système | Cisco, Catalyst 2960, IOS 15 | renseignés à la main ou par l'agent ; le modèle sert à comparer les semblables |

**Le type ne change pas le formulaire.** Que l'on choisisse « Commutateur » ou « Serveur », les champs sont les mêmes. Ce qui diffère vient juste après l'enregistrement : la plateforme ouvre la page **Collecte** de l'équipement, où l'on choisit comment le surveiller — un **agent** pour un serveur, **SNMP** pour un commutateur ou un routeur (sur lesquels aucun agent ne s'installe), ou des **sondes** pour un service distant. Un **modèle d'équipement** (Cisco IOS, HPE Aruba, onduleur APC…) peut alors préremplir les indicateurs SNMP, les règles d'alerte et les sondes adaptés.

### Un service supervisé

Un **service** est ce qui tourne sur un équipement et qu'on veut suivre pour lui-même : un site web (sonde HTTPS), un port (sonde TCP), un serveur de noms (sonde DNS), un certificat (sonde TLS), ou un service système remonté par l'agent (`nginx`, `postgresql`, type `AGENT_SERVICE`). Les services peuvent dépendre les uns des autres : « l'ENT dépend de PostgreSQL ». Ces **dépendances** (saisies une à une ou importées en CSV, cycles refusés) servent à la recherche de cause racine.

## Les quatre façons de remplir l'inventaire

| Façon | Pour qui | Comment |
| --- | --- | --- |
| **Saisie** | quelques équipements | formulaire « Ajouter un équipement » (administrateur) |
| **Import CSV** | un parc existant (tableur, export de la gestion de parc) | aperçu ligne par ligne (valides, erreurs, ignorées), puis import en une transaction ; le serveur refait toute la validation, l'aperçu n'est jamais cru sur parole ; doublons détectés par code et par adresse |
| **Découverte SNMP** | équipements réseau d'une plage d'adresses | la plateforme propose ce qui répond ; l'administrateur choisit et importe (chapitre 13) |
| **Inscription automatique** | serveurs et VM, en grand nombre | l'agent installé s'inscrit seul avec un jeton partagé ; l'équipement est créé dans le bon site |
| **Connecteur d'hyperviseur** | toutes les VM d'un cluster Proxmox | chaque hôte et chaque VM apparaît seul, sans rien installer dedans |

### Diagramme de séquence : ajouter un équipement et choisir sa collecte

```mermaid
sequenceDiagram
    autonumber
    actor A as Administrateur
    participant UI as «boundary» Interface web
    participant C as «control» EquipmentController
    participant S as «control» EquipmentService
    participant Au as «control» AuditService
    participant DB as «entity» Base PostgreSQL
    A->>UI: clique « Ajouter un équipement »
    UI->>C: GET /api/v1/sites
    C-->>UI: sites visibles (périmètre du compte)
    UI-->>A: fenêtre de saisie (code, nom, adresse, site, type, statut)
    A->>UI: renseigne et enregistre
    UI->>C: POST /api/v1/equipements (JWT)
    activate C
    C->>C: @PreAuthorize ADMIN, validation @Valid
    C->>S: create(request)
    activate S
    S->>S: site dans le périmètre du compte ?
    S->>DB: code ou adresse déjà pris ?
    alt site hors périmètre
        S-->>C: 403 Forbidden
    else site inconnu
        S-->>C: 400 Bad Request « Site inconnu »
    else doublon
        S-->>C: 409 Conflict
        C-->>UI: message « Code ou adresse déjà utilisé »
    else accepté
        S->>DB: INSERT equipment
        S->>Au: record(EQUIPMENT_CREATED)
        Au->>DB: INSERT audit_entry (même transaction)
        S-->>C: équipement créé
        C-->>UI: 201 Created
        deactivate S
        UI-->>A: page « Collecte » de l'équipement
        A->>UI: choisit agent, SNMP ou sondes
    end
    deactivate C
```

*Séquence SD-01 — Ajout d'un équipement par un administrateur. Les messages et les codes de réponse sont ceux de `EquipmentController` et `EquipmentService`.*

## L'inscription automatique des agents

Installer un agent sur cent serveurs en créant cent équipements et cent jetons à la main n'est pas tenable. L'inscription automatique (ADR 0054) inverse le geste : on crée **un seul jeton d'inscription** pour un site, et chaque agent s'inscrit avec.

**Le jeton d'inscription** (`tdic1e_…`) est créé par un administrateur avec : le site cible, une date d'expiration (365 jours au plus), un nombre maximal de machines, des plages d'adresses autorisées (IPv4 ou IPv6), un mode (**automatique** ou **sur approbation**) et le type d'équipement à créer. Il n'est affiché **qu'une fois** ; la base n'en garde que l'empreinte SHA-256.

**Une machine, un équipement.** L'agent calcule un identifiant de machine stable : une empreinte HMAC de `/etc/machine-id` (Linux) ou de `MachineGuid` (Windows). Si la même machine se réinscrit (réinstallation), elle retrouve son équipement au lieu d'en créer un second. Si un équipement existe déjà à l'adresse d'où se connecte l'agent, il est **repris** au lieu d'être dédoublé.

```mermaid
sequenceDiagram
    autonumber
    participant Ag as Agent (machine)
    participant F as «control» Chaîne d'inscription (filtre de débit)
    participant E as «control» AgentEnrollmentService
    participant DB as «entity» Base PostgreSQL
    actor A as Administrateur
    Ag->>Ag: lit enroll-token, calcule l'identifiant de machine
    Ag->>F: POST /api/v1/agent/enroll (jeton tdic1e_, nom, adresses, système)
    F->>F: au plus 30 demandes par minute et par adresse
    F->>E: enroll(jeton, machine, adresse source)
    activate E
    E->>DB: jeton par empreinte SHA-256 (verrou de ligne)
    alt jeton inconnu, expiré, révoqué ou épuisé, adresse hors plage
        E->>DB: audit du refus avec sa raison
        E-->>Ag: 401 / 403
    else mode sur approbation
        E->>DB: demande EN_ATTENTE
        E-->>Ag: EN_ATTENTE (réessayer plus tard)
        A->>E: approuve la demande depuis l'écran
        Ag->>F: nouvelle demande (même machine)
        F->>E: enroll(...)
        E->>DB: équipement créé ou repris, jeton d'agent (empreinte)
        E-->>Ag: INSCRIT + jeton personnel (une seule fois)
    else mode automatique
        E->>DB: équipement créé ou repris, jeton d'agent (empreinte)
        E-->>Ag: INSCRIT + jeton personnel (une seule fois)
    end
    deactivate E
    Ag->>Ag: écrit le jeton (droits 600), efface le jeton d'inscription
    Ag->>F: POST /api/v1/agent/measures (jeton personnel)
```

*Séquence SD-02 — Inscription automatique d'un agent. Le jeton d'inscription n'ouvre que cette route ; le jeton personnel n'ouvre que les routes de l'agent.*

## L'installation à distance, à grande échelle

L'inscription règle la question du serveur ; reste à installer l'agent sur les machines sans s'y déplacer.

- **Ansible** (`deploy/ansible`, rôle `trans_dic1_agent`) se connecte aux machines par **SSH** (Linux) ou **WinRM** (Windows) depuis un poste ou un pipeline. Pour chaque machine : vérification de l'empreinte SHA-256 du paquet avant et après la copie, installation seulement si la version diffère, jeton d'inscription utilisé seulement sur une machine jamais inscrite. Le déploiement se fait **par vagues** : un groupe canari, puis 10 % du parc, puis le reste, avec arrêt au premier échec.
- **Pipeline** : des exemples GitLab CI et GitHub Actions construisent le paquet, lancent les tests, vérifient le rôle Ansible, publient, puis déploient après une approbation manuelle. Le jeton d'inscription est une variable masquée du pipeline, jamais écrite dans le dépôt.
- **cloud-init** : une VM créée depuis un modèle télécharge l'agent, vérifie son empreinte, l'installe et s'inscrit à son premier démarrage. Elle **naît supervisée**.

## La topologie : qui dépend de qui

La topologie est un **graphe orienté sans cycle** : un lien « A dépend de B » dit que si B tombe, A devient injoignable (une VM dépend de son hôte, un commutateur d'étage du commutateur de cœur). Elle est saisie à la main, **proposée** par LLDP (accepter crée un lien), posée automatiquement par le connecteur d'hyperviseur (VM vers hôte, déplacé quand la VM migre) et complétée par des **corrélations apprises** (deux équipements qui tombent souvent ensemble, proposés à l'administrateur).

Elle sert à quatre choses :

- **regrouper les alertes** : quand un amont tombe, les alertes de ses avals lui sont rattachées et une seule notification part ;
- **l'analyse d'impact** : « que se passe-t-il si cet équipement s'arrête ? » (tout l'aval, par une requête récursive, en tenant compte d'un éventuel second chemin) ;
- **le diagnostic et la cause racine** : descendre de l'équipement en panne vers son amont ;
- **l'écran Topologie**, qui la dessine.

Le serveur refuse un lien qui fermerait un cycle : dans une boucle, aucun équipement ne serait « en amont ».
