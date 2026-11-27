# Comment tout s'assemble

Les chapitres précédents ont décrit les pièces une à une. Celui-ci les remet ensemble : comment le
serveur démarre, comment les modules coopèrent sans se connaître, ce qui se passe **à travers tous
les modules** pendant une vraie panne, comment la plateforme se configure, se déploie sur le serveur
du CRI, installe ses agents sur le parc et se met à jour.

## Les trois briques et leurs liens

```mermaid
flowchart LR
  subgraph Navigateur
    UI["Interface React<br/>(jeton en mémoire)"]
  end
  subgraph Serveur["Serveur de supervision (Docker Compose)"]
    PX["proxy<br/>Nginx TLS 443"]
    FE["frontend<br/>Nginx fichiers statiques"]
    BE["backend<br/>Spring Boot 8080"]
    DB[("postgres<br/>PostgreSQL 16")]
    BK["backup<br/>dump chiffré"]
    OBS["Prometheus · Grafana<br/>Alertmanager · Jaeger"]
  end
  subgraph Parc["Parc supervisé"]
    AG["Agent Python<br/>Linux · Windows"]
    NET["Routeurs, commutateurs,<br/>pare-feu, bornes"]
    PVE["Proxmox VE"]
    SVC["Sites web, DNS,<br/>services TCP"]
  end
  UI -- "HTTPS + SSE" --> PX
  PX --> FE
  PX -- "/api" --> BE
  BE --> DB
  BK --> DB
  OBS -. "métriques, traces" .- BE
  AG -- "HTTPS sortant :<br/>mesures, journaux, EDR" --> PX
  BE -- "SNMP 161" --> NET
  NET -- "syslog 1514, traps 1162,<br/>NetFlow 2055" --> BE
  BE -- "API REST 8006" --> PVE
  BE -- "ICMP, TCP, HTTP(S), DNS" --> SVC
```

Deux réseaux Docker séparent les rôles : `front` relie le proxy, l'interface, le serveur et
l'observabilité ; `back`, déclaré **interne** (aucune sortie vers l'extérieur), relie seulement le
serveur, la base et la sauvegarde. La base n'est donc joignable que par le serveur. Tous les
conteneurs tournent en système de fichiers **en lecture seule**, sans privilège supplémentaire
(`no-new-privileges`, `cap_drop: ALL`), avec redémarrage automatique et journaux bornés.

## Le démarrage du serveur, pas à pas

Quand le conteneur `backend` démarre, Spring Boot enchaîne :

1. **La configuration** est lue : `application.properties`, surchargé par
   `application-prod.properties` (profil `prod`), surchargé par les **variables d'environnement**
   du fichier `.env.prod` du serveur. Les valeurs obligatoires manquantes (`JWT_SECRET`,
   `DATABASE_PASSWORD`…) arrêtent le démarrage avec un message clair, plutôt qu'un serveur à moitié
   configuré.
2. **La base** : la connexion est ouverte (pool HikariCP), puis **Flyway** applique les migrations
   manquantes. Une migration modifiée après coup arrête tout (somme de contrôle).
3. **Le contexte Spring** : les quelque 240 composants (services, contrôleurs, configurations) et 59
   dépôts des 22 modules sont créés et reliés par injection de dépendances. Chaque chaîne de sécurité est montée (utilisateurs, agents, proxys,
   inscription, métriques Prometheus).
4. **Le premier administrateur** : si le compte décrit par l'environnement
   (`BOOTSTRAP_ADMIN_USERNAME`, `_EMAIL`, `_PASSWORD`) n'existe pas encore, `AdminBootstrap` le crée
   avec le rôle administrateur. Sans ces variables, rien n'est créé : il n'existe aucun compte par
   défaut au mot de passe connu.
5. **Les partitions** des mesures sont vérifiées et créées pour les trois mois à venir.
6. **Les récepteurs** activés ouvrent leurs ports : syslog (UDP et TCP 1514), traps (UDP 1162),
   NetFlow (UDP 2055). Des ports non privilégiés : le conteneur n'a pas besoin des droits root ; la
   redirection depuis 514 et 162 se fait sur l'hôte si les équipements ne savent pas changer de
   port.
7. **Les tâches planifiées** démarrent : collecte SNMP et sondes (chaque équipement à son
   intervalle), surveillance du silence des agents, résumés horaires, détections, escalades, relais
   d'événements, purge, rapports planifiés. Chacune passe par `JobGuard`.
8. **L'état de santé** (`/actuator/health`) passe à `UP`. Docker Compose attend cet état
   (`condition: service_healthy`) avant de démarrer le proxy : aucun utilisateur n'atteint un
   serveur qui n'est pas prêt.

## Comment les modules se parlent sans se connaître

