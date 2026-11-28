# Décisions d'architecture (ADR)

Chaque décision structurante est consignée dans un ADR : contexte, options comparées, décision et conséquences. Un ADR accepté n'est pas réécrit. Une décision qui change donne un nouvel ADR, qui précise ou remplace l'ancien.

| ADR | Décision | Statut |
| --- | --- | --- |
| [0001](0001-application-stack.md) | Stack applicative : Java 21 et Spring Boot 4, React 19 et Vite 8, PostgreSQL 16, monorepo modulaire | acceptée |
| [0002](0002-build-versus-adopt.md) | Construire Trans-DIC1 plutôt qu'adopter une solution de supervision existante | acceptée |
| [0003](0003-integration-tests-on-real-postgresql.md) | Tests d'intégration sur un vrai PostgreSQL embarqué, sans Docker | acceptée, implémentée |
| [0004](0004-metrics-storage.md) | Stockage des métriques : partitionnement natif PostgreSQL | acceptée, implémentée |
| [0005](0005-authentication-and-refresh.md) | Authentification : jeton d'accès court et renouvellement par cookie avec rotation | acceptée, implémentée |
| [0006](0006-collection-realtime-runtime.md) | Exécution, collecte et temps réel : Java 21, SNMP4J, agent actif, SSE | acceptée, implémentée |
| [0007](0007-email-notifications.md) | Notifications par e-mail : événement, file en base, envoi différé | acceptée, implémentée |
| [0008](0008-events-outbox-channels.md) | Événements internes, file d'envoi (Outbox) et canaux webhook, Teams et Slack | acceptée, implémentée |
| [0009](0009-postgresql-backup.md) | Sauvegarde PostgreSQL : conteneur dédié, dump chiffré, restauration de contrôle | acceptée, implémentée |
| [0010](0010-observability.md) | Observabilité : Micrometer et Prometheus, logs ECS, traces OpenTelemetry | acceptée, implémentée |
| [0011](0011-deployment.md) | Déploiement : Compose de production derrière Nginx, retour arrière par étiquette | acceptée, implémentée |
| [0012](0012-agent.md) | Agent Trans-DIC1 : Python 3 sans dépendance, service systemd | acceptée, implémentée |
| [0013](0013-sla-par-site.md) | Disponibilité et SLA par site, maintenances exclues | acceptée, implémentée |
| [0014](0014-alert-correlation.md) | Regroupement des alertes de collecte sous une alerte racine | acceptée, implémentée |
| [0015](0015-anomaly-detection.md) | Détection d'anomalies des métriques par profil horaire | acceptée, implémentée |
| [0016](0016-broker.md) | Relais des événements entre instances par PostgreSQL LISTEN/NOTIFY | acceptée, implémentée |
| [0017](0017-oidc.md) | Connexion unique OIDC : client public PKCE, backend serveur de ressources | acceptée, implémentée (fournisseur réel à valider) |
| [0018](0018-perimetre-par-site.md) | Périmètre d'accès par site : port `SiteScope`, filtrage côté serveur partout | acceptée, implémentée |
| [0019](0019-sondes-actives.md) | Sondes actives sans agent (ICMP, TCP, HTTP(S), certificat TLS) lancées depuis le serveur, garde-fous SSRF | acceptée, implémentée (e2e et ping en conteneur à vérifier) |
| [0020](0020-prevision-saturation.md) | Prévision de saturation (disque, mémoire) par régression linéaire sur les moyennes horaires, alerte FORECAST | acceptée, implémentée |
| [0021](0021-evenements-reseau.md) | Récepteurs de traps SNMP et de syslog, authentification par adresse, règles d'événements vers alertes EVENT, expressions bornées | acceptée, implémentée (aucun émetteur réel essayé) |
| [0022](0022-modeles-equipement.md) | Bibliothèque de modèles d'équipement en fichiers JSON versionnés, valeur SNMP dérivée, application idempotente (aperçu = application) | acceptée, implémentée (aucun modèle validé sur matériel) |
| [0023](0023-agent-windows.md) | Agent Windows : même paquet Python, API Win32 par ctypes, contrôle de l'ACL du jeton, tâche planifiée SYSTEM | acceptée, implémentée (validée sur Windows 11 seulement, pas sur Windows Server) |
| [0024](0024-diagnostic-incident.md) | Diagnostic d'incident par règles déterministes : causes classées par un score documenté, preuves affichées, périmètre et confidentialité, sans apprentissage ni LLM | acceptée, implémentée (poids non validés sur incidents réels) |
| [0025](0025-astreinte.md) | Astreinte : plannings, gardes et rotations (heure d'été gérée), résolution déterministe, chaîne principal → secondaire avant les administrateurs, idempotente | acceptée, implémentée (pas de SMS ni d'appel : canaux existants seulement) |
| [0026](0026-page-de-statut.md) | Page de statut des services, interne ou publique : état déterministe des composants, disponibilité 90 jours, incidents, lecture publique en liste blanche (même 404, limitation par adresse, cache 30 s) | acceptée, implémentée (pas d'abonnement des usagers ; cache et limitation par instance) |
| [0027](0027-interfaces-reseau-et-sante.md) | Interfaces réseau par SNMP (découverte horaire puis relevé des compteurs, débit, erreurs, rejets, occupation par port), perte de paquets et gigue de la sonde ICMP, normale d'anomalie robuste aux incidents passés, latence anormale d'un service, score de santé par équipement et par site | acceptée, implémentée (jamais essayée sur du matériel réel) |
| [0054](0054-inscription-automatique-des-agents.md) | Inscription automatique des agents par jeton partagé à portée unique : chaîne de sécurité dédiée, empreinte locale de l'identifiant de machine (idempotence), garde-fous du jeton (expiration, compteur, plages, approbation), audit de chaque issue | acceptée, implémentée (installation essayée sous Windows 11 et WSL 1 contre un faux serveur ; ni systemd ni parc réel) |
| [0055](0055-connecteur-hyperviseur.md) | Connecteur d'hyperviseur derrière un port `HypervisorSource` (Proxmox VE ; vSphere et Hyper-V en squelettes) : jeton en lecture seule par référence `env:`, certificat toujours vérifié, garde anti-SSRF stricte, équipements sans doublon, lien VM → hôte suivi, alertes regroupées sous l'hôte, disparitions conservées | acceptée, implémentée (faux serveur Proxmox seulement, jamais un cluster réel) |
| [0056](0056-services-et-cause-racine.md) | Services découverts par l'agent et suivis en un clic sans toucher à sa configuration, dépendances entre services déclarées (cycles refusés, import CSV), cause racine par descente de la chaîne jusqu'à la panne la plus basse au même moment, classée par les poids appris, périmètre respecté | acceptée, implémentée (scénarios construits ; découverte Windows réelle, Linux simulée) |
| [0057](0057-correction-a-distance-enrichie.md) | Correction à distance enrichie : vérification après l'action (inefficace → astreinte prévenue, jamais relancée seule), limite de fréquence qui impose l'approbation, jamais sur un équipement réseau, catalogue d'actions commenté avec règles sudo exactes et rôle Ansible, redémarrage forcé d'une VM par un second jeton limité, sur approbation d'un autre administrateur | acceptée, implémentée (doubles et faux serveur ; jamais sous systemd ni contre un Proxmox réel) |
| [0058](0058-edr-leger.md) | EDR léger dans l'agent : programmes, démarrages automatiques, comptes, fichiers sensibles et connexions sortantes comparés à une ligne de base et à des indicateurs, constats rattachés à MITRE ATT&CK et jugés par un opérateur, alertes de sécurité | acceptée, implémentée (poste Windows 11 réel ; Linux sur arborescences construites) |
| [0059](0059-moindre-privilege-des-roles.md) | Moindre privilège : parc, sites, import, dépendances, suivi des services, maintenances et approbation des actions correctives réservés à l'administrateur ; règles, modèles, sécurité, modèle de risque et jetons lisibles par lui seul ; l'opérateur demande une maintenance, l'administrateur décide ; anciens jetons refusés à l'usage et tracés | acceptée, implémentée |
| [0060](0060-niveaux-de-support-et-escalade.md) | Niveaux de support N1/N2/N3 sur les opérateurs, niveau courant de l'alerte (astreinte, sinon preneur ; option critique au plus haut), journal d'intervention (notes et entrées automatiques), escalade manuelle motivée vers le niveau occupé suivant puis les administrateurs, renvoi, traçabilité dans la chronologie, l'audit, le post-mortem et les indicateurs ; coexistence avec l'astreinte | acceptée, implémentée |
| [0061](0061-suivi-automatique-des-services.md) | Suivi automatique des services : l'agent 2.3 remonte tous les services avec leur mode de démarrage (Linux et Windows), la plateforme suit d'office ceux qui démarrent automatiquement et sont vus démarrés, sans avalanche à la découverte ; ignorés retenus et réactivables ; alerte « devrait tourner » | acceptée, implémentée (découverte Windows réelle, Linux simulée) |

L'ADR 0008 a d'abord été publié sous le numéro 0007, déjà attribué aux e-mails : il a été renuméroté sans changement de décision.

## Écrire un nouvel ADR

1. Prendre le numéro suivant (`0013-sujet-court.md`), au même format :
   - titre `# ADR-0013 — Décision` ;
   - lignes Statut, Date, Précise ou Remplace ;
   - sections Contexte, Options, Décision, Conséquences.
2. Comparer au moins deux options, en disant ce qui est établi et ce qui ne l'est pas.
3. Ajouter la ligne au tableau ci-dessus dans la même Pull Request que le code concerné.
