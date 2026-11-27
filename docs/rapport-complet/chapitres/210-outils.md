# Les outils utilisés et leur rôle

Ce chapitre répond, outil par outil, à trois questions : **qu'est-ce que c'est**, **à quoi ça sert en général**, et **où et comment Trans-DIC1 s'en sert**. Les versions sont celles du code actuel.

## Le serveur (backend)

| Outil | Ce que c'est | À quoi il sert dans Trans-DIC1 |
| --- | --- | --- |
| **Java 21** (Eclipse Temurin) | langage et machine virtuelle, version à support long (LTS) | langage du serveur ; les *records* décrivent les contrats d'API, `java.net.http.HttpClient` sert aux appels sortants (Proxmox, webhooks) |
| **Spring Boot 4.1** | cadre d'application Java qui assemble serveur web, injection de dépendances, configuration et tâches planifiées | squelette du serveur : chaque module est un ensemble de *beans* Spring ; `@Scheduled` lance les collectes périodiques (SNMP, sondes, hyperviseur, vérifications) |
| **Spring Web MVC** | couche web de Spring (contrôleurs REST) | les 56 contrôleurs de l'API `/api/v1/**`, sérialisation JSON avec **Jackson** |
| **Spring Data JPA / Hibernate** | correspondance objet-relationnel : une classe Java = une table | les 60 entités (`Equipment`, `Alert`, `Metric`…) et leurs requêtes ; `@DynamicUpdate` pour n'écrire que les colonnes modifiées |
| **JdbcTemplate** | accès SQL direct de Spring | les requêtes massives ou récursives : topologie (requêtes récursives), agrégats de flux, insertions par lots |
| **Bean Validation** (Jakarta) | annotations de validation (`@NotBlank`, `@Size`, `@Pattern`) | validation de chaque donnée reçue par l'API avant tout traitement |
| **Spring Security** | cadre de sécurité : authentification, autorisation, filtres | quatre chaînes de sécurité séparées (utilisateurs, agents, inscription, proxys) ; `@PreAuthorize` sur chaque point d'entrée |
| **OAuth2 Resource Server** (Spring) | validation de jetons émis par un fournisseur d'identité | connexion unique OIDC (Keycloak ou fournisseur du CRI) |
| **JNDI** (inclus dans le JDK) | interface Java d'accès aux annuaires | connexion par l'annuaire LDAP / Active Directory de l'école, sans bibliothèque ajoutée |
| **Bucket4j 8.21** | limitation de débit par « seau à jetons » | limite les tentatives de connexion et d'inscription par adresse (anti-force brute) |
| **SNMP4J 3.13** | bibliothèque Java du protocole SNMP (v1, v2c, v3) | lecture SNMP des équipements (collecte, découverte, interfaces, LLDP) et réception des traps |
| **Spring Mail** (Jakarta Mail) | envoi d'e-mails par SMTP | notifications et rapports planifiés par e-mail |
| **OpenPDF 3.0** | génération de documents PDF | rapports de disponibilité et post-mortems d'incident en PDF |
| **springdoc-openapi 3.1** | génère la description OpenAPI de l'API et l'interface Swagger | contrat `docs/api/openapi.yaml` versionné ; types TypeScript de l'interface générés depuis ce contrat |
| **Spring Boot Actuator** | points de santé et de métriques d'une application Spring | `/actuator/health` (sonde de vie du conteneur), `/actuator/prometheus` (métriques) |
| **Micrometer + Prometheus** | façade de métriques et son export au format Prometheus | métriques techniques et métier : alertes actives, mesures reçues, file des notifications, événements rejetés |
| **Micrometer Tracing + OpenTelemetry** | traçage distribué des requêtes | chaque requête porte un identifiant de corrélation, exporté vers Jaeger (OTLP) |
| **Flyway** | gestion versionnée du schéma de base | 65 migrations SQL (`V1__…` à `V65__…`) appliquées au démarrage ; une migration publiée n'est jamais modifiée |
| **Pilote PostgreSQL (JDBC)** | connexion Java à PostgreSQL | accès à la base ; écoute `LISTEN/NOTIFY` pour le temps réel |
| **Maven** (wrapper `mvnw`) | outil de construction Java | compile, lance les tests, mesure la couverture, vérifie le format |

## La base de données

| Outil | Ce que c'est | À quoi il sert |
| --- | --- | --- |
| **PostgreSQL 16** | base relationnelle libre | toutes les données : inventaire, mesures, alertes, audit |
| Partitionnement natif | découpage d'une table en sous-tables | la table `metric` est partitionnée par mois : supprimer un mois expiré est instantané, sans `DELETE` massif |
| Index partiels et contraintes | règles vérifiées par la base | garantissent par exemple « une seule alerte active par équipement et règle » ou « une seule demande de redémarrage en attente par VM », même en cas de requêtes simultanées |
| `LISTEN` / `NOTIFY` | messagerie intégrée à PostgreSQL | relais des événements temps réel entre instances du serveur (motif *outbox*) |
| Requêtes récursives (`WITH RECURSIVE`) | parcours de graphe en SQL | calcul de tout l'aval d'un équipement dans la topologie |

## L'interface web (frontend)

