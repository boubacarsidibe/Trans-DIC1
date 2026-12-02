# Architecture globale

## Le style d'architecture : un monolithe modulaire

Le serveur est **un seul programme** (un fichier `trans-dic1-backend.jar`), découpé à l'intérieur en **modules métier** indépendants. C'est ce qu'on appelle un *monolithe modulaire*.

**Pourquoi pas des microservices ?** Le CRI est une petite équipe, sur un seul site, avec un seul serveur de supervision. Des microservices auraient imposé un réseau entre les services, une base par service, un bus de messages, un déploiement orchestré et autant de points de panne en plus, pour un gain nul à cette échelle. Le monolithe modulaire garde ce qui compte des microservices — des frontières nettes entre domaines — sans leur coût d'exploitation. Si un module devait un jour être sorti (par exemple la réception NetFlow, très gourmande), ses frontières sont déjà tracées.

**Comment les frontières sont tenues.** Les règles de dépendance entre modules sont écrites sous forme de tests **ArchUnit** (42 règles) : un module qui en appelle un autre qu'il n'a pas le droit de connaître fait échouer la compilation des tests. Quand deux modules doivent se parler sans dépendre l'un de l'autre, ils passent par un **événement applicatif** (par exemple, la remédiation publie `RemediationNeedsHuman` et l'astreinte l'écoute) ou par un **port** défini dans le module qui en a besoin (par exemple `MetricHistory` pour que les alertes lisent l'historique sans dépendre du module `monitoring`).

## Les couches à l'intérieur d'un module

Chaque module suit la même organisation en couches :

| Couche | Paquet | Rôle | Exemple |
| --- | --- | --- | --- |
| Présentation (API) | `controller` | reçoit la requête HTTP, vérifie le rôle (`@PreAuthorize`), valide les données (`@Valid`) | `AlertController` |
| Contrats | `dto` | objets échangés avec l'interface, jamais les entités | `AlertResponse` |
| Métier | `service` | les règles : ouvrir une alerte, calculer un débit, juger une inscription | `AlertEvaluationService` |
| Domaine | `domain` | les entités persistantes et leurs invariants | `Alert`, `Equipment` |
| Accès aux données | `repository` | requêtes en base (Spring Data JPA ou JDBC) | `AlertRepository` |

Les calculs délicats sont isolés dans des **classes pures**, sans base ni réseau, pour être vérifiés sur des cas écrits à la main : `InterfaceRate` (débit à partir de compteurs), `NetFlowDecoder` (décodage binaire), `CauseScoring` (score des causes), `IsolationForest` (détection d'anomalie), `RootCauseAnalyzer` (cause racine).

## Les modules du serveur

| Module | Responsabilité |
| --- | --- |
| `security` | comptes, mots de passe, jetons JWT, double authentification (TOTP), annuaire LDAP, OIDC, jetons d'API |
| `access` | périmètre par site : quels sites et équipements chaque compte peut voir |
| `audit` | journal d'audit inaltérable de toutes les actions sensibles |
| `inventory` | sites, équipements, interfaces, services, topologie, dépendances entre services, hyperviseurs |
| `collection` | agent (inscription, mesures, inventaire), SNMP, sondes sans agent, découverte, proxys de site, connecteur d'hyperviseur, modèles d'équipement |
| `flow` | réception et agrégation NetFlow v5/v9, détection de balayages |
| `events` | réception syslog et traps SNMP, règles d'événements |
| `monitoring` | stockage des mesures, agrégats horaires, rétention, historique |
| `alerting` | règles d'alerte, évaluation, incidents, maintenance, détections avancées (anomalies, prévisions, seuils adaptatifs) |
| `diagnostic` | causes probables d'une alerte, cause racine sur le graphe des dépendances |
| `remediation` | actions correctives : politiques, exécutions, vérification |
| `oncall` | plannings d'astreinte, rotations, chaîne d'escalade |
| `reporting` | notifications (e-mail, Telegram, Teams, Slack, webhook, syslog), rapports CSV et PDF, rapports planifiés |
| `overview` | tableau de bord, score de santé, mises à jour en direct (SSE) |
| `statuspage` | pages de statut publiques ou internes |
| `threat` | sécurité des journaux : attaques web, force brute, comportements inhabituels, repères MITRE ATT&CK |
| `impact`, `postmortem`, `risk`, `chatops` | analyse d'impact, post-mortem d'incident, risque de panne à 24 h, prise en charge depuis Telegram |
| `common` | briques partagées : verrou des tâches planifiées, résolution des secrets, périmètre, événements communs |

## Diagramme de composants

Le diagramme suivant montre les composants et leurs interfaces : l'interface web et l'agent **requièrent** chacun une interface que le serveur **fournit** (notation « boule et douille »), et le serveur utilise la base PostgreSQL et les systèmes extérieurs.

![Diagramme de composants UML de Trans-DIC1](../diagrammes/composants.svg)

Deux API distinctes sont exposées, chacune avec sa propre chaîne de sécurité :

- **`/api/v1/**`** pour l'interface web et les outils tiers : authentification par jeton JWT d'un utilisateur (ou jeton d'API), droits selon le rôle et le périmètre de sites ;
- **`/api/v1/agent/**`** pour les agents : authentification par le jeton propre à chaque agent, qui n'ouvre rien d'autre. L'inscription automatique (`/api/v1/agent/enroll`) et les proxys de site (`/api/v1/proxy/**`) ont encore leur propre chaîne.

## Diagramme de déploiement

![Diagramme de déploiement UML de Trans-DIC1](../diagrammes/deploiement.svg)

Ce qu'il faut retenir du déploiement :

- **Tout le serveur tient sur une machine Linux**, en conteneurs Docker décrits par `docker-compose.prod.yml` : un proxy Nginx (TLS et en-têtes de sécurité), l'interface servie par Nginx, le serveur Java, PostgreSQL, une sauvegarde planifiée et l'outillage d'exploitation (Prometheus, Alertmanager, Grafana, Jaeger). Un chart Helm existe aussi pour Kubernetes.
- **Le serveur n'ouvre jamais de connexion vers un serveur supervisé.** C'est l'agent qui appelle le serveur, en HTTPS sortant, pour envoyer ses mesures et relever ses actions. Aucun port n'est à ouvrir sur les machines supervisées, ce qui simplifie le pare-feu et réduit la surface d'attaque.
- **Les équipements réseau**, eux, sont interrogés en SNMP (le serveur va lire) et envoient d'eux-mêmes leurs traps, leurs messages syslog et leurs flux NetFlow vers des ports UDP du serveur.

## Le chemin d'une donnée, de bout en bout

Une mesure suit toujours le même chemin, quelle que soit son origine :

1. **Elle est produite** : relevée par l'agent sur un serveur, lue en SNMP sur un commutateur, obtenue par une sonde, ou lue sur l'API de l'hyperviseur.
2. **Elle entre par un point unique**, `MeasureIngestionService`, qui la valide (équipement connu, valeur plausible, horodatage cohérent) et la note (`GOOD`, `DEGRADED`, `BAD`).
3. **Elle est stockée** dans la table `metric`, partitionnée par mois, puis agrégée par heure ; les mesures brutes sont gardées 30 jours, les agrégats plus longtemps.
4. **Elle est évaluée** contre les règles d'alerte qui s'appliquent à l'équipement. Une mesure de mauvaise qualité est conservée mais n'ouvre ni ne ferme rien.
5. **Si une alerte s'ouvre**, elle est rattachée à un incident, les notifications sont écrites dans une table d'envoi (dans la même transaction), l'astreinte est prévenue, l'action corrective éventuelle est demandée à l'agent, et les écrans ouverts sont avertis en direct.

Les chapitres 5 à 8 détaillent chacune de ces étapes.

## Les décisions d'architecture (ADR)

Chaque choix structurant est consigné dans un **ADR** (*Architecture Decision Record*) dans `docs/adr/` : le contexte, les options envisagées, la décision, ses conséquences et ses limites. Il y en a 57. Quelques-uns à connaître pour la soutenance :

| ADR | Décision |
| --- | --- |
| 0004 | Mesures dans une table PostgreSQL partitionnée par mois, avec agrégats horaires et rétention |
| 0006 | Agent qui pousse ses mesures (plutôt qu'un serveur qui interroge chaque machine) ; mises à jour en direct par SSE |
| 0018 | Périmètre d'accès par site, appliqué à chaque requête |
| 0021 | Réception syslog et traps : seules les adresses d'équipements inventoriés sont acceptées |
| 0024 | Diagnostic déterministe : chaque cause porte ses preuves, aucun modèle externe |
| 0032, 0033 | Collecte NetFlow agrégée par minute ; détection de balayages par entropie |
| 0039 | Regroupement des alertes en incidents : un fait, une notification |
| 0050, 0057 | Actions correctives : le serveur ne transmet qu'un nom, la commande est écrite sur la machine ; vérification après l'action et limite de fréquence |
| 0054 | Inscription automatique des agents par jeton partagé |
| 0055 | Connecteur d'hyperviseur derrière un port (Proxmox VE implémenté) |
| 0056 | Services découverts par l'agent et cause racine par descente de la chaîne des dépendances |
