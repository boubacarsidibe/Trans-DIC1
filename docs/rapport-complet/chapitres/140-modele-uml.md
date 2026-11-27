# Modélisation UML

Ce chapitre rassemble la modélisation du système en notation UML 2. Tous les diagrammes décrivent **l'état implémenté** : les classes et leurs associations ont été relevées dans les entités JPA du code (`@Entity`, `@ManyToOne`, `@OneToMany`), les états dans les énumérations et les transitions vérifiées par les services. Les diagrammes de séquence des chapitres 12 à 15 (SD-01 à SD-09) complètent cette vue structurelle par la vue dynamique.

## Conventions de notation

| Élément | Notation |
| --- | --- |
| Acteur humain ou système | bonhomme ; stéréotype `«système»` pour un acteur non humain |
| Généralisation d'acteurs | flèche pleine à triangle creux, de l'acteur spécialisé vers l'acteur général |
| `«include»` | flèche pointillée du cas de base vers le cas inclus (toujours exécuté) |
| `«extend»` | flèche pointillée du cas d'extension vers le cas de base (exécuté sous condition) |
| Association navigable | trait plein avec flèche vers la classe que l'on atteint, multiplicités aux extrémités |
| Composition | losange plein du côté du tout |
| Énumération | classe stéréotypée `«enumeration»` |
| Participants des séquences | stéréotypes de Jacobson : `«boundary»` (interface, récepteur réseau), `«control»` (service), `«entity»` (données persistantes) |

## Diagramme de cas d'utilisation

