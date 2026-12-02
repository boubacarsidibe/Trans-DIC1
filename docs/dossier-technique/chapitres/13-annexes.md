# Annexes

## Les ports réseau

| Port | Protocole | Sens | Usage |
| --- | --- | --- | --- |
| 443 | TCP (HTTPS) | navigateur et agents vers le serveur | interface web, API, envoi des agents |
| 161 | UDP (SNMP) | serveur vers équipements | collecte, découverte, interfaces, LLDP |
| 1162 | UDP (traps SNMP) | équipements vers serveur | traps et informs (162 en standard, privilégié) |
| 1514 | UDP (syslog) | équipements vers serveur | journaux (514 en standard, privilégié) |
| 2055 | UDP (NetFlow) | équipements vers serveur | flux v5 et v9 |
| 8006 | TCP (HTTPS) | serveur vers Proxmox VE | API de l'hyperviseur |
| 5432 | TCP | serveur vers PostgreSQL | base de données (réseau interne des conteneurs) |
| 636 / 443 | TCP | serveur vers annuaire | LDAPS, OIDC |
| 25 / 587 | TCP (SMTP) | serveur vers messagerie | e-mails |

## Glossaire

| Terme | Définition |
| --- | --- |
| ADR | *Architecture Decision Record* : document court qui consigne une décision d'architecture, ses options et ses limites |
| Agent | programme installé sur un serveur supervisé qui relève et envoie ses mesures |
| Agrégat horaire | moyenne, minimum et maximum d'un indicateur sur une heure |
| Alerte de collecte | alerte ouverte quand un équipement ou son agent ne répond plus |
| Astreinte | dispositif qui désigne, à chaque instant, qui doit être prévenu |
| Cause racine | la panne la plus basse de la chaîne des dépendances, qui explique les autres |
| CIDR | notation d'une plage d'adresses (`192.0.2.0/24`) |
| CUSUM | somme cumulée des écarts : méthode qui repère un changement de régime durable |
| Entropie de Shannon | mesure de la dispersion d'une répartition : basse si concentrée, maximale si uniforme |
| Escalade | passage au niveau suivant quand personne n'a réagi |
| Forêt d'isolement | méthode qui repère un point rare : plus il est facile à isoler par découpes aléatoires, plus il est anormal |
| Hystérésis | écart entre le seuil d'ouverture et le seuil de fermeture, pour éviter qu'une alerte clignote |
| Incident | regroupement des alertes d'une même panne |
| JWT | *JSON Web Token* : jeton signé qui prouve l'identité d'un utilisateur à chaque requête |
| LLDP | protocole par lequel chaque équipement annonce son identité à ses voisins de câble |
| MIB | dictionnaire qui donne le sens des OID SNMP |
| MTTA / MTTR / MTBF | temps moyen de prise en charge / de résolution / entre deux pannes |
| NetFlow | export, par un routeur, du résumé des conversations qui le traversent |
| NOC | *Network Operations Center* : l'équipe qui surveille le réseau |
| OID | identifiant d'une variable SNMP (`1.3.6.1.2.1.1.5.0`) |
| OIDC | *OpenID Connect* : connexion unique par un fournisseur d'identité |
| Outbox | motif qui écrit un message dans une table d'envoi dans la même transaction que le fait qui le produit |
| Périmètre par site | ensemble des sites qu'un compte a le droit de voir |
| Proxy de site | relais de collecte d'un bâtiment, avec tampon en cas de coupure |
| ReDoS | déni de service par une expression régulière au retour arrière catastrophique |
| SIEM | outil de centralisation des événements de sécurité (Wazuh, par exemple) |
| SNMP | protocole d'interrogation des équipements réseau |
| Sonde | test d'un service à distance depuis le serveur (ping, port, page web, certificat, DNS) |
| SSE | *Server-Sent Events* : flux d'événements du serveur vers le navigateur |
| SSRF | attaque qui détourne le serveur pour lui faire joindre une cible interdite |
| Syslog | format standard des journaux système, envoyés à un collecteur |
| TOTP | code à usage unique fondé sur le temps (double authentification) |
| Trap | message SNMP envoyé spontanément par un équipement |

## Où trouver quoi dans le dépôt

| Besoin | Emplacement |
| --- | --- |
| Code du serveur | `backend/src/main/java/sn/ept/transdic1/<module>` |
| Migrations de base | `backend/src/main/resources/db/migration` |
| Code de l'interface | `frontend/src` |
| Code de l'agent | `agent/trans_dic1_agent` |
| Décisions d'architecture | `docs/adr` |
| Contrat de l'API | `docs/api/openapi.yaml` |
| Guides d'exploitation | `docs/devops` |
| Manuel utilisateur | `docs/user-guide/manuel-utilisateur.md` |
| Déploiement de l'agent à grande échelle | `deploy/ansible`, `deploy/cloud-init`, `docs/devops/deploiement-a-grande-echelle.md` |
| Sources des diagrammes de ce dossier | `docs/dossier-technique/diagrammes` (SVG générés) et blocs Mermaid des chapitres |