| Outil | Ce que c'est | À quoi il sert |
| --- | --- | --- |
| **React 19** | bibliothèque d'interfaces par composants | la soixantaine d'écrans et de panneaux de l'application |
| **Vite 8** | serveur de développement et outil de construction | rechargement instantané en développement, fichiers optimisés pour la production |
| **React Router 7** | navigation entre pages d'une application monopage | les routes (`/equipements`, `/alertes`, `/regles`…) et les routes protégées par rôle |
| **Axios** | client HTTP | appels à l'API avec le jeton JWT, renouvellement automatique du jeton expiré |
| **Recharts 3** | graphiques React | courbes d'historique, tableau de bord, trafic |
| **Tailwind CSS 4** | classes utilitaires de mise en page | mise en page des écrans, thème clair et sombre |
| **lucide-react** | jeu d'icônes | icônes des menus et boutons |
| **EventSource (SSE)** | flux d'événements serveur vers navigateur | l'écran des alertes se met à jour sans recharger la page |
| **openapi-typescript** | génère des types TypeScript depuis un contrat OpenAPI | types `src/types/api.d.ts` alignés sur le serveur |

## L'agent

| Outil | Ce que c'est | À quoi il sert |
| --- | --- | --- |
| **Python 3.8+**, bibliothèque standard seulement | langage installé sur la plupart des serveurs | l'agent n'a **aucune dépendance** à installer : rien à mettre à jour, rien à compromettre par la chaîne d'approvisionnement |
| `urllib`, `ssl`, `json` | HTTP, TLS, JSON | envoi des mesures en HTTPS, vérification du certificat du serveur |
| `/proc`, `os`, `shutil` (Linux) | lecture du système | processeur, mémoire, disques, réseau, processus |
| `ctypes` (Windows) | appel direct des API Windows | mesures Windows, liste des services (`EnumServicesStatusExW`), ports en écoute (`GetExtendedTcpTable`) |
| `subprocess` (sans shell) | lancement d'un programme | actions correctives : la commande écrite dans la configuration, jamais interprétée par un shell |
| `hmac`, `hashlib` | empreintes cryptographiques | identifiant de machine (empreinte de `/etc/machine-id` ou de `MachineGuid`) pour l'inscription |
| **systemd** / **Planificateur de tâches** | gestionnaires de services | l'agent démarre avec la machine, durci (comptes sans privilège, système en lecture seule) |

## Exploitation et déploiement

| Outil | Ce que c'est | À quoi il sert |
| --- | --- | --- |
| **Docker** et **Docker Compose** | conteneurs et leur description | `docker-compose.yml` (développement), `docker-compose.prod.yml` (production) |
| **Nginx 1.27** | serveur web et proxy inverse | TLS, en-têtes de sécurité, service de l'interface, relais vers le serveur Java |
| **Helm** | paquets d'application pour Kubernetes | chart `deploy/helm` pour un déploiement sur Kubernetes |
| **Ansible** | automatisation de configuration par SSH ou WinRM | installe et met à jour l'agent sur tout un parc, par vagues, avec vérification d'empreinte ; déploie les actions correctives |
| **cloud-init** | configuration d'une VM à son premier démarrage | une VM naît supervisée : l'agent s'installe et s'inscrit tout seul |
| **Prometheus 3.5** | base de séries temporelles qui va lire les métriques | surveille la plateforme elle-même (pas le parc) |
| **Alertmanager 0.28** | routage des alertes de Prometheus | prévient l'équipe si la plateforme elle-même va mal |
| **Grafana 12.1** | tableaux de bord | tableaux d'exploitation de la plateforme |
| **Jaeger 2.9** | visualisation des traces | suivre une requête lente à travers le serveur et la base |
| **Keycloak 26.3** | fournisseur d'identité OIDC | connexion unique en développement (et modèle pour celle du CRI) |
| **Mailpit** | faux serveur SMTP | voir les e-mails envoyés en développement, sans les envoyer |

## Qualité, tests et méthode

| Outil | Ce que c'est | À quoi il sert |
| --- | --- | --- |
| **JUnit 5**, **Mockito**, **AssertJ** | tests Java | 1 551 tests du serveur |
| **Embedded PostgreSQL** | vrai PostgreSQL lancé par les tests | les tests d'intégration tournent sur PostgreSQL, pas sur une base imitée |
| **GreenMail** | faux serveur SMTP pour les tests | vérifier le contenu des e-mails envoyés |
| **ArchUnit** | tests de règles d'architecture | 42 règles de dépendance entre modules et couches |
| **JaCoCo** | mesure de couverture | seuils imposés : 80 % des lignes, 60 % des branches (atteint : 90,7 % et 75,4 %) |
| **Spotless** + google-java-format | formatage automatique | style de code uniforme, vérifié avant chaque commit |
| **Vitest** + **Testing Library** + jsdom | tests de l'interface | 423 tests, écrits du point de vue de l'utilisateur (rôles, libellés) |
| **Playwright** | tests de bout en bout dans un navigateur | parcours complets sur la pile réelle |
| **oxlint** | analyse statique JavaScript | règles React, détection d'erreurs |
| **unittest** (Python) | tests de l'agent | 197 tests, sous Windows et Linux |
| **ansible-lint**, **yamllint** | vérification des fichiers Ansible et YAML | profil « production » d'ansible-lint sans erreur |
| **Git**, Conventional Commits, hooks | gestion de versions et règles de commit | messages normalisés vérifiés par un hook ; lint et format avant commit |
| **Dependabot**, **gitleaks**, **trivy** | veille et analyse de sécurité | dépendances à jour, aucun secret commité, image sans vulnérabilité connue |
| **ADR** (Markdown) | décisions d'architecture écrites | 58 décisions argumentées dans `docs/adr/` |
| **Mermaid**, **StarUML** | diagrammes | diagrammes du rapport et modèle UML du projet |
