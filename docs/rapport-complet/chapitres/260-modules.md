# Les modules un à un

Ce chapitre donne une **fiche par module** : à quoi il sert, ce qu'il contient, les tables qu'il
possède, les routes qu'il expose, de qui il dépend et qui l'écoute, puis ses mécanismes
importants. Les modules du serveur sont des paquets Java sous `sn.ept.transdic1` ; chacun suit le
même découpage interne (`controller`, `dto`, `service`, `repository`, `domain`, parfois `config`,
`receiver` ou `broker`). Les chapitres 12 à 16 reprennent ensuite le chemin d'une donnée à travers
ces modules, avec les diagrammes de séquence.

## Vue d'ensemble : trois familles

| Famille | Modules | Rôle |
| --- | --- | --- |
| **Socle** | `common`, `security`, `access`, `audit` | identité, droits, périmètre, traçabilité, outils partagés |
| **Cœur métier** | `inventory`, `collection`, `monitoring`, `alerting`, `reporting`, `oncall`, `overview` | ce qu'on supervise, comment on le mesure, quand on alerte, qui on prévient, ce qu'on affiche |
| **Feuilles** | `events`, `flow`, `threat`, `diagnostic`, `impact`, `remediation`, `statuspage`, `postmortem`, `risk`, `chatops` | analyses et fonctions en bout de chaîne : **personne ne dépend d'elles** |

La règle des feuilles est la clé de la maintenabilité : on peut retirer `flow` ou `risk` sans
toucher au reste, et une erreur dans l'une d'elles ne peut pas casser la collecte. Les tests ArchUnit
le vérifient à chaque construction.

## `common` — les outils partagés

**Rôle.** Ce qui sert à tous sans appartenir à aucun métier. **Contenu.** Les **ports** transverses
(`SiteScope` pour le périmètre, `MetricHistory`, `IncidentGrouping`, `SecretResolver`), les
**événements** applicatifs partagés (`AuditRequested`, `RemediationNeedsHuman`,
`NetworkScanDetected`), le verrou des tâches planifiées (`JobGuard`, `JobRunMetrics`), le filtre
d'**identifiant de corrélation** (`CorrelationIdFilter` : chaque requête reçoit un identifiant repris
dans tous ses journaux et dans l'audit), le **gestionnaire d'erreurs** unique de l'API
(`ApiExceptionHandler` : une réponse d'erreur uniforme `{status, error, fields}` — code, message
en français, erreurs champ par champ —, jamais de trace de pile ni de secret ; une violation de
contrainte en base devient un 409 sans révéler la requête), l'horloge injectable (`ClockConfig`, qui rend le temps testable), la configuration
OpenAPI. **Tables** : `job_lock`, `job_run`. **Particularité** : `common` ne dépend d'aucun module ;
c'est lui qui permet aux autres de se parler sans se connaître (un port est déclaré ici, implémenté
dans un module, utilisé par un autre).

## `security` — l'identité