Trois mécanismes, choisis selon le besoin, tous vérifiés par ArchUnit :

| Mécanisme | Quand | Exemple |
| --- | --- | --- |
| **appel direct** | un module dépend légitimement d'un autre (sens autorisé) | `collection` appelle `MeasureIngestionService` puis `AlertEvaluationService` |
| **port** (interface dans `common`, implémentation dans un module) | un module a besoin d'une information d'un module qu'il n'a pas le droit de connaître | `alerting` lit l'historique par `MetricHistory`, implémenté par `monitoring` ; tous lisent le périmètre par `SiteScope`, implémenté par `access` |
| **événement applicatif** | un module signale un fait ; d'autres réagissent, sans que l'émetteur les connaisse | `alerting` publie `AlertChangedEvent` ; `reporting`, `oncall`, `overview`, `remediation` l'écoutent |

```mermaid
flowchart LR
  AL["alerting"] -- "AlertChangedEvent<br/>AlertActivityEvent" --> RP["reporting<br/>(notifications)"]
  AL -- "AlertChangedEvent" --> OC["oncall<br/>(astreinte)"]
  AL -- "AlertActivityEvent" --> OV["overview<br/>(SSE, outbox)"]
  AL -- "AlertChangedEvent" --> RM["remediation"]
  RM -- "RemediationNeedsHuman" --> OC
  FL["flow"] -- "NetworkScanDetected" --> TH["threat"]
  MO["monitoring"] -- "MetricIngestedEvent" --> AL
  X["tous les modules"] -- "AuditRequested" --> AU["audit"]
```

Les écouteurs qui écrivent (audit, notifications) s'exécutent **dans la transaction** de
l'émetteur : si l'alerte n'est finalement pas enregistrée, ni l'audit ni la notification ne
subsistent. Ceux qui informent l'extérieur (SSE) attendent la **validation**
(`AFTER_COMMIT`) : on n'annonce jamais un changement qui pourrait être annulé.

## Une panne suivie de bout en bout

Voici, minute par minute, ce que fait chaque module lorsque le commutateur d'étage du bâtiment B
tombe à 3 h 07 un dimanche, entraînant les deux serveurs qui sont derrière lui. C'est le scénario
le plus complet de la plateforme : il traverse quinze modules.

**3 h 07 min 10 s — les premiers signes.**

- `events` : le routeur de cœur envoie un **trap `linkDown`** sur son port Gi0/12. `SnmpTrapReceiver`
  le reçoit, `EventSourceDirectory` vérifie que l'adresse est celle d'un équipement connu,
  `TrapDecoder` traduit l'OID, l'événement est enregistré (`network_event`). Une règle d'événements
  « linkDown sur un équipement de cœur → alerte critique » ouvre une alerte `EVENT`.
- `flow` : les conversations vers le bâtiment B disparaissent des agrégats de la minute.

**3 h 08 — la collecte constate.**

- `collection` : la collecte SNMP du commutateur échoue (délai dépassé) ; après les tentatives
  configurées, `CollectionAlertService` ouvre une **alerte de collecte** `COLLECTION`.
- `collection` : les agents des deux serveurs ne peuvent plus joindre la plateforme ; ils gardent
  leurs mesures en mémoire. Côté serveur, `AgentWatchdogService` constate leur silence après le délai
  prévu et ouvre deux alertes de collecte.
- `alerting` : `AlertCorrelationService` regarde la **topologie** : le commutateur est l'amont des
  deux serveurs. Les deux alertes des serveurs sont **rattachées** à celle du commutateur, qui devient
  l'**alerte racine**. Les alertes rattachées ne notifient pas pour elles-mêmes.
- `alerting` : `IncidentGroupingService` réunit l'alerte du trap, l'alerte racine et les alertes
  rattachées dans **un seul incident** (même équipement, voisins à moins de deux liens, dans la
  fenêtre de dix minutes), chaque rattachement portant sa raison en clair.

**3 h 08 min 30 s — prévenir la bonne personne.**

- `reporting` : `NotificationDispatchService` reçoit `AlertChangedEvent`. Le port `IncidentGrouping`
  lui dit que l'incident a déjà notifié : **une seule notification** part pour tout le fait.
- `oncall` : `OnCallResolver` détermine qui est de garde ce dimanche pour le site du bâtiment B
  (rotation hebdomadaire, sauf garde explicite). `OnCallEscalationService` prévient la personne
  **principale** sur ses canaux préférés (Telegram et courriel), et enregistre l'étape
  (`oncall_alert_step`).
- `reporting` : la file *outbox* envoie ; le message Telegram porte les boutons « Je prends »,
  « Résolu », « Diagnostic ».
- `overview` : le signal SSE part après validation ; le **mur du NOC** et les tableaux de bord ouverts
  rechargent et passent au rouge. Le score de santé des trois équipements chute.
