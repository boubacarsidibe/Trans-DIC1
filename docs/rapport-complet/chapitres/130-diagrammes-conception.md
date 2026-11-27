# Les diagrammes de conception

Ce chapitre reprend **tous les diagrammes produits pendant la conception** (dossier
`docs/architecture/diagrams`, format Mermaid), dans l'ordre où ils ont été faits : d'abord les cas
d'utilisation, puis le domaine, les séquences, les activités, les états, les composants, le
déploiement, les données, les vues C4 et les paquets. Ils sont recopiés **sans retouche**, tels
qu'ils sont dans le dépôt : ce chapitre montre la démarche, pas seulement le résultat.

Il faut les lire avec leur date. Les premiers datent du Sprint 0 (octobre 2026) et décrivent une
**cible** ; certains éléments ont changé depuis (par exemple, le collecteur séparé envisagé dans le
modèle de conception est resté un module du serveur, et Zabbix, cité comme source possible, a été
écarté par l'ADR 0002). Le **chapitre 5** donne les diagrammes UML de l'**état implémenté** ; la
comparaison des deux est elle-même un résultat : elle montre ce que la réalisation a confirmé, et ce
qu'elle a corrigé.

| Famille | Fichiers | Statut |
| --- | --- | --- |
| Cas d'utilisation | `01-use-cases/*.mmd` | validés après l'entretien métier (issue #5) |
| Domaine et conception | `02-domain/*.mmd` | cible du Sprint 0, confirmée dans ses grandes lignes |
| Séquences | `03-sequences/*.mmd` | jeu canonique, implémenté |
| Activités et états | `04-activities`, `05-states` | implémentés (états enrichis depuis) |
| Composants, déploiement, paquets | `06`, `07`, `10` | cible, puis état du code |
| Données | `08-data/erd-target.mmd` | cible ; le schéma réel compte 65 migrations |
| C4 | `09-c4/*.mmd` | état du code au 1er novembre 2026 |

Trois fichiers ne sont pas reproduits : `persistence-model-uml.mmd` (le modèle des 60 classes
persistées, large de près de neuf mètres une fois rendu, remplacé ici par les trois diagrammes de
classes lisibles du chapitre 5) et les deux diagrammes de déploiement au format `architecture-beta`,
que la version de Mermaid employée pour ce rapport ne sait plus lire (leur contenu est repris par
`trans-dic1-target.mmd` et par le diagramme de déploiement du chapitre 2).

## Les cas d'utilisation

### Cas d'utilisation de Trans-DIC1 (jeu canonique)

Le diagramme de référence, validé après l'entretien métier. Trois rôles humains liés par **généralisation** : le Lecteur consulte, l'Opérateur NOC hérite de tout ce que fait le Lecteur et traite en plus les alertes et l'inventaire, l'Administrateur hérite du NOC et gère en plus les comptes et les réglages globaux. L'agent Trans-DIC1 et le service de courriel sont des **acteurs secondaires** (des systèmes). Un équipement n'est **pas** un acteur : il ne prend aucune initiative vis-à-vis du système, il est interrogé ou observé. *(Fichier `01-use-cases/trans-dic1-use-cases.mmd`.)*

```mermaid
%% tall
flowchart LR
    LECTEUR["«actor»<br/>Lecteur"]
    NOC["«actor»<br/>Opérateur NOC"]
    ADMIN["«actor»<br/>Administrateur"]
    AGENT["«système externe»<br/>Agent de collecte"]
    EMAIL["«système externe»<br/>Service e-mail"]

    subgraph SYSTEME["«system» Trans-DIC1"]
        direction TB
        UC_AUTH(["S'authentifier"])
        UC_DASHBOARD(["Consulter le tableau de bord"])
        UC_SUPERVISION(["Consulter sites, équipements<br/>et services"])
        UC_METRICS(["Consulter les métriques<br/>et leur historique"])
        UC_VIEW_ALERTS(["Consulter les alertes"])
        UC_ALERTS(["Gérer les alertes"])
        UC_TAKE(["Prendre en charge une alerte"])
        UC_ASSIGN(["Assigner une alerte"])
        UC_RESOLVE(["Résoudre une alerte"])
        UC_ARCHIVE(["Archiver une alerte"])
        UC_DELETE(["Supprimer une alerte"])
        UC_MAINTENANCE(["Gérer les maintenances"])
        UC_REPORT(["Générer un rapport"])
        UC_PREFS(["Configurer ses préférences<br/>de notification"])
        UC_USERS(["Gérer les utilisateurs<br/>et leurs accès"])
        UC_INVENTORY(["Gérer les sites, équipements<br/>et services"])
        UC_COLLECTION(["Configurer la collecte<br/>par site ou équipement"])
        UC_AGENT_CONFIG(["Gérer les agents de collecte"])
        UC_RULES(["Configurer les règles d'alerte"])
        UC_AUTO_RESOLVE(["Configurer la résolution automatique"])
        UC_REPORT_PLAN(["Planifier les rapports"])
        UC_NOTIFICATION_CONFIG(["Configurer les notifications"])
        UC_REGISTER_AGENT(["Enregistrer un agent"])
        UC_SEND_METRICS(["Transmettre les métriques"])
        UC_EVALUATE(["Évaluer les règles d'alerte"])
        UC_UPDATE_ALERT(["Créer ou mettre à jour une alerte"])
        UC_SEND_EMAIL(["Envoyer une notification e-mail"])
    end

    NOC -. "généralisation" .-> LECTEUR
    ADMIN -. "généralisation" .-> NOC

    LECTEUR --- UC_AUTH
    LECTEUR --- UC_DASHBOARD
    LECTEUR --- UC_SUPERVISION
    LECTEUR --- UC_METRICS
    LECTEUR --- UC_VIEW_ALERTS
    NOC --- UC_ALERTS
    NOC --- UC_MAINTENANCE
    NOC --- UC_REPORT
    NOC --- UC_PREFS

    ADMIN --- UC_USERS
    ADMIN --- UC_INVENTORY
    ADMIN --- UC_COLLECTION
    ADMIN --- UC_AGENT_CONFIG
    ADMIN --- UC_RULES
    ADMIN --- UC_AUTO_RESOLVE
    ADMIN --- UC_REPORT_PLAN
    ADMIN --- UC_NOTIFICATION_CONFIG
    ADMIN --- UC_ASSIGN

    UC_ALERTS -. "«include»" .-> UC_VIEW_ALERTS
    UC_TAKE -. "«extend»" .-> UC_ALERTS
    UC_ASSIGN -. "«extend»" .-> UC_ALERTS
    UC_RESOLVE -. "«extend»" .-> UC_ALERTS
    UC_ARCHIVE -. "«extend»" .-> UC_ALERTS
    UC_DELETE -. "«extend»" .-> UC_ALERTS

    NOC --- UC_TAKE
    NOC --- UC_RESOLVE
    NOC --- UC_ARCHIVE
    NOC --- UC_DELETE

    AGENT --- UC_REGISTER_AGENT
    AGENT --- UC_SEND_METRICS
    UC_SEND_METRICS -. "«include»" .-> UC_EVALUATE
    UC_UPDATE_ALERT -. "«extend»" .-> UC_EVALUATE
    UC_SEND_EMAIL -. "«extend»" .-> UC_UPDATE_ALERT

    EMAIL --- UC_SEND_EMAIL
    EMAIL --- UC_REPORT
```

### Vue globale validée

La même frontière vue de haut : neuf objectifs métier (accéder à son compte, consulter la supervision, gérer l'inventaire, traiter les alertes, gérer la collecte, les maintenances, produire les rapports, consulter l'audit, administrer). C'est la version Mermaid du diagramme dessiné à la main du chapitre 3. *(Fichier `01-use-cases/validated-global-use-cases.mmd`.)*

```mermaid
flowchart LR
    reader["Lecteur"]
    noc["Opérateur NOC"]
    admin["Administrateur"]

    reader -. "spécialisé par" .-> noc
    noc -. "spécialisé par" .-> admin

    subgraph system["Frontière du système Trans-DIC1"]
        identity(["Accéder à son compte"])
        observe(["Consulter la supervision"])
        inventory(["Gérer l'inventaire"])
        incidents(["Traiter les alertes"])
        collection(["Gérer la collecte"])
        maintenance(["Gérer les maintenances"])
        reports(["Produire les rapports"])
        audit(["Consulter l'audit autorisé"])
        administration(["Administrer les utilisateurs et paramètres globaux"])
    end

    reader --> identity
    reader --> observe
    noc --> inventory
    noc --> incidents
    noc --> collection
    noc --> maintenance
    noc --> reports
    noc --> audit
    admin --> administration
```

### Cas d'utilisation de la supervision

Le zoom sur l'Opérateur NOC : collecte (SNMP, agent, collecte immédiate), règles, prise en charge, acquittement, résolution, maintenances. *(Fichier `01-use-cases/monitoring-use-cases.mmd`.)*

```mermaid
%% tall
flowchart LR
    noc["Opérateur NOC"]
    admin["Administrateur"]
    noc -. "spécialisé par" .-> admin

    subgraph system["Trans-DIC1 — Supervision et incidents"]
        equipment(["Ajouter ou modifier un équipement"])
        archive(["Archiver un équipement"])
        delete(["Supprimer définitivement un équipement et son historique"])
        snmp(["Configurer la collecte SNMP"])
        agent(["Gérer le cycle de vie des agents"])
        collect(["Déclencher une collecte immédiate"])
        rules(["Configurer les règles et seuils d'alerte"])
        claim(["Prendre ou libérer une alerte"])
        acknowledge(["Acquitter une alerte"])
        resolve(["Résoudre une alerte"])
        severity(["Modifier la sévérité"])
        maintenance(["Planifier une maintenance par site ou équipement"])
        report(["Générer et exporter un rapport PDF"])
        audit(["Consulter l'audit de son périmètre"])
    end

    noc --> equipment
    noc --> archive
    noc --> delete
    noc --> snmp
    noc --> agent
    noc --> collect
    noc --> rules
    noc --> claim
    noc --> acknowledge
    noc --> resolve
    noc --> severity
    noc --> maintenance
    noc --> report
    noc --> audit
```

### Cas d'utilisation de l'administration

Le zoom sur l'Administrateur : utilisateurs et rôles, périmètres par site, notifications, rapports planifiés, audit global, paramètres et conservation. *(Fichier `01-use-cases/administration-use-cases.mmd`.)*

```mermaid
%% tall
flowchart LR
    admin["Administrateur"]

    subgraph system["Trans-DIC1 — Administration globale"]
        users(["Créer, modifier, activer ou désactiver un utilisateur"])
        roles(["Attribuer les rôles"])
        scopes(["Affecter les périmètres par site et équipement"])
        reset(["Réinitialiser le mot de passe d'un utilisateur"])
        notifications(["Configurer les notifications email"])
        schedule(["Planifier les rapports automatiques"])
        recipients(["Choisir les destinataires des rapports"])
        assignment(["Assigner une alerte à plusieurs NOC"])
        fullAudit(["Consulter l'intégralité du journal d'audit"])
    end

    admin --> users
    admin --> roles
    admin --> scopes
    admin --> reset
    admin --> notifications
    admin --> schedule
    admin --> recipients
    admin --> assignment
    admin --> fullAudit
```

## Le domaine et la conception

### Modèle conceptuel du domaine

Les objets du métier **sans aucune technique** (pas de JPA, pas de HTTP) : site, équipement, service supervisé, métrique, règle, alerte, notification, rapport, utilisateur, audit. Les multiplicités sont portées aux deux extrémités ; la seule **composition** est celle du service supervisé, qui n'existe pas sans son équipement. Les opérations sont des verbes métier (`prendreEnCharge`, `resoudre`), pas des accesseurs. *(Fichier `02-domain/domain-overview.mmd`.)*

```mermaid
%% tall
classDiagram
    direction LR

    class Site {
        +SiteId id
        +String code
        +String nom
    }

    class Equipement {
        +EquipementId id
        +String nom
        +AdresseGestion adresse
        +TypeEquipement type
        +EtatSupervision etat
        +activerSupervision()
        +desactiverSupervision()
    }

    class ServiceSupervise {
        +ServiceId id
        +String nom
        +String protocole
        +int port
    }

    class Metrique {
        +MetriqueId id
        +TypeMetrique type
        +Decimal valeur
        +String unite
        +Instant collecteeA
    }

    class RegleAlerte {
        +RegleId id
        +TypeMetrique typeMetrique
        +OperateurComparaison operateur
        +Decimal seuil
        +Duration dureeConfirmation
        +bool active
        +evaluer(Metrique)
        +modifierSeuil(Decimal)
    }

    class Alerte {
        +AlerteId id
        +Severite severite
        +EtatAlerte etat
        +Instant ouverteA
        +Instant acquitteeA
        +Instant resolueA
        +acquitter(Utilisateur)
        +resoudre(Utilisateur)
    }

    class Notification {
        +NotificationId id
        +CanalNotification canal
        +EtatLivraison etat
        +int tentatives
        +Instant envoyeeA
        +marquerEnvoyee()
        +marquerEchec()
    }

    class Rapport {
        +RapportId id
        +TypeRapport type
        +Periode periode
        +Instant genereA
        +generer()
    }

    class Utilisateur {
        +UtilisateurId id
        +String nomUtilisateur
        +RoleUtilisateur role
        +bool actif
        +changerRole(RoleUtilisateur)
    }

    class EntreeAudit {
        +AuditId id
        +String action
        +Instant horodatage
        +String correlationId
    }

    class TypeEquipement {
        <<enumeration>>
        SERVEUR
        ROUTEUR
        SWITCH
        MACHINE_VIRTUELLE
        POINT_ACCES_WIFI
    }

    class EtatAlerte {
        <<enumeration>>
        OUVERTE
        ACQUITTEE
        RESOLUE
    }

    class RoleUtilisateur {
        <<enumeration>>
        ADMIN
        NOC_OPERATOR
        VIEWER
    }

    Site "1" --> "0..*" Equipement : regroupe
    Equipement "1" *-- "0..*" ServiceSupervise : héberge
    Equipement "1" --> "0..*" Metrique : produit
    Equipement "0..*" --> "0..*" RegleAlerte : est surveillé par
    Equipement "1" --> "0..*" Alerte : concerne
    RegleAlerte "1" --> "0..*" Alerte : déclenche
    Alerte "1" --> "0..*" Notification : provoque
    Utilisateur "0..1" --> "0..*" Alerte : acquitte
    Utilisateur "0..1" --> "0..*" Alerte : résout
    Utilisateur "0..1" --> "0..*" EntreeAudit : auteur
    Rapport "0..*" --> "0..*" Equipement : synthétise
    Equipement --> TypeEquipement
    Alerte --> EtatAlerte
    Utilisateur --> RoleUtilisateur
```

### Modèle de conception : boundary, contrôle, entité, ports

La traduction du domaine en conception : classes **frontière** (contrôleurs), **contrôle** (services applicatifs), **entités**, et **ports** que réalisent des adaptateurs (SNMP, agent, courriel). L'idée — le domaine ne connaît ni Spring ni SNMP — a été conservée : c'est elle qui explique les ports `MetricHistory`, `SnmpClient`, `HypervisorSource` ou `NotificationSender` du code actuel. *(Fichier `02-domain/design-model.mmd`.)*

```mermaid
%% tall
classDiagram
    direction LR

    class MonitoringController {
        <<boundary>>
        +consulterMetriques()
    }
    class AlertController {
        <<boundary>>
        +listerAlertes()
        +acquitter()
        +resoudre()
    }
    class CollectionScheduler {
        <<boundary>>
        +declencherCollecte()
    }
    class CollectionApplicationService {
        <<application service>>
        +collecter(EquipementId)
    }
    class AlertApplicationService {
        <<application service>>
        +evaluer(Metrique)
        +acquitter(AlerteId, UtilisateurId)
        +resoudre(AlerteId, UtilisateurId)
    }
    class NotificationApplicationService {
        <<application service>>
        +notifier(AlerteId)
    }
    class Alerte {
        <<aggregate root>>
        +acquitter(Utilisateur)
        +resoudre(Utilisateur)
    }
    class RegleAlerte {
        <<aggregate root>>
        +evaluer(Metrique)
    }
    class Metrique {
        <<entity>>
    }
    class AlertRepository {
        <<interface>>
        +findActiveByOccurrence()
        +save(Alerte)
    }
    class MetricRepository {
        <<interface>>
        +save(Metrique)
        +findByEquipmentAndPeriod()
    }
    class CollectionPort {
        <<interface>>
        +collecter(Equipement)
    }
    class NotificationPort {
        <<interface>>
        +envoyer(Notification)
    }
    class JpaAlertRepository {
        <<infrastructure>>
    }
    class JpaMetricRepository {
        <<infrastructure>>
    }
    class SnmpCollectionAdapter {
        <<infrastructure>>
    }
    class ZabbixCollectionAdapter {
        <<infrastructure>>
    }
    class SimulatedCollectionAdapter {
        <<infrastructure>>
    }
    class SmtpNotificationAdapter {
        <<infrastructure>>
    }
    class AuditPort {
        <<interface>>
        +enregistrer(ActionAudit)
    }

    MonitoringController ..> CollectionApplicationService
    AlertController ..> AlertApplicationService
    CollectionScheduler ..> CollectionApplicationService
    CollectionApplicationService ..> CollectionPort
    CollectionApplicationService ..> MetricRepository
    CollectionApplicationService ..> AlertApplicationService
    AlertApplicationService ..> Alerte
    AlertApplicationService ..> RegleAlerte
    AlertApplicationService ..> AlertRepository
    AlertApplicationService ..> NotificationApplicationService
    AlertApplicationService ..> AuditPort
    NotificationApplicationService ..> NotificationPort
    JpaAlertRepository ..|> AlertRepository
    JpaMetricRepository ..|> MetricRepository
    SnmpCollectionAdapter ..|> CollectionPort
    ZabbixCollectionAdapter ..|> CollectionPort
    SimulatedCollectionAdapter ..|> CollectionPort
    SmtpNotificationAdapter ..|> NotificationPort
```

## Les séquences

### Collecte puis évaluation des alertes

Le scénario central : le planificateur déclenche la collecte (agent ou SNMP selon la configuration), les mesures sont validées et enregistrées, puis les règles sont évaluées ; une alerte est ouverte ou mise à jour, et la notification part si aucune maintenance n'est en cours. Les fragments `alt` et `opt` montrent les branches (échec de collecte, retour à la normale). *(Fichier `03-sequences/collection-and-alert.mmd`.)*

```mermaid
%% tall
sequenceDiagram
    autonumber
    participant P as Planificateur
    participant C as Configuration de collecte
    participant O as Orchestrateur de collecte
    participant A as Agent de collecte
    participant S as Équipement SNMP
    participant DB as Base de données
    participant M as Moteur d'alertes
    participant N as Service de notification
    participant E as Serveur e-mail

    P->>C: Rechercher les collectes arrivées à échéance
    C-->>P: Configurations actives

    loop Pour chaque configuration
        P->>O: Exécuter la collecte(configuration)
        alt Mode AGENT
            Note over O,A: ADR-0006 : l'agent pousse ses valeurs vers la passerelle,<br/>le backend n'ouvre aucune connexion vers le serveur
            A-->>O: Valeurs reçues, horodatage et qualité
        else Mode SNMP
            O->>S: GET des OID configurés
            S-->>O: Valeurs SNMP
        end

        alt Collecte réussie
            O->>O: Valider et normaliser les valeurs
            O->>DB: Enregistrer les métriques
            O->>M: Évaluer les nouvelles métriques
            M->>DB: Lire règles, historique, alerte et maintenance
            DB-->>M: Contexte d'évaluation

            alt Dépassement confirmé
                M->>DB: Créer ou mettre à jour l'alerte
                M->>DB: Ajouter un événement d'alerte
                opt Aucune maintenance active
                    M->>N: Demander les notifications
                    N->>DB: Lire destinataires et préférences
                    N->>E: Envoyer les e-mails
                    E-->>N: Résultat de l'envoi
                    N->>DB: Enregistrer les tentatives
                end
            else Retour normal avec alerte active
                opt Résolution automatique activée
                    M->>DB: Marquer l'alerte comme résolue
                    M->>DB: Ajouter un événement de résolution
                    M->>N: Notifier le retour à la normale
                end
            end
        else Échec de collecte
            O->>DB: Enregistrer l'échec
            loop Jusqu'au nombre maximal de tentatives
                O->>O: Relancer la collecte
            end
            O->>M: Signaler l'échec définitif
            M->>DB: Créer ou actualiser l'alerte technique
        end

        O->>C: Mettre à jour la prochaine exécution
    end
```

### Prise en charge, assignation et résolution

Deux chemins vers le même résultat : un NOC **prend** l'alerte lui-même (verrou en base, conflit si quelqu'un l'a prise avant), ou un administrateur l'**assigne**. Chaque transition écrit un événement d'historique et une ligne d'audit. *(Fichier `03-sequences/alert-handling.mmd`.)*

```mermaid
%% tall
sequenceDiagram
    autonumber
    actor NOC as Opérateur NOC
    actor ADMIN as Administrateur
    participant UI as Interface Web
    participant API as API Alertes
    participant DOM as Service métier Alertes
    participant DB as Base de données
    participant NOTIF as Service de notification
    participant AUDIT as Service d'audit

    NOC->>UI: Consulter les alertes
    UI->>API: GET /alertes
    API->>DB: Rechercher les alertes autorisées
    DB-->>API: Liste des alertes
    API-->>UI: Alertes
    UI-->>NOC: Afficher les alertes

    alt Prise en charge par le NOC
        NOC->>UI: Prendre en charge l'alerte
        UI->>API: POST /alertes/{id}/prise-en-charge
        API->>DOM: Prendre en charge(alerte, NOC)
        DOM->>DB: Verrouiller et vérifier l'affectation
        alt Alerte disponible
            DOM->>DB: Créer l'affectation
            DOM->>DB: Ajouter l'événement
            DOM->>AUDIT: Journaliser l'action
            DOM-->>API: Prise en charge confirmée
            API-->>UI: Succès
        else Déjà affectée
            DOM-->>API: Conflit d'affectation
            API-->>UI: Alerte déjà prise en charge
        end
    else Assignation par l'administrateur
        ADMIN->>UI: Choisir un NOC
        UI->>API: POST /alertes/{id}/assignation
        API->>DOM: Assigner(alerte, NOC sélectionné)
        DOM->>DB: Terminer l'ancienne affectation active
        DOM->>DB: Créer la nouvelle affectation
        DOM->>DB: Ajouter l'événement
        DOM->>NOTIF: Notifier le NOC assigné
        DOM->>AUDIT: Journaliser l'assignation
        DOM-->>API: Assignation confirmée
        API-->>UI: Succès
    end

    NOC->>UI: Résoudre l'alerte
    UI->>API: POST /alertes/{id}/resolution
    API->>DOM: Résoudre(alerte, commentaire)
    DOM->>DB: Modifier l'état en RESOLUE
    DOM->>DB: Terminer l'affectation active
    DOM->>DB: Ajouter l'événement de résolution
    DOM->>NOTIF: Notifier la résolution
    DOM->>AUDIT: Journaliser la résolution
    DOM-->>API: Alerte résolue
    API-->>UI: Confirmation
```

### Connexion et renouvellement du jeton (ADR 0005)

Jeton d'accès de 15 minutes gardé en mémoire par le navigateur, jeton de renouvellement dans un cookie `HttpOnly` ; chaque renouvellement **remplace** le jeton (rotation), et la réutilisation d'un ancien jeton révoque toute la famille de sessions : c'est la parade au vol de cookie. Le cours du chapitre 8 détaille le mécanisme. *(Fichier `03-sequences/token-refresh.mmd`.)*

```mermaid
%% tall
sequenceDiagram
    autonumber
    participant W as Application web
    participant A as API
    participant S as Sessions utilisateur
    participant U as Audit

    Note over W,A: ADR-0005 — jeton d'accès en mémoire, jeton de renouvellement en cookie HttpOnly

    W->>A: Connexion (identifiants)
    A->>S: Créer la session (hash du jeton, famille)
    A-->>W: Jeton d'accès 15 min (corps) + cookie de renouvellement

    loop Jeton d'accès expiré ou page rechargée
        W->>A: Renouveler (cookie, vérification de l'origine)
        A->>S: Rechercher le hash du jeton présenté
        alt Jeton valide et non remplacé
            A->>S: Marquer remplacé, créer le jeton suivant (même famille)
            A-->>W: Nouveau jeton d'accès + nouveau cookie
        else Jeton déjà remplacé (réutilisation)
            A->>S: Révoquer toute la famille
            A->>U: Journaliser la réutilisation détectée
            A-->>W: 401, reconnexion requise
        else Jeton expiré (plus de 8 h) ou révoqué
            A-->>W: 401, reconnexion requise
        end
    end

    W->>A: Déconnexion
    A->>S: Révoquer la famille
    A-->>W: Effacer le cookie
```

### Mesure, métrique, alerte notifiée (première version)

Première version du scénario central, conservée pour la traçabilité : on y voit la déduplication (une seule alerte active par occurrence) avant l'existence des incidents. *(Fichier `03-sequences/collect-measure-and-open-alert.mmd`.)*

```mermaid
sequenceDiagram
    actor Scheduler as Planificateur
    participant Collection as Service de collecte
    participant Adapter as Adaptateur Zabbix/SNMP
    participant Source as Équipement ou Zabbix
    participant Metrics as Dépôt de métriques
    participant Alerting as Service d'alertes
    participant Alerts as Dépôt d'alertes
    participant Notify as Service de notification

    Scheduler->>Collection: déclencherCollecte()
    Collection->>Adapter: collecter(équipement)
    Adapter->>Source: lire observations autorisées
    Source-->>Adapter: observations brutes
    Adapter-->>Collection: métriques normalisées

    loop Pour chaque métrique valide
        Collection->>Metrics: enregistrer(métrique UTC)
        Collection->>Alerting: évaluer(métrique)
        Alerting->>Alerts: rechercher alerte active de même occurrence
        alt Seuil confirmé et aucune alerte active
            Alerting->>Alerts: enregistrer alerte OUVERTE
            Alerting->>Notify: notifier(alerte)
        else Incident continu déjà représenté
            Alerting->>Alerts: mettre à jour dernière observation
        else Seuil non dépassé
            Alerting-->>Collection: aucune alerte
        end
    end

    Note over Collection,Notify: Les secrets et la topologie inutile ne sont jamais journalisés.
```

### Acquitter puis résoudre (première version)

Où se trouvent l'autorisation, l'invariant de transition, la persistance et l'audit lors de l'acquittement puis de la résolution. *(Fichier `03-sequences/acknowledge-and-resolve-alert.mmd`.)*

```mermaid
sequenceDiagram
    actor Operator as Opérateur NOC
    participant UI as Interface React
    participant API as AlertController
    participant Auth as Autorisation
    participant Service as AlertApplicationService
    participant Alert as Alerte
    participant Repo as AlertRepository
    participant Audit as AuditPort

    Operator->>UI: choisir « Acquitter »
    UI->>API: acquitter(alerteId, jeton)
    API->>Auth: vérifier rôle et identité
    alt Autorisé
        API->>Service: acquitter(alerteId, utilisateurId)
        Service->>Repo: charger(alerteId)
        Repo-->>Service: alerte
        Service->>Alert: acquitter(utilisateur, instant)
        alt Transition valide : OUVERTE vers ACQUITTEE
            Service->>Repo: enregistrer(alerte)
            Service->>Audit: tracer acquittement
            Service-->>API: alerte ACQUITTEE
            API-->>UI: succès
        else État incompatible
            Service-->>API: erreur métier de transition
            API-->>UI: conflit
        end
    else Interdit
        Auth-->>API: accès refusé
        API-->>UI: erreur 403
    end

    Operator->>UI: choisir « Résoudre »
    UI->>API: résoudre(alerteId, jeton)
    API->>Service: résoudre(alerteId, utilisateurId)
    Service->>Alert: résoudre(utilisateur, instant)
    Service->>Repo: enregistrer(alerte)
    Service->>Audit: tracer résolution
    Service-->>UI: alerte RESOLUE
```

## Les activités et les états

### Activité : un cycle de collecte

Le cycle planifié avec ses décisions : intervalle configurable par équipement, reprises en cas d'échec, alerte technique après épuisement des tentatives, maintenance qui coupe les notifications sans couper l'enregistrement, résolution automatique au retour à la normale. *(Fichier `04-activities/metric-collection.mmd`.)*

```mermaid
%% tall
flowchart TD
    START((Début))
    LOAD["Charger les configurations<br/>de collecte actives"]
    DUE{"Une collecte<br/>est-elle arrivée à échéance ?"}
    WAIT["Attendre la prochaine<br/>échéance planifiée"]
    MODE{"Mode de collecte"}
    AGENT["Interroger l'agent de collecte"]
    SNMP["Exécuter la requête SNMP"]
    RESULT{"Collecte réussie ?"}
    FAILURE["Enregistrer l'échec"]
    RETRY{"Tentatives restantes ?"}
    TECH_ALERT["Créer ou mettre à jour<br/>une alerte technique"]
    NORMALIZE["Valider et normaliser<br/>les valeurs"]
    SAVE["Enregistrer les métriques"]
    EVALUATE["Évaluer les règles applicables"]
    EXCEEDED{"Seuil dépassé pendant<br/>la durée configurée ?"}
    UPSERT_ALERT["Créer ou mettre à jour l'alerte"]
    MAINTENANCE{"Maintenance active ?"}
    SUPPRESS["Journaliser l'alerte<br/>sans notification"]
    NOTIFY["Envoyer les notifications e-mail"]
    ACTIVE_ALERT{"Une alerte active existe ?"}
    AUTO_RESOLVE{"Résolution automatique<br/>activée ?"}
    RESOLVE["Résoudre automatiquement l'alerte"]
    RESOLUTION_EMAIL["Notifier le retour à la normale"]
    NEXT["Calculer la prochaine exécution<br/>selon l'intervalle configuré"]

    START --> LOAD
    LOAD --> DUE
    DUE -- Non --> WAIT
    WAIT --> LOAD
    DUE -- Oui --> MODE
    MODE -- AGENT --> AGENT
    MODE -- SNMP --> SNMP
    AGENT --> RESULT
    SNMP --> RESULT
    RESULT -- Non --> FAILURE
    FAILURE --> RETRY
    RETRY -- Oui --> MODE
    RETRY -- Non --> TECH_ALERT
    TECH_ALERT --> NEXT
    RESULT -- Oui --> NORMALIZE
    NORMALIZE --> SAVE
    SAVE --> EVALUATE
    EVALUATE --> EXCEEDED
    EXCEEDED -- Oui --> UPSERT_ALERT
    UPSERT_ALERT --> MAINTENANCE
    MAINTENANCE -- Oui --> SUPPRESS
    MAINTENANCE -- Non --> NOTIFY
    SUPPRESS --> NEXT
    NOTIFY --> NEXT
    EXCEEDED -- Non --> ACTIVE_ALERT
    ACTIVE_ALERT -- Non --> NEXT
    ACTIVE_ALERT -- Oui --> AUTO_RESOLVE
    AUTO_RESOLVE -- Non --> NEXT
    AUTO_RESOLVE -- Oui --> RESOLVE
    RESOLVE --> RESOLUTION_EMAIL
    RESOLUTION_EMAIL --> NEXT
    NEXT --> LOAD
```

### Activité : de la collecte à la clôture

Le processus complet du point de vue de l'exploitation : collecte, validation, seuil, déduplication, notification, prise en charge, clôture. *(Fichier `04-activities/incident-lifecycle.mmd`.)*

```mermaid
%% tall
flowchart TD
    start((Début de collecte)) --> read[Interroger une source autorisée]
    read --> reachable{Source joignable ?}
    reachable -- Non --> observe[Tracer l'échec sans secret]
    observe --> retry{Reprise autorisée ?}
    retry -- Oui --> read
    retry -- Non --> finish((Fin du cycle))

    reachable -- Oui --> normalize[Normaliser et horodater en UTC]
    normalize --> valid{Métrique valide ?}
    valid -- Non --> reject[Rejeter et tracer la cause assainie]
    reject --> finish
    valid -- Oui --> persist[Persister la métrique]
    persist --> threshold{Seuil dépassé pendant la durée requise ?}
    threshold -- Non --> finish
    threshold -- Oui --> duplicate{Alerte active pour la même occurrence ?}
    duplicate -- Oui --> update[Mettre à jour l'observation de l'incident]
    update --> finish
    duplicate -- Non --> open[Ouvrir l'alerte]
    open --> notify[Créer et envoyer la notification]
    notify --> wait[Attendre la prise en charge]
    wait --> acknowledge[Acquitter avec auteur et date]
    acknowledge --> restored{Retour à la normale confirmé ?}
    restored -- Non --> wait
    restored -- Oui --> resolve[Résoudre avec auteur et date]
    resolve --> audit[Conserver la piste d'audit]
    audit --> finish
```

### États d'une alerte (jeu canonique)

`OUVERTE` → `PRISE_EN_CHARGE` → `RESOLUE` → `ARCHIVEE`, avec la suppression logique. Dans le code, les états s'appellent `OPEN`, `IN_PROGRESS`, `RESOLVED` ; l'acquittement est devenu un événement d'historique plutôt qu'un état, ce qui évite une transition sans effet métier. *(Fichier `05-states/alert-lifecycle.mmd`.)*

```mermaid
stateDiagram-v2
    [*] --> OUVERTE : seuil confirmé ou panne détectée
    OUVERTE --> PRISE_EN_CHARGE : prise en charge par un NOC
    OUVERTE --> PRISE_EN_CHARGE : assignation par un administrateur
    OUVERTE --> RESOLUE : résolution manuelle directe
    OUVERTE --> RESOLUE : retour normal automatique
    PRISE_EN_CHARGE --> PRISE_EN_CHARGE : réassignation
    PRISE_EN_CHARGE --> RESOLUE : résolution manuelle
    PRISE_EN_CHARGE --> RESOLUE : retour normal automatique
    RESOLUE --> OUVERTE : nouvelle anomalie avant archivage
    RESOLUE --> ARCHIVEE : archivage
    OUVERTE --> SUPPRIMEE : suppression autorisée
    PRISE_EN_CHARGE --> SUPPRIMEE : suppression autorisée
    RESOLUE --> SUPPRIMEE : suppression autorisée
    ARCHIVEE --> SUPPRIMEE : suppression autorisée
    SUPPRIMEE --> [*]

    note right of OUVERTE
        Sévérité indépendante de l'état :
        INFO, AVERTISSEMENT ou CRITIQUE.
    end note

    note right of RESOLUE
        Résolution manuelle : NOC ou Administrateur.
        Résolution automatique : si elle est activée
        par l'Administrateur.
    end note
```

### États d'une alerte (première version)

La version initiale, avec un état `ACQUITTEE` séparé, abandonné ensuite pour la raison ci-dessus. *(Fichier `05-states/alert-state.mmd`.)*

```mermaid
stateDiagram-v2
    [*] --> Ouverte : seuil confirmé / ouvrir()
    Ouverte --> Acquittee : acquitter(opérateur)
    Ouverte --> Resolue : résoudre(opérateur) [résolution directe autorisée]
    Acquittee --> Resolue : résoudre(opérateur)
    Resolue --> [*]

    note right of Ouverte
      Une seule alerte non résolue
      par équipement, règle et occurrence.
    end note

    note right of Resolue
      État terminal dans le modèle actuel.
      Une réapparition crée une nouvelle occurrence.
    end note
```

## Les composants, le déploiement et les paquets

### Composants cibles

Les blocs et leurs interfaces sans dépendance à Zabbix : interface web, API, collecte, alertes, notifications, base, agent, équipements SNMP, serveur de courriel. *(Fichier `06-components/target-components.mmd`.)*

```mermaid
flowchart LR
    WEB["«component»<br/>Application Web"]

    subgraph BACKEND["Plateforme centrale Trans-DIC1"]
        API["«component»<br/>API"]
        AUTH["«component»<br/>Identité et accès"]
        INVENTORY["«component»<br/>Inventaire"]
        CONFIG["«component»<br/>Configuration de collecte"]
        MONITORING["«component»<br/>Supervision et métriques"]
        ALERTS["«component»<br/>Alertes et maintenance"]
        REPORTS["«component»<br/>Rapports"]
        NOTIFICATIONS["«component»<br/>Notifications"]
        AUDIT["«component»<br/>Audit"]
        SCHEDULER["«component»<br/>Planificateur"]
        COLLECTOR["«component»<br/>Orchestrateur de collecte"]
        SNMP_ADAPTER["«component»<br/>Adaptateur SNMP"]
        AGENT_API["«component»<br/>Passerelle des agents"]
    end

    AGENT["«component externe»<br/>Agent Trans-DIC1"]
    SNMP_DEVICE["«endpoint externe»<br/>Équipement SNMP"]
    SMTP["«service externe»<br/>Serveur e-mail"]
    DATABASE[("«database»<br/>Base de données")]
    FILES[("«storage»<br/>Stockage des rapports")]

    WEB --> API
    API --> AUTH
    API --> INVENTORY
    API --> CONFIG
    API --> MONITORING
    API --> ALERTS
    API --> REPORTS
    SCHEDULER --> CONFIG
    SCHEDULER --> COLLECTOR
    COLLECTOR --> AGENT_API
    COLLECTOR --> SNMP_ADAPTER
    AGENT -->|HTTPS, jeton d'agent| AGENT_API
    SNMP_ADAPTER --> SNMP_DEVICE
    COLLECTOR --> MONITORING
    MONITORING --> ALERTS
    ALERTS --> NOTIFICATIONS
    REPORTS --> NOTIFICATIONS
    NOTIFICATIONS --> SMTP
    AUTH --> DATABASE
    INVENTORY --> DATABASE
    CONFIG --> DATABASE
    MONITORING --> DATABASE
    ALERTS --> DATABASE
    REPORTS --> DATABASE
    NOTIFICATIONS --> DATABASE
    AUDIT --> DATABASE
    REPORTS --> FILES
    AUTH --> AUDIT
    INVENTORY --> AUDIT
    CONFIG --> AUDIT
    ALERTS --> AUDIT
    REPORTS --> AUDIT
```

### Composants (première version)

La première décomposition, avec les protocoles majeurs sur les liens. *(Fichier `06-components/components.mmd`.)*

```mermaid
flowchart LR
    users["Administrateur / NOC / Lecteur"]
    sources["Équipements réseau et serveurs"]
    zabbix["Zabbix Agent"]
    smtp["Service SMTP"]

    subgraph transdic["Système Trans-DIC1"]
        web["Interface web React"]
        api["API Spring Boot\nREST + contrôle d'accès"]
        inventory["Composant Inventaire"]
        monitoring["Composant Collecte & Métriques"]
        alerting["Composant Alertes"]
        notification["Composant Notifications"]
        reporting["Composant Rapports"]
        audit["Composant Audit"]
        db[("PostgreSQL")]
    end

    users -->|HTTPS| web
    web -->|REST JSON / SSE cible| api
    api --> inventory
    api --> monitoring
    api --> alerting
    api --> reporting
    inventory -->|SQL via JPA| db
    monitoring -->|SQL via JPA| db
    alerting -->|SQL via JPA| db
    notification -->|SQL via JPA| db
    reporting -->|SQL via JPA| db
    audit -->|SQL via JPA| db
    monitoring -->|port 10050 cible| zabbix
    monitoring -->|SNMPv3 cible| sources
    alerting --> notification
    notification -->|SMTP cible| smtp
```

### Déploiement cible

Le serveur de supervision (Nginx, application, PostgreSQL), les agents sur les serveurs supervisés qui **poussent** leurs mesures en HTTPS, les équipements interrogés en SNMP, le serveur de courriel. C'est ce qui a été réalisé, enrichi depuis des récepteurs syslog, traps et NetFlow (chapitre 2). *(Fichier `07-deployment/trans-dic1-target.mmd`.)*

```mermaid
flowchart TB
    subgraph CLIENT["«device» Poste Administrateur ou NOC"]
        BROWSER["«executionEnvironment»<br/>Navigateur Web"]
    end

    subgraph CENTRAL["«node» Serveur central Trans-DIC1"]
        FRONTEND["«artifact»<br/>Application Web"]
        API["«artifact»<br/>API Backend"]
        WORKER["«artifact»<br/>Workers de collecte"]
        SCHEDULER["«artifact»<br/>Planificateur"]
    end

    subgraph DATA["«node» Serveur de données"]
        DATABASE[("«database»<br/>Base de données")]
        REPORT_STORAGE[("«storage»<br/>Rapports générés")]
    end

    subgraph SITE["«node» Site supervisé 1..*"]
        subgraph HOST["«device» Serveur compatible"]
            AGENT["«artifact»<br/>Agent Trans-DIC1"]
        end
        SNMP_DEVICE["«device»<br/>Équipement réseau SNMP"]
    end

    SMTP["«node externe»<br/>Serveur e-mail"]

    BROWSER -- HTTPS --> FRONTEND
    FRONTEND -- "HTTPS / API REST" --> API
    API -- TLS --> DATABASE
    API --> REPORT_STORAGE
    SCHEDULER --> WORKER
    WORKER -- TLS --> DATABASE
    WORKER -- SNMPv3 --> SNMP_DEVICE
    AGENT -- "Métriques et heartbeat (HTTPS, sortant)" --> API
    API -- "SMTP/TLS" --> SMTP
```

### Paquets et dépendances

Les paquets fonctionnels et techniques et le sens autorisé des dépendances. Ce diagramme est devenu exécutable : ses règles sont les tests ArchUnit qui font échouer la construction quand un module en appelle un autre sans en avoir le droit. *(Fichier `10-packages/packages.mmd`.)*

```mermaid
flowchart LR
    PRESENTATION["«package»<br/>Présentation"]
    IDENTITY["«package»<br/>Identité et accès"]
    INVENTORY["«package»<br/>Inventaire et collecte"]
    ALERTS["«package»<br/>Alertes et maintenance"]
    REPORTS["«package»<br/>Notifications et rapports"]
    AUDIT["«package»<br/>Audit"]
    INFRA["«package»<br/>Infrastructure"]

    PRESENTATION -. "«import»" .-> IDENTITY
    PRESENTATION -. "«import»" .-> INVENTORY
    PRESENTATION -. "«import»" .-> ALERTS
    PRESENTATION -. "«import»" .-> REPORTS
    INVENTORY -. "«access»" .-> IDENTITY
    ALERTS -. "«import»" .-> INVENTORY
    ALERTS -. "«access»" .-> IDENTITY
    REPORTS -. "«import»" .-> INVENTORY
    REPORTS -. "«import»" .-> ALERTS
    REPORTS -. "«access»" .-> IDENTITY
    IDENTITY -. "«import»" .-> AUDIT
    INVENTORY -. "«import»" .-> AUDIT
    ALERTS -. "«import»" .-> AUDIT
    REPORTS -. "«import»" .-> AUDIT
    INFRA -. "«realize»" .-> IDENTITY
    INFRA -. "«realize»" .-> INVENTORY
    INFRA -. "«realize»" .-> ALERTS
    INFRA -. "«realize»" .-> REPORTS
    INFRA -. "«realize»" .-> AUDIT
```

## Les données

### Modèle entité-association cible

Les tables, clés et cardinalités minimales qui devaient porter les cas d'utilisation. Le schéma réel, construit par 65 migrations Flyway, en est une extension : mêmes tables centrales (`site`, `equipment`, `metric`, `alert_rule`, `alert`, `notification`, `app_user`, `audit_entry`), auxquelles se sont ajoutées incidents, astreinte, flux, événements, sécurité, page de statut. *(Fichier `08-data/erd-target.mmd`.)*

```mermaid
%% tall
erDiagram
    SITES ||--o{ EQUIPMENTS : regroupe
    EQUIPMENTS ||--o{ SUPERVISED_SERVICES : heberge
    EQUIPMENTS ||--o{ METRICS : produit
    EQUIPMENTS ||--o{ EQUIPMENT_ALERT_RULES : affecte
    ALERT_RULES ||--o{ EQUIPMENT_ALERT_RULES : configure
    EQUIPMENTS ||--o{ ALERTS : concerne
    ALERT_RULES ||--o{ ALERTS : declenche
    ALERTS ||--o{ NOTIFICATIONS : provoque
    USERS o|--o{ ALERTS : acquitte
    USERS o|--o{ ALERTS : resout
    USERS o|--o{ AUDIT_ENTRIES : effectue

    SITES {
        uuid id PK
        varchar code UK
        varchar name
    }
    EQUIPMENTS {
        uuid id PK
        uuid site_id FK
        varchar name
        varchar management_address
        varchar type
        boolean monitoring_enabled
    }
    SUPERVISED_SERVICES {
        uuid id PK
        uuid equipment_id FK
        varchar name
        varchar protocol
        int port
    }
    METRICS {
        uuid id PK
        uuid equipment_id FK
        varchar metric_type
        decimal value
        varchar unit
        timestamp collected_at
    }
    ALERT_RULES {
        uuid id PK
        varchar metric_type
        varchar comparison_operator
        decimal threshold
        varchar unit
        bigint confirmation_seconds
        boolean active
    }
    EQUIPMENT_ALERT_RULES {
        uuid equipment_id PK, FK
        uuid alert_rule_id PK, FK
    }
    ALERTS {
        uuid id PK
        uuid equipment_id FK
        uuid alert_rule_id FK
        uuid acknowledged_by FK
        uuid resolved_by FK
        varchar severity
        varchar status
        varchar occurrence_key UK
        timestamp raised_at
        timestamp acknowledged_at
        timestamp resolved_at
    }
    NOTIFICATIONS {
        uuid id PK
        uuid alert_id FK
        varchar channel
        varchar delivery_status
        int attempt_count
        timestamp sent_at
    }
    USERS {
        uuid id PK
        varchar username UK
        varchar password_hash
        varchar role
        boolean active
    }
    AUDIT_ENTRIES {
        uuid id PK
        uuid actor_id FK
        varchar action
        varchar target_type
        uuid target_id
        varchar correlation_id
        timestamp occurred_at
    }
```

## Les vues C4

### C4, niveau 1 : le contexte

Qui utilise le système et avec quels systèmes il échange : personnes du CRI, équipements, serveurs avec agent, messagerie, annuaire, hyperviseur. *(Fichier `09-c4/context.mmd`.)*

```mermaid
C4Context
    title Contexte système Trans-DIC1

    Person(admin, "Administrateur", "Gère inventaire, utilisateurs, règles, canaux et découverte")
    Person(operator, "Opérateur NOC", "Surveille, prend en charge et résout les alertes, importe l'inventaire")
    Person(viewer, "Lecteur", "Consulte l'état, les métriques, les alertes et les rapports")

    System(transdic, "Trans-DIC1", "Supervision centralisée des infrastructures réseau et serveurs de l'EPT")
    System_Ext(devices, "Équipements réseau", "Routeurs, commutateurs, bornes Wi-Fi interrogés en SNMP v2c/v3")
    System_Ext(servers, "Serveurs supervisés", "Portent l'agent Trans-DIC1, qui envoie CPU, mémoire, disque et disponibilité")
    System_Ext(smtp, "Service SMTP du CRI", "Acheminement des e-mails d'alerte et des rapports")
    System_Ext(chat, "Teams, Slack, webhooks", "Canaux de notification des équipes")

    Rel(admin, transdic, "Administre et consulte", "HTTPS")
    Rel(operator, transdic, "Supervise et traite les alertes", "HTTPS")
    Rel(viewer, transdic, "Consulte", "HTTPS")
    Rel(transdic, devices, "Interroge et découvre", "SNMP, UDP 161")
    Rel(servers, transdic, "Envoie ses mesures avec son jeton", "HTTPS")
    Rel(transdic, smtp, "Envoie les notifications", "SMTP")
    Rel(transdic, chat, "Publie les notifications", "HTTPS")
```

### C4, niveau 2 : les conteneurs

Les unités déployées, celles de `docker-compose.prod.yml` : Nginx et l'interface, le serveur Spring Boot, PostgreSQL, la sauvegarde, et l'agent sur les machines supervisées. *(Fichier `09-c4/containers.mmd`.)*

```mermaid
%% tall
C4Container
    title Conteneurs de Trans-DIC1 (docker-compose.prod.yml)

    Person(user, "Utilisateur EPT", "Administrateur, opérateur NOC ou lecteur")
    System_Ext(devices, "Équipements réseau", "SNMP v2c/v3")
    System_Ext(agent, "Agent Trans-DIC1", "Python 3, service systemd sur chaque serveur supervisé")
    System_Ext(smtp, "SMTP, Teams, Slack, webhooks", "Canaux de notification")

    System_Boundary(transdic, "Trans-DIC1") {
        Container(proxy, "Reverse proxy", "Nginx sans privilèges", "Seul point d'entrée : TLS, HSTS, redirection HTTP, routage")
        Container(web, "Application web", "React 19, Vite 8, servie par Nginx", "Tableau de bord, inventaire, alertes, rapports, administration")
        Container(api, "API et collecte", "Java 21, Spring Boot 4.1", "REST /api/v1, SSE, contrôle d'accès, collecte SNMP et réception des agents, alertes, notifications, audit")
        ContainerDb(db, "Base de données", "PostgreSQL 16", "Inventaire, métriques partitionnées, alertes, file de notifications, audit, état des tâches")
        Container(backup, "Sauvegarde", "postgres:16-alpine, openssl", "Dump chiffré quotidien, rétention, restauration de contrôle")
        Container(obs, "Supervision de la plateforme", "Prometheus, Alertmanager, Grafana, Jaeger", "Métriques, alertes techniques, traces (profil observability)")
    }

    Rel(user, proxy, "Utilise", "HTTPS")
    Rel(agent, proxy, "Envoie ses mesures", "HTTPS, jeton d'agent")
    Rel(proxy, web, "Sert l'interface", "HTTP interne")
    Rel(proxy, api, "Transmet /api", "HTTP interne, SSE")
    Rel(web, api, "Appelle", "REST JSON, SSE, même origine")
    Rel(api, db, "Lit et écrit", "JDBC, JPA, Flyway")
    Rel(api, devices, "Interroge et découvre", "SNMP")
    Rel(api, smtp, "Envoie les notifications", "SMTP, HTTPS")
    Rel(backup, db, "Sauvegarde et restaure", "pg_dump, pg_restore")
    Rel(obs, api, "Collecte les métriques, reçoit les traces", "HTTP, jeton de collecte, OTLP")
```

### C4, niveau 3 : les composants du serveur

Les modules de `backend/src/main/java/sn/ept/transdic1` et leurs dépendances, telles que les contrôle ArchUnit. *(Fichier `09-c4/components.mmd`.)*

```mermaid
%% tall
C4Component
    title Composants de l'API (modules de backend/src/main/java/sn/ept/transdic1)

    Container(web, "Application web", "React", "Interface utilisateur")
    System_Ext(agent, "Agent Trans-DIC1", "Envoie ses mesures")
    System_Ext(devices, "Équipements réseau", "SNMP")
    System_Ext(channels, "SMTP, Teams, Slack, webhooks", "Canaux")
    ContainerDb(db, "PostgreSQL 16", "Base de données")

    Container_Boundary(api, "API et collecte (Spring Boot)") {
        Component(security, "security", "Spring Security, JWT", "Connexion, renouvellement par cookie, comptes et rôles, chaînes agents et métriques")
        Component(inventory, "inventory", "REST, JPA", "Sites, équipements, import CSV")
        Component(collection, "collection", "SNMP4J, ports", "Collecte SNMP, réception des agents, source simulée, découverte, contrôle de silence")
        Component(monitoring, "monitoring", "JPA, partitions", "Métriques, historique, partitions et rétention")
        Component(alerting, "alerting", "Règles, machine à états", "Évaluation des seuils, cycle de vie, escalade, maintenances")
        Component(reporting, "reporting", "Outbox, OpenPDF", "Notifications multicanal, rapports PDF et CSV")
        Component(overview, "overview", "SseEmitter", "Vue d'ensemble et flux temps réel")
        Component(audit, "audit", "Trigger d'immutabilité", "Journal des actions sensibles")
        Component(common, "common", "JobGuard, SecretResolver", "Verrou des tâches, secrets env:NOM, corrélation, erreurs, observabilité")
    }

    Rel(web, security, "Se connecte", "REST")
    Rel(web, inventory, "Gère l'inventaire", "REST")
    Rel(web, alerting, "Traite les alertes", "REST")
    Rel(web, overview, "Reçoit les changements", "SSE")
    Rel(agent, collection, "POST /agent/measures", "HTTPS")
    Rel(collection, devices, "Lit les OID", "SNMP")
    Rel(collection, monitoring, "Dépose les mesures", "MetricIngestedEvent")
    Rel(collection, alerting, "Fait évaluer les seuils", "Service")
    Rel(alerting, reporting, "Publie les changements d'alerte", "AlertChangedEvent")
    Rel(alerting, overview, "Publie l'activité", "AlertActivityEvent")
    Rel(reporting, channels, "Envoie", "SMTP, HTTPS")
    Rel(inventory, audit, "Trace", "Service")
    Rel(collection, db, "Lit et écrit", "JDBC")
    Rel(monitoring, db, "Lit et écrit", "JDBC")
```