**Rôle.** Comptes, connexion, jetons, double authentification, annuaire, OIDC. **Contenu.**
`AuthService` (connexion, renouvellement, rotation et révocation de famille), `JwtService`,
`AccountService` et `UserAdminService` (comptes, rôles, activation, réinitialisation),
`TwoFactorService` et `Totp`, `DirectoryAuthenticationService` et `JndiDirectory` (LDAP),
`OidcAuthenticationService`, `ApiTokenService` (jetons d'API pour les scripts, gardés par
empreinte), `SessionCleanupService` (purge des sessions expirées), `AdminBootstrap` (crée le premier
administrateur depuis l'environnement au tout premier démarrage), les filtres `JwtFilter`,
`LoginRateLimitFilter`, `PublicApiRateLimitFilter`. **Tables** : `app_user`, `user_session`,
`password_reset_token`, `api_token`. **API** : `/api/v1/auth` (connexion, renouvellement,
déconnexion, configuration), `/auth/mot-de-passe`, `/auth/double-authentification`,
`/api/v1/utilisateurs`, `/api/v1/jetons`. **Mécanismes** : voir le cours du chapitre 8.

## `access` — le périmètre par site

**Rôle.** Dire, à chaque requête, quels sites et quels équipements une personne a le droit de voir.
**Contenu.** `SiteScopeService` implémente le port `SiteScope` de `common` ; `SiteAccessAdminService`
permet à l'administrateur d'affecter des sites (et des équipements isolés) à un compte. **Tables** :
`site_access`, `equipment_access`. **API** : `/api/v1/perimetres`. **Mécanisme** : un administrateur
voit tout ; un compte sans aucun site affecté voit tout aussi (choix assumé pour ne pas changer les
comptes existants au moment où la fonction est arrivée) ; un compte affecté ne voit que ses
sites. Le périmètre est **relu à chaque
requête** (un retrait de droit s'applique immédiatement) et gardé le temps de la requête. Tous les
services de lecture appellent le port avant de répondre : alertes, équipements, mesures, rapports,
flux, événements, sécurité (ADR 0018).

## `audit` — la traçabilité

**Rôle.** Garder la trace de **qui a fait quoi, quand, sur quoi**. **Contenu.** `AuditService`
(écriture), `AuditEventListener` (écrit les entrées demandées par les modules qui n'ont pas le droit
de dépendre d'`audit`, par l'événement `AuditRequested`), `AuditQueryService` (recherche filtrée par
périmètre), `AuditCsvService` (export). **Table** : `audit_entry` (date, auteur, action, type et
identifiant de l'objet, détail, identifiant de corrélation). **API** : `/api/v1/audit`.
**Mécanisme** : l'écoute est **synchrone et dans la transaction** de l'appelant — une action annulée ne
laisse pas de trace trompeuse, et une action validée a toujours sa trace. Le détail ne contient
jamais de secret ; le journal ne se purge pas automatiquement.

## `inventory` — ce que l'on supervise

**Rôle.** Le référentiel : sites, équipements, interfaces, services, topologie, dépendances entre
services, et les objets de configuration de la collecte. **Contenu.** `SiteService`,
`EquipmentService` (création, modification, archivage, suppression définitive),
`EquipmentImportService` (import CSV avec aperçu et rapport ligne par ligne), `TopologyService`
(liens orientés sans cycle, aval par requête récursive), `NeighbourService` (voisins LLDP proposés
comme liens), `ServiceDependencyService` (dépendances entre services, cycles refusés, ADR 0056).
**Tables** (17) : `site`, `equipment`, `equipment_interface`, `monitored_service`, `equipment_link`,
`service_dependency`, `lldp_neighbour`, `collection_configuration`, `metric_definition`,
`collection_agent`, `agent_snapshot`, `agent_enrollment`, `enrollment_token`, `collection_proxy`,
`proxy_batch`, `equipment_template`, `hypervisor_connector`, `hypervisor_resource`,
`hypervisor_action`. **API** : `/api/v1/sites`, `/api/v1/equipements`, `/equipements/import`,
`/api/v1/topologie`, `/api/v1/dependances`. **Pourquoi les objets de collecte sont ici** : ce sont des
**données de référence** (quel agent pour quel équipement, quels OID relever) ; `collection` les
utilise mais `inventory` ne connaît pas `collection`. Le cycle de dépendances est ainsi évité.

## `collection` — mesurer

**Rôle.** Toutes les façons d'obtenir une mesure, et le **point d'entrée commun** qui les valide.
C'est le plus gros module (100 classes). **Contenu, par source** :

| Source | Classes principales | Principe |
| --- | --- | --- |
| point d'entrée | `MeasureIngestionService` | valide (équipement actif, clé connue, valeur finie, qualité), enregistre, déclenche l'évaluation des alertes |
| agent | `AgentController`, `AgentAuthService`, `AgentRegistrationService`, `AgentSnapshotService`, `AgentWatchdogService` | l'agent pousse mesures, instantané, services, journaux, télémétrie de sécurité ; un agent muet ouvre une alerte de collecte |
| inscription | `AgentEnrollmentService`, `EnrollmentTokenService`, `EnrollmentAuthService`, `EnrollmentRateLimitFilter` | jeton partagé à portée limitée, approbation manuelle ou automatique (ADR 0054) |
| SNMP | `SnmpCollectionService`, `Snmp4jClient`, `SnmpConfigService`, `InterfaceCollectionService`, `LldpCollectionService` | interrogation planifiée des OID, interfaces IF-MIB, voisins LLDP |
| découverte | `DiscoveryService`, `Ipv4Range`, `AddressRange` | balayage d'une plage autorisée, proposition d'import |
| sondes | `ProbeAdminService`, `IcmpReachabilityService`, `ProbeTargetGuard` | ICMP, TCP, HTTP(S), certificat TLS, DNS, avec garde anti-SSRF |
| hyperviseur | `HypervisorConnectorService`, `HypervisorCollectionService`, `HypervisorActionService` | API Proxmox VE en lecture seule, actions sur VM approuvées |
| proxy | `ProxyIngestionService`, `ProxyAuthService`, `ProxyWatchdogService` | un proxy par site relaie et tamponne ; un tampon rejoué est stocké sans réveiller personne |
| modèles | `EquipmentTemplateService` | modèles JSON versionnés appliqués à un équipement (ADR 0022) |
| services | `ServiceDiscoveryService` | services découverts par l'agent, suivis en un clic |

**API** : routes de l'agent (`/api/v1/agent/measures`, `/snapshot`, `/journaux`, `/securite-poste`,
`/actions`, `/enroll`), `/api/v1/decouverte`, `/equipements/{id}/collecte-snmp`,
`/equipements/{id}/sondes`, `/api/v1/hyperviseurs`, routes du proxy. **Sécurité** : chaque type de
machine a **sa propre chaîne de sécurité** (`AgentSecurityConfig`, `ProxySecurityConfig`,
`EnrollmentSecurityConfig`) : un jeton d'agent n'ouvre que les routes d'agent, et un jeton
d'utilisateur ne les ouvre pas.

## `monitoring` — stocker et relire les mesures

**Rôle.** La table des mesures et tout ce qui la sert. **Contenu.** `MetricService` (écriture),
`MetricHistoryService` (courbes avec choix automatique du pas : brut, 5 minutes, heure, jour),
`MetricPartitionService` (partitions mensuelles créées trois mois à l'avance),
`MetricRetentionService` (résumés horaires, purge : 30 jours bruts, 13 mois horaires),
`MeasureMetricsService` (compteurs Prometheus des mesures reçues et rejetées). **Tables** : `metric`
(partitionnée), `metric_hourly`. **API** : `/api/v1/metrics`,
`/api/v1/equipements/{id}/metriques`. **Événement émis** : `MetricIngestedEvent`. Ce module
implémente aussi le port `MetricHistory` que lisent les détections d'`alerting`.

## `alerting` — décider qu'il y a un problème

**Rôle.** Le cerveau de la plateforme : règles, alertes, incidents, maintenances, et toutes les
détections. 96 classes. **Contenu, en trois groupes** :

- **le cycle de vie** : `AlertRuleService` (règles, portée par site ou équipement, simulation),
  `AlertEvaluationService` (ouverture après confirmation, déduplication garantie par index unique
  partiel, résolution au retour sous le seuil de retour), `AlertWorkflowService` (prise en charge,
  assignation, assignations multiples, commentaire, sévérité, résolution, archivage),
  `MaintenanceService`, `CollectionAlertService` et `AlertCorrelationService` (l'alerte de collecte
  d'un amont devient racine des alertes de l'aval, ADR 0014), `IncidentGroupingService` (un incident
  par fait, ADR 0039), `FlappingDetector` (alerte instable : visible mais silencieuse),
  `AlertEscalationService` (escalade aux administrateurs après délai), `EventAlertService` (alertes
  issues des règles d'événements) ;
- **les détections** : `AnomalyDetectionService`, `BandDetectionService`, `LevelShiftService`,
  `MultivariateAnomalyService`, `PeerComparisonService`, `NoDataDetectionService` (un indicateur qui
  cesse d'arriver alors que l'équipement répond), `CapacityForecastService`, `ErrorBudgetService`,
  `AdaptiveThresholdService` ;
- **les aides à la décision** : `ThresholdAdviceService` (seuils proposés), `RuleSimulationService`
  (« cette règle aurait ouvert combien d'alertes le mois dernier ? »), `LearnedCorrelationService`
  (paires proposées par règles d'association).

Les classes de calcul (`AnomalyDetector`, `ExponentialBand`, `IsolationForest`, `LevelShift`,
`SeasonalForecast`, `AssociationRules`, `MessageSimilarity`…) sont **pures** : sans Spring ni base,
testées sur des séries écrites à la main. **Tables** : `alert_rule`, `rule_site_scope`,
`rule_equipment_scope`, `alert`, `alert_event`, `alert_assignment`, `incident`, `incident_alert`,
`maintenance`, `learned_correlation`, `metric_band`. **API** : `/api/v1/alertes`,
`/api/v1/regles-alertes` (avec `/test` et `/seuils-proposes`), `/api/v1/incidents`,
`/api/v1/maintenances`, `/api/v1/correlations-apprises`, `/equipements/{id}/previsions`.
**Événements émis** : `AlertChangedEvent`, `AlertActivityEvent`, écoutés par `reporting`, `oncall`,
`overview`, `remediation`.

## `reporting` — prévenir et rendre compte

**Rôle.** Les notifications sur tous les canaux, les préférences de chacun, les rapports.
**Contenu.** `NotificationDispatchService` (écoute les changements d'alerte, décide qui prévenir
selon les préférences et le regroupement en incidents), `NotificationQueueService` (la file *outbox*,
envoi par lots, réessais), `NotificationSender` et ses implémentations (courriel SMTP, webhook,
Microsoft Teams, Slack, Telegram, syslog RFC 5424 vers un SIEM), `MessageTemplateService` (gabarits de
message modifiables), `PreferenceService` (canaux et sévérité minimale par personne), `ReportService`,
`ReportPdfService` (OpenPDF), `ReportCsvService`, `ScheduledReportService` (rapports quotidiens,
hebdomadaires, mensuels envoyés en pièce jointe), `OnCallDelivery`. **Tables** : `notification`,
`notification_attempt`, `notification_preference`, `notification_template`, `report`,
`report_schedule`, `schedule_recipient`, `schedule_site_scope`, `schedule_equipment_scope`. **API** :
`/api/v1/canaux`, `/api/v1/mes-preferences`, `/api/v1/rapports`, `/rapports/planifications`.
**Rapports** : disponibilité par site (maintenances exclues, ADR 0013), SLA, incidents.

## `oncall` — l'astreinte

**Rôle.** Savoir **qui est de garde maintenant** et le prévenir avant tout le monde. **Contenu.**
`OnCallPlanningService` (plannings par site, gardes), `OnCallRotationService` (rotations
hebdomadaires, heure d'été gérée), `OnCallResolver` (résolution déterministe : la garde explicite
l'emporte sur la rotation), `OnCallEscalationService` (principal tout de suite, secondaire après un
délai plus court si critique, puis administrateurs), `OnCallQueryService`. **Tables** :
`oncall_schedule`, `oncall_shift`, `oncall_rotation`, `oncall_alert_step` (chaque étape franchie pour
une alerte, ce qui rend l'escalade **idempotente** : relancée, elle ne prévient pas deux fois).
**API** : `/api/v1/astreinte`. Écoute aussi `RemediationNeedsHuman` : une action corrective
inefficace prévient l'astreinte (ADR 0025, 0057).

## `overview` — voir l'état du parc

**Rôle.** Tableaux de bord, vue d'ensemble, score de santé, temps réel, relais entre instances.
**Contenu.** `OverviewService` et `DashboardService` (chiffres du tableau de bord, filtrés par
périmètre), `HealthScore` (score de 0 à 100 par équipement, par pénalités plafonnées et expliquées),
`DashboardViewService` (vues personnelles composées de widgets, visibles par leur seul
propriétaire), `LiveUpdateService` (SSE), et le paquet `broker` : `EventOutboxWriter`, `EventRelay`,
`EventSubscriber` (outbox et `LISTEN/NOTIFY`, ADR 0016). **Table** : `event_outbox`,
`dashboard_view`. **API** : `/api/v1/vue-ensemble`, `/api/v1/vues`, `/api/v1/flux` (SSE).

## `events` — syslog et traps SNMP

**Rôle.** Recevoir ce que les équipements disent d'eux-mêmes. **Contenu.** `SyslogReceiver` (UDP et
TCP, RFC 3164 et 5424, `SyslogParser`), `SnmpTrapReceiver` (traps v1, v2c, v3 ; `TrapDecoder` traduit
les OID connus : linkDown, linkUp, coldStart, authenticationFailure…), `EventIntake` (normalisation),
`EventSourceDirectory` (**seules les adresses d'équipements connus sont acceptées** : un message d'une
adresse inconnue est compté puis jeté), `SourceRateLimiter`, `EventRuleMatcher` et
`EventRuleService` (règles : source, sévérité, motif → alerte `EVENT`), `SafeRegex` (expressions
régulières **bornées en temps** : une expression mal écrite ne peut pas bloquer le serveur par
retour arrière catastrophique), `NetworkEventRetentionService` (30 jours). **Tables** :
`network_event`, `event_rule`. **API** : `/api/v1/evenements`, `/api/v1/regles-evenements` (avec un
banc d'essai qui dit quelles règles un message ferait correspondre).

## `flow` — le trafic NetFlow

**Rôle.** Savoir qui parle à qui, combien, et repérer balayages et inondations. **Contenu.**
`NetFlowReceiver` (UDP 2055), `NetFlowDecoder` (v5 à format fixe, v9 à gabarits), `FlowTemplates`
(gabarits v9 retenus par exportateur, champs inconnus sautés d'après leur longueur),
`FlowAccumulator` (additionne les flux en mémoire par conversation et écrit une fois par minute),
`FlowEntropy` et `ScanDetector` (balayage d'adresses, de ports, inondation ; émet
`NetworkScanDetected`), `PortNames` (noms des ports bien connus), `FlowQueryService` (meilleurs
émetteurs, destinations, ports, conversations). **Tables** : agrégats par minute (7 jours). **API** :
`/api/v1/trafic`. **Limites** : ni IPFIX ni sFlow (aucun matériel pour les éprouver).

## `threat` — la sécurité du parc

**Rôle.** Détecter les attaques à partir des journaux, des flux et des postes. **Contenu.**
`SecurityIngestionService` (journaux d'authentification et d'accès web envoyés par l'agent),
`WebAttackSignatures` (signatures à score cumulé, principe OWASP CRS) et `UrlModel` (régression
logistique sur trigrammes, entraînée par `UrlModelTrainer` sur le corpus du dépôt), `BruteForce` (10
échecs d'une même adresse en 5 minutes), `SecurityBehaviourService` (connexion depuis une adresse
jamais vue, volume inhabituel dans l'heure), `NetworkScanListener` (écoute les balayages vus par
`flow`), `MitreAttack` (repères ATT&CK), `SecurityAlerts` (ouvre les alertes `SECURITY`), et l'**EDR
léger** : `EndpointRules` (indicateurs et changements par rapport à la ligne de base) et
`EndpointSecurityService` (ADR 0058). **Tables** : `security_event`, `endpoint_profile`,
`endpoint_baseline`, `endpoint_finding`. **API** : `/api/v1/securite`, `/api/v1/securite/postes`.

## `diagnostic` — comprendre une alerte

**Rôle.** Répondre à « pourquoi ? » devant une alerte. **Contenu.** `DiagnosticService` (causes
probables, alertes voisines, événements et changements récents, contexte des mesures, incidents
similaires, pistes), `CauseFinder` et `CauseScoring` (sources de cause et leur force : amont en alerte,
événement récent, changement récent, silence de collecte), `LinkedMetrics` et `RankCorrelation`
(mesures liées, Spearman sur les variations), `NextStepCatalog` (pistes d'action par type de
problème), `RootCauseAnalyzer` et `RootCauseService` (descente de la chaîne des dépendances jusqu'à la
panne la plus en amont, ADR 0056), `CauseConfirmationService` et `CauseWeightLearning` (verdict de
l'opérateur, poids appris). **Table** : `cause_feedback`. **API** : `/api/v1/alertes/{id}/diagnostic`,
cause racine, confirmation. **Particularité** : **lecture seule** ; calculé à la demande, rien n'est
stocké sauf les verdicts.

## `impact` — que se passe-t-il si cela s'arrête ?

**Rôle.** Avant une maintenance ou pendant une panne, dire ce qui tombe avec un équipement.
**Contenu.** `ImpactService` et `ImpactAssessment` : l'aval par la topologie ; un équipement en aval
qui garde un **second chemin** vers le cœur par un amont non touché est signalé **redondant** ; les
services, composants de page de statut et utilisateurs concernés sont listés. **API** :
`/api/v1/equipements/{id}/impact`.

## `remediation` — corriger

**Rôle.** Exécuter, par l'agent, une action déclarée sur la machine, automatiquement ou après
approbation. **Contenu.** `RemediationService` : politique par règle (action, mode `AUTO` ou
`APPROVAL`, délai de grâce), cycle d'une exécution (en attente d'approbation → en file → en cours →
réussie, en échec, refusée, expirée), **vérification après l'action** (la mesure est-elle revenue
sous le seuil ?), limite de fréquence qui impose l'approbation, jamais sur un équipement réseau,
jamais pendant une maintenance. Publie `RemediationNeedsHuman` quand l'action échoue ou reste
inefficace. **Tables** : `remediation_policy`, `remediation_job`, plus les actions annoncées par
l'agent. **API** : routes d'approbation, de refus et d'historique (ADR 0050, 0057).

## `statuspage` — la page de statut

**Rôle.** Publier l'état des services, en interne ou au public. **Contenu.** `ComponentStateEvaluator`
(règles déterministes : maintenance, sonde, alerte active, équipement → opérationnel, dégradé, panne
partielle ou majeure), `AvailabilityCalculator` (disponibilité sur 90 jours), `StatusAutoIncidentService`
(incident public ouvert automatiquement, si on le veut), `StatusSnapshotService`,
`StatusPageAdminService`, `StatusPageQueryService`, `TtlCache` (cache de 30 secondes pour la page
publique). **Tables** : `status_page`, `status_component`, `status_incident`,
`status_incident_update`. **API** : `/api/v1/pages-statut` (administration),
`/api/v1/public/statut/{slug}` (publique, sans connexion, en liste blanche : une page privée ou
inconnue répond le même 404, limitation de débit par adresse).

## `postmortem` — apprendre d'un incident

**Rôle.** La chronologie complète d'un incident et des constats « sans reproche ». **Contenu.**
`PostMortemService` (chronologie : alertes, notifications, astreinte, prises en charge, commentaires,
escalade, actions correctives, causes confirmées, maintenances), `PostMortemFindings` (constats tirés
des faits : prise en charge hors objectif, notifications en échec, récidive…), `PostMortemPdfService`,
`ServiceKpiService` (MTTA, MTTR par service, alertes racines seulement). **API** : post-mortem d'un
incident, indicateurs de service. Calculé à la demande, jamais stocké (ADR 0053).

## `risk` — qui risque de tomber demain ?

**Rôle.** Prédire les pannes du lendemain. **Contenu.** `RiskFeatures` (variables journalières),
`LogisticModel` (régression logistique à la main, L2, lissage vers les poids initiaux),
`RiskService` (apprentissage, évaluation AUC et Brier sur les 7 derniers jours, explication par les
trois faits principaux). **API** : `/api/v1/risques` (classement et fiche du modèle) (ADR 0052).

## `chatops` — traiter une alerte depuis Telegram

**Rôle.** Prendre en charge, résoudre ou demander le diagnostic d'une alerte depuis son téléphone.
**Contenu.** `TelegramPoller` (interroge l'API du bot, sans port entrant), `HttpTelegramBot`,
`ChatOpsService` (liaison par code à usage unique de 6 caractères gardé par empreinte, valable
10 minutes ; commandes `/lier`, `/alertes`, `/delier` ; boutons « Je prends », « Résolu »,
« Diagnostic »). L'action est exécutée **au nom du compte lié**, avec son rôle et son périmètre ;
l'historique dit « Depuis Telegram ». **Table** : liens Telegram. **API** : `/api/v1/moi/telegram`
(ADR 0051).

## L'agent

**Rôle.** Sur chaque serveur supervisé (Linux ou Windows), relever les mesures locales et les
pousser au serveur, sans aucune dépendance (Python 3.8+, bibliothèque standard seulement).
**Modules** :

| Fichier | Rôle |
| --- | --- |
| `__main__.py` | ligne de commande : `python3 -m trans_dic1_agent [--config F] [--once \| --check]` |
| `config.py` | lecture de `agent.conf` (UTF-8 avec ou sans BOM), options, section `[actions]` |
| `enroll.py` | inscription automatique : empreinte locale de l'identifiant de machine, jeton partagé, attente d'approbation |
| `client.py` | client HTTPS : certificat et nom d'hôte toujours vérifiés (autorité interne possible), jeton dans l'en-tête |
| `agent.py` | la boucle : mesures, instantané, services, journaux, EDR, actions ; file **en mémoire, bornée**, des mesures non envoyées pendant une panne du serveur, renvoyées par lots au retour |
| `metrics.py`, `metrics_windows.py` | processeur, mémoire, disques, réseau, charge, durée de fonctionnement |
| `collectors/linux.py`, `windows.py` | lecture de `/proc` sous Linux, API Win32 par `ctypes` sous Windows |
| `discovery.py` | services découverts (systemd, services Windows) |
| `logs.py` | suivi incrémental des journaux d'authentification et d'accès web |
| `edr.py` | télémétrie de sécurité du poste (programmes, démarrages automatiques, comptes, fichiers, connexions) |
| `actions.py` | exécution des actions déclarées, sans interpréteur, durée bornée |
| `winacl.py` | contrôle des droits du fichier de jeton sous Windows |

**Version** 2.3.0, 197 tests. **Installation** : paquet systemd sous Linux, tâche planifiée SYSTEM
sous Windows (`install.ps1`), rôle Ansible pour un parc.

## L'interface web

**Rôle.** Tous les écrans, en React 19 construit par Vite. **Organisation** :

| Dossier | Contenu |
| --- | --- |
| `api/` | un fichier par domaine (`alerts.js`, `equipment.js`…) au-dessus de `client.js`, qui ajoute le jeton, renouvelle la session sur un 401 puis rejoue la requête, et traduit les erreurs de l'API |
| `auth/` | contexte d'authentification, jeton en mémoire, garde des routes par rôle, OIDC avec PKCE |
| `pages/` | 60 écrans et panneaux : tableau de bord, mur NOC, alertes, incidents, équipements, collecte, sondes, découverte, topologie, trafic, événements, sécurité, astreinte, rapports, page de statut… |
| `ui/` | composants partagés (fenêtre modale accessible `Modal`, tableaux, badges, graphiques) |
| `hooks/` | abonnement au flux SSE, chargement de données |

**Choix** : pas de bibliothèque de gestion d'état (le contexte React et les appels API suffisent),
formulaires dans des fenêtres modales accessibles (piège du focus, fermeture par Échap), libellés
en français, 423 tests (Vitest et Testing Library), analyse statique par oxlint.