- `statuspage` : le composant public « Réseau du bâtiment B » passe en **panne partielle** ; si la
  page est réglée ainsi, un incident public est ouvert automatiquement.
- `remediation` : la règle de collecte du commutateur n'a pas de politique (jamais d'action
  automatique sur un équipement réseau) : rien ne se passe.

**3 h 14 — personne n'a réagi.**

- `oncall` : le délai d'escalade (plus court parce que l'alerte est critique) est dépassé ; la
  personne **secondaire** est prévenue. L'étape est enregistrée : si la tâche repasse, elle ne
  prévient pas deux fois.

**3 h 16 — la prise en charge, depuis le téléphone.**

- `chatops` : la secondaire appuie sur « Je prends ». Le compte Telegram est lié à son compte de la
  plateforme ; `ChatOpsService` exécute la prise en charge **en son nom**, avec son rôle et son
  périmètre. L'alerte passe `IN_PROGRESS`, l'historique dit « Depuis Telegram », l'audit porte son
  nom. Le message Telegram est mis à jour (« Prise en charge par awa à 03:16 »).
- Elle appuie sur « Diagnostic ». `diagnostic` répond : cause la plus probable « événement réseau
  linkDown sur le routeur de cœur, port Gi0/12, 50 secondes avant l'ouverture » (force 1,0), puis
  « changement récent : lien de topologie modifié vendredi » (0,6). `impact` liste ce qui est touché :
  les deux serveurs, le service intranet, aucun équipement redondant.

**3 h 40 — la réparation.** Le technicien rebranche le câble du port Gi0/12.

- `events` : trap `linkUp` reçu et enregistré.
- `collection` : la collecte SNMP du commutateur réussit ; l'alerte de collecte **se résout
  d'elle-même**. Les agents des deux serveurs rejoignent la plateforme et **vident leur file** de
  mesures ; les mesures en retard sont stockées pour l'historique, et leurs alertes rattachées se
  résolvent.
- `alerting` : l'incident se ferme quand sa dernière alerte est résolue.
- `statuspage` : le composant repasse « opérationnel » ; l'incident public est clos.

**Le lundi matin — rendre compte et apprendre.**

- `diagnostic` : la responsable confirme la cause « linkDown » ; `CauseWeightLearning` enregistre la
  confirmation **et les refus** des autres causes proposées.
- `postmortem` : le post-mortem de l'incident montre la chronologie complète (trap, alertes,
  notifications, escalade, prise en charge à +9 minutes, réparation à +33 minutes) et ses constats :
  « prise en charge hors objectif de 15 minutes : la principale n'a pas répondu », « cause confirmée »,
  « composant public touché et communiqué ». PDF imprimable.
- `reporting` : le rapport mensuel de disponibilité du site B compte 33 minutes d'indisponibilité ;
  `postmortem` met à jour le MTTA et le MTTR du service intranet.
- `risk` : la nuit suivante, le modèle de risque apprend une panne de plus pour le commutateur.
- `audit` : chaque geste — prise en charge, commentaire, confirmation — y est, avec son auteur.

## La configuration

Tout ce qui change d'une installation à l'autre est une **variable d'environnement** ; rien n'est
compilé dans l'image. Une même image passe ainsi du staging à la production. Les principales :

| Domaine | Variables (exemples) |
| --- | --- |
| identité | `JWT_SECRET`, `JWT_EXPIRATION_SECONDS`, `BOOTSTRAP_ADMIN_*`, `AUTH_LOCAL_ENABLED`, `OIDC_*`, `LDAP_*` |
| base | `DATABASE_HOST`, `DATABASE_PORT`, `DATABASE_NAME`, `DATABASE_USER`, `DATABASE_PASSWORD` |
| courriel et canaux | `SMTP_HOST`, `SMTP_PORT`, `NOTIFICATION_FROM`, `PUBLIC_URL`, références `env:` des webhooks |
| récepteurs | `EVENTS_SYSLOG_ENABLED`, `EVENTS_SNMP_TRAP_ENABLED`, `FLOW_ENABLED`, ports et limites |
| collecte | intervalle SNMP par défaut, délais, plages de découverte autorisées, `COLLECTION_HYPERVISOR_*` |
| détections | `ALERT_ANOMALY_SENSITIVITY`, `FORECAST_KEYS`, fenêtres et seuils de chaque détection |
| conservation | `FLOW_RETENTION_DAYS`, `EVENTS_RETENTION_DAYS`, `THREAT_RETENTION_DAYS` |
| secrets référencés | `SNMP_COMMUNITY_*`, `PVE_TOKEN_*`, `SIEM_SYSLOG`, `TELEGRAM_BOT_TOKEN`… |