![Diagramme de cas d'utilisation UML de Trans-DIC1](../images/cas-utilisation.svg)

### Les acteurs

| Acteur | Type | Description |
| --- | --- | --- |
| Lecteur | principal, humain | consulte la supervision de son périmètre (rôle `VIEWER`) |
| Opérateur NOC | principal, humain | spécialise le Lecteur : traite les alertes, planifie les maintenances, lance les actions correctives (`NOC_OPERATOR`) |
| Administrateur | principal, humain | spécialise l'Opérateur NOC : administre l'inventaire, la collecte, les règles, les comptes, l'astreinte (`ADMIN`) |
| Agent Trans-DIC1 | principal, système | s'inscrit, remonte les mesures de son serveur, exécute les actions autorisées |
| Équipement réseau | principal, système | répond au SNMP, émet traps, syslog et flux NetFlow |
| Hyperviseur Proxmox VE | secondaire, système | fournit l'inventaire et l'état des VM ; exécute un redémarrage approuvé |
| Canaux de notification | secondaire, système | acheminent les messages (SMTP, Telegram, Teams, Slack, webhook, SIEM) |
| Annuaire LDAP / OIDC | secondaire, système | vérifie l'identité d'un compte de l'école |

### Description textuelle d'un cas : « Traiter une alerte »

| Rubrique | Contenu |
| --- | --- |
| Acteur principal | Opérateur NOC (ou Administrateur, par héritage) |
| Préconditions | l'opérateur est authentifié ; une alerte est ouverte sur un équipement de son périmètre |
| Déclencheur | une notification reçue, ou l'écran des alertes mis à jour en direct |
| Scénario nominal | 1. L'opérateur ouvre l'alerte et lit son message, sa chronologie et son incident. 2. Il **prend en charge** l'alerte : elle passe « En cours », la chaîne d'escalade s'arrête. 3. Il consulte le **diagnostic** (causes classées, cause racine, indicateurs liés). 4. Il corrige le problème, éventuellement en lançant une **action corrective**. 5. La mesure revient à la normale : la plateforme **résout** l'alerte automatiquement (ou l'opérateur la résout avec un commentaire). 6. Il **confirme la vraie cause**, ce qui ajuste les poids du diagnostic. |
| Extensions | 3a. Diagnostiquer est une extension (`«extend»`) : facultatif. 4a. Lancer une action corrective (`«extend»`) inclut son exécution par l'agent (`«include»`). 2a. L'opérateur **assigne** l'alerte à un collègue. |
| Alternatives | 2b. Personne ne prend en charge : le secondaire est prévenu après 10 minutes (5 si critique), puis les administrateurs. 5a. La valeur rechute avant l'archivage : l'alerte est rouverte. |
| Postconditions | l'alerte est résolue ; chaque étape est dans sa chronologie et dans le journal d'audit ; les indicateurs MTTA et MTTR en tiennent compte |

## Diagramme de classes : inventaire et collecte

```mermaid
classDiagram
    direction LR
    class Site {
        +UUID id
        +String code
        +String name
        +SiteStatus status
    }
    class Equipment {
        +UUID id
        +String inventoryCode
        +String name
        +String managementAddress
        +EquipmentType type
        +EquipmentStatus status
        +boolean monitoringEnabled
    }
    class EquipmentInterface {
        +int ifIndex
        +String name
        +long speedBps
        +boolean operUp
        +long inOctets
        +long outOctets
    }
    class MonitoredService {
        +String name
        +ServiceType type
        +int intervalSeconds
        +boolean lastUp
        +int consecutiveFailures
    }
    class ServiceDependency {
        +Instant createdAt
    }
    class CollectionConfiguration {
        +CollectionMode mode
        +SnmpVersion snmpVersion
        +String communityReference
        +int pollInterval
        +Instant nextRunAt
    }
    class MetricDefinition {
        +String technicalKey
        +String snmpOid
        +String unit
        +BigDecimal scale
    }
    class Metric {
        +String key
        +BigDecimal value
        +MeasurementQuality quality
        +Instant collectedAt
    }
    class CollectionAgent {
        +String identifier
        +String version
        +AgentStatus status
        +String tokenHash
        +Instant lastCommunicationAt
    }
    class EnrollmentToken {
        +String name
        +String tokenHash
        +Instant expiresAt
        +int maxUses
        +ApprovalMode approvalMode
    }
    class AgentEnrollment {
        +String machineId
        +String hostname
        +EnrollmentStatus status
    }
    class HypervisorConnector {
        +HypervisorKind kind
        +String apiUrl
        +String secretReference
        +boolean vmActionsEnabled
    }
    class HypervisorResource {
        +String externalId
        +HypervisorResourceKind kind
        +PowerState power
        +HypervisorResourceStatus status
    }
    class EquipmentType {
        <<enumeration>>
        ROUTER
        SWITCH
        SERVER
        VIRTUAL_MACHINE
        WIFI_ACCESS_POINT
        FIREWALL
        PRINTER
        OTHER
    }
    Equipment "0..*" --> "1" Site : site
    Equipment "0..*" --> "0..*" Equipment : dépend de (topologie)
    EquipmentInterface "0..*" --> "1" Equipment : equipment
    MonitoredService "0..*" --> "1" Equipment : equipment
    ServiceDependency "0..*" --> "1" MonitoredService : service
    ServiceDependency "0..*" --> "1" MonitoredService : dependsOn
    CollectionConfiguration "0..*" --> "1" Equipment : equipment
    MetricDefinition "0..*" --> "1" CollectionConfiguration : configuration
    Metric "0..*" --> "1" Equipment : equipment
    Metric "0..*" --> "0..1" MetricDefinition : definition
    Metric "0..*" --> "0..1" MonitoredService : service
    Metric "0..*" --> "0..1" CollectionAgent : agent
    CollectionAgent "0..*" --> "1" Equipment : equipment
    EnrollmentToken "0..*" --> "1" Site : site
    AgentEnrollment "0..*" --> "1" EnrollmentToken : token
    AgentEnrollment "0..*" --> "0..1" Equipment : equipment
    HypervisorConnector "0..*" --> "1" Site : site
    HypervisorResource "0..*" --> "1" HypervisorConnector : connector
    HypervisorResource "0..*" --> "0..1" Equipment : equipment
    Equipment ..> EquipmentType
```

*Diagramme de classes CD-01 — Inventaire et collecte (modules `inventory`, `collection`, `monitoring`). L'association réflexive « dépend de » est la table de topologie `equipment_link`, lue en JDBC (graphe orienté sans cycle). Les classes `CollectionProxy`, `LldpNeighbour`, `EquipmentTemplateApplication` et `HypervisorAction`, rattachées respectivement au site, à l'équipement et à la ressource d'hyperviseur, sont omises pour la lisibilité.*

## Diagramme de classes : alertes et réaction

```mermaid
classDiagram
    direction LR
    class AlertRule {
        +String name
        +String metricType
        +ComparisonOperator operator
        +BigDecimal threshold
        +BigDecimal recoveryThreshold
        +Duration confirmationDuration
        +Severity initialSeverity
        +boolean adaptive
    }
    class Alert {
        +AlertType type
        +AlertState state
        +Severity severity
        +String message
        +Instant triggeredAt
        +Instant resolvedAt
        +UUID parentAlertId
        +String correlationReason
    }
    class AlertEvent {
        +AlertEventType type
        +AlertState previousState
        +AlertState newState
        +String comment
        +Instant occurredAt
    }
    class AlertAssignment {
        +Instant assignedAt
        +Instant endedAt
    }
    class Incident {
        +String title
        +Severity severity
        +IncidentState state
        +Instant openedAt
    }
    class IncidentAlert {
        +String reason
        +boolean announces
    }
    class Maintenance {
        +Instant startAt
        +Instant endAt
        +MaintenanceState state
    }
    class EventRule {
        +EventSource source
        +EventSeverity minSeverity
        +String oidPrefix
        +String messageRegex
    }
    class NetworkEvent {
        +EventSource source
        +EventSeverity severity
        +String sourceAddress
        +Instant receivedAt
    }
    class RemediationPolicy {
        +String actionName
        +RemediationMode mode
        +int verifyMinutes
        +int maxAutoRuns
    }
    class RemediationJob {
        +String actionName
        +RemediationState state
        +RemediationVerification verification
        +Integer exitCode
    }
    class Notification {
        +NotificationChannel channel
        +NotificationState state
        +String subject
        +String dedupKey
    }
    class NotificationAttempt {
        +int number
        +SendResult result
    }
    class AlertState {
        <<enumeration>>
        OPEN
        IN_PROGRESS
        RESOLVED
        ARCHIVED
        DELETED
    }
    Alert "0..*" --> "1" Equipment : equipment
    Alert "0..*" --> "0..1" AlertRule : rule
    Alert "0..*" --> "0..1" MonitoredService : service
    AlertEvent "0..*" --> "1" Alert : alert
    AlertAssignment "0..*" --> "1" Alert : alert
    Incident "1" o-- "1..*" IncidentAlert : regroupe
    IncidentAlert "0..1" --> "1" Alert : alerte (par identifiant)
    Maintenance "0..*" --> "0..1" Equipment : equipment
    Maintenance "0..*" --> "0..1" Site : site
    NetworkEvent "0..*" --> "1" Equipment : equipment
    Alert "0..*" ..> "0..1" EventRule : ouverte par (eventRuleId)
    RemediationPolicy "0..1" ..> "1" AlertRule : règle (ruleId)
    RemediationJob "0..*" ..> "0..1" Alert : alerte (alertId)
    Notification "0..*" --> "0..1" Alert : alert
    NotificationAttempt "0..*" --> "1" Notification : notification
    Alert ..> AlertState
```

*Diagramme de classes CD-02 — Alertes, incidents, événements, actions correctives et notifications (modules `alerting`, `events`, `remediation`, `reporting`). Les flèches pointillées sont des dépendances par identifiant : les modules ne partagent pas leurs entités, pour garder leurs frontières (ArchUnit). Les classes `Equipment`, `Site` et `MonitoredService` sont celles de CD-01.*

## Diagramme de classes : comptes, accès, astreinte, communication

```mermaid
classDiagram
    direction LR
    class AppUser {
        +String username
        +String email
        +String passwordHash
        +Role role
        +boolean active
        +boolean totpEnabled
        +boolean passwordChangeRequired
    }
    class Role {
        <<enumeration>>
        VIEWER
        NOC_OPERATOR
        ADMIN
    }
    class UserSession {
        +String tokenHash
        +UUID familyId
        +Instant expiresAt
        +Instant revokedAt
    }
    class ApiToken {
        +String name
        +String tokenHash
        +Instant expiresAt
    }
    class SiteAccess {
        +Instant grantedAt
    }
    class AuditEntry {
        +String username
        +String action
        +String targetType
        +String detailsSanitized
        +Instant performedAt
    }
    class NotificationPreference {
        +NotificationChannel channel
        +Severity minimumSeverity
        +boolean active
    }
    class OnCallSchedule {
        +String name
        +String timezone
        +boolean allSites
        +boolean active
    }
    class OnCallRotation {
        +OnCallLevel level
        +LocalDate startDate
        +int shiftLengthDays
        +LocalTime handoverTime
    }
    class OnCallShift {
        +OnCallLevel level
        +Instant startsAt
        +Instant endsAt
        +boolean override
    }
    class ReportSchedule {
        +ReportType reportType
        +ReportFrequency frequency
        +Instant nextRunAt
    }
    class StatusPage {
        +String slug
        +String title
        +StatusVisibility visibility
    }
    class StatusIncident {
        +String title
        +IncidentStatus status
        +IncidentImpact impact
    }
    class StatusIncidentUpdate {
        +IncidentStatus status
        +String message
    }
    AppUser ..> Role
    UserSession "0..*" --> "1" AppUser : user
    ApiToken "0..*" --> "1" AppUser : user
    SiteAccess "0..*" --> "1" AppUser : user
    SiteAccess "0..*" --> "1" Site : site
    AuditEntry "0..*" --> "0..1" AppUser : author
    NotificationPreference "0..*" --> "1" AppUser : user
    OnCallRotation "0..*" --> "1" OnCallSchedule : schedule
    OnCallShift "0..*" --> "1" OnCallSchedule : schedule
    OnCallShift "0..*" --> "1" AppUser : user
    OnCallShift "0..*" --> "0..1" OnCallRotation : rotation
    ReportSchedule "0..*" --> "1" AppUser : creator
    StatusIncident "1" *-- "0..*" StatusIncidentUpdate : updates
```

*Diagramme de classes CD-03 — Comptes et sécurité, périmètre, audit, astreinte, rapports planifiés et pages de statut (modules `security`, `access`, `audit`, `oncall`, `reporting`, `statuspage`). La composition `StatusIncident` / `StatusIncidentUpdate` est la seule relation `@OneToMany` du modèle : une mise à jour n'existe pas sans son incident.*

## Machine à états : une exécution d'action corrective

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PENDING_APPROVAL : politique sur approbation,<br/>ou approbation imposée
    [*] --> QUEUED : politique automatique<br/>ou lancement manuel
    PENDING_APPROVAL --> QUEUED : approuver
    PENDING_APPROVAL --> REJECTED : refuser
    PENDING_APPROVAL --> EXPIRED : délai d'approbation dépassé
    QUEUED --> RUNNING : l'agent la prend à son passage
    QUEUED --> EXPIRED : l'agent ne l'a pas prise à temps
    RUNNING --> SUCCEEDED : code de sortie 0
    RUNNING --> FAILED : code de sortie non nul
    RUNNING --> EXPIRED : pas de compte rendu à temps
    SUCCEEDED --> [*]
    FAILED --> [*]
    REJECTED --> [*]
    EXPIRED --> [*]
```

*Machine à états ST-02 — Cycle d'une exécution d'action corrective (`RemediationState`). Les transitions sont gardées par l'entité `RemediationJob` elle-même : une exécution terminée ne change plus. Une exécution réussie reçoit ensuite, si la politique le prévoit, un verdict de vérification (`EFFECTIVE` ou `INEFFECTIVE`).*

## Machine à états : une demande d'inscription d'agent

```mermaid
stateDiagram-v2
    direction LR
    [*] --> ENROLLED : jeton automatique valide
    [*] --> PENDING : jeton sur approbation
    PENDING --> APPROVED : un administrateur approuve
    PENDING --> REJECTED : un administrateur refuse
    APPROVED --> ENROLLED : l'agent revient et reçoit son jeton
    ENROLLED --> [*]
    REJECTED --> [*]
```

*Machine à états ST-03 — Inscription d'une machine (`EnrollmentStatus`, ADR 0054). Une machine ne peut avoir qu'une demande par site (contrainte unique sur l'identifiant de machine) : c'est ce qui rend l'inscription idempotente.*

## Récapitulatif des diagrammes

| Réf. | Type UML | Sujet | Emplacement |
| --- | --- | --- | --- |
| UC-01 | Cas d'utilisation | grands blocs fonctionnels | ce chapitre |
| CP-01 | Composants | serveur, modules, interfaces, base | chapitre 2 |
| DP-01 | Déploiement | nœuds, conteneurs, protocoles | chapitre 2 |
| CD-01 à CD-03 | Classes | domaine métier | ce chapitre |
| ST-01 à ST-03 | Machines à états | alerte, action corrective, inscription | chapitre 15 et ce chapitre |
| SD-01 | Séquence | ajouter un équipement | chapitre 12 |
| SD-02 | Séquence | inscription automatique d'un agent | chapitre 12 |
| SD-03 | Séquence | découverte d'une plage et import | chapitre 13 |
| SD-04 | Séquence | cycle de l'agent | chapitre 14 |
| SD-05 | Séquence | collecte SNMP | chapitre 14 |
| SD-06 | Séquence | réception syslog et traps | chapitre 14 |
| SD-07 | Séquence | réception NetFlow et détection de balayage | chapitre 14 |
| SD-08 | Séquence | de la mesure à la personne d'astreinte | chapitre 15 |
| SD-09 | Séquence | action corrective et vérification | chapitre 15 |