Les récepteurs, NetFlow, OIDC, LDAP, Telegram et le relais entre instances sont **coupés par
défaut** : une installation neuve n'ouvre aucun port et ne contacte aucun service qu'on n'a pas
demandé.

## Déployer le serveur

`deploy/deploy.sh <étiquette>` sur le serveur du CRI :

1. télécharge (ou construit) les images étiquetées par la version, par exemple `1.4.0` ou le hash du
   commit ;
2. démarre la pile avec `docker compose up -d --wait` et attend que chaque service soit **sain** ;
3. lance le **test de fumée** (`deploy/smoke-test.sh`) : le parcours réel à travers le proxy, la
   santé de chaque conteneur, l'absence de processus root, l'absence de secret dans les images —
   sans jamais afficher la valeur d'un secret ;
4. si une étape échoue, **revient seul** à l'étiquette précédente, mémorisée dans
   `deploy/.deployed-tag`, et le dit.

La base n'est pas recréée : Flyway la met à niveau au démarrage. Une **sauvegarde** chiffrée est
faite chaque nuit par le conteneur `backup` (dump PostgreSQL chiffré, rotation, restauration de
contrôle sur une base jetable pour prouver que le dump est lisible, ADR 0009).

## La chaîne de livraison

Sans service de CI hébergé, la chaîne tourne sur le serveur de staging (`scripts/pipeline`) : un
minuteur systemd regarde toutes les 5 minutes si `develop` a avancé sur le dépôt distant et, si oui
(un verrou empêche deux exécutions simultanées) :

1. **tests** : la série exigée avant chaque fusion (serveur, interface, agent) ;
2. **construction** des images, étiquetées par le commit (un artefact immuable par version) ;
3. **analyse de vulnérabilités** par Trivy : une faille critique corrigeable arrête la livraison ;
4. **publication** dans le registre ;
5. **déploiement automatique en staging** par `deploy.sh`, avec retour arrière automatique.

La promotion en production est une décision humaine (`scripts/pipeline/promote.sh`), qui déploie en
production l'étiquette éprouvée en staging. Des exemples prêts à l'emploi sont fournis pour GitHub
Actions et GitLab CI (`deploy/ci`). Avant chaque fusion, le développeur lance `scripts/verify-all.ps1` :
contrôles du dépôt, validation des fichiers Compose, `mvnw verify` (tests, couverture JaCoCo,
formatage Spotless), lint et construction de l'interface, tests de l'agent, recherche de secrets
(gitleaks), analyse Trivy du dépôt, tests de bout en bout Playwright.

## Installer les agents sur le parc

Trois façons, selon la taille du parc :

- **à la main**, sur une machine : `install.sh` (Linux, service systemd durci) ou `install.ps1`
  (Windows, tâche planifiée SYSTEM) ;
- **à l'installation d'une machine neuve** : un fichier *cloud-init* (`deploy/cloud-init`) qui
  installe et inscrit l'agent au premier démarrage d'une VM ;
- **sur tout un parc**, par **Ansible** (`deploy/ansible`, rôle `trans_dic1_agent`).

Le rôle Ansible est écrit pour qu'on ne puisse pas « piéger tout le monde » :

1. l'**empreinte SHA-256** du paquet est vérifiée sur la machine de contrôle, puis **à nouveau
   après la copie** sur chaque machine (un paquet altéré en route est refusé) ;
2. un **jeton d'inscription** n'est exigé que pour une machine jamais inscrite, déposé dans un dossier
   temporaire, puis **supprimé** ; la machine reçoit ensuite son **jeton personnel**, et celui-ci est
   approuvé (ou non) par un administrateur dans la plateforme ;
3. les **actions correctives** autorisées sont écrites dans la configuration locale, et sous Linux
   des règles `sudo` limitées **aux commandes exactes** sont posées ;
4. le déploiement avance **par vagues** (`serial: ['10%', '100%']`) avec `max_fail_percentage: 0` :
   d'abord 10 % des machines ; **une seule erreur arrête tout** avant le reste du parc.

Les mises à jour suivent le même chemin : le rôle compare la version installée et ne touche que les
machines en retard.

## Superviser la supervision

La plateforme se surveille elle-même (chapitre 18) : Prometheus lit `/actuator/prometheus` (protégé
par un jeton comparé en temps constant), Grafana montre les mesures reçues et rejetées, la file de
notifications, les tâches planifiées et leurs échecs, la file d'événements non publiés ;
Alertmanager prévient si la plateforme elle-même va mal (plus aucune mesure reçue, notifications
en échec, tâche bloquée) ; Jaeger reçoit les traces OpenTelemetry, qui suivent une requête de
l'interface jusqu'aux requêtes SQL, avec l'identifiant de corrélation repris dans les journaux au
format ECS.
