# Introduction : la plateforme en bref

## Ce que fait Trans-DIC1, en une page

Trans-DIC1 est la plateforme de supervision des infrastructures réseau et serveurs de l'École Polytechnique de Thiès (EPT), conçue pour le Centre de Ressources Informatiques (CRI). Superviser, c'est répondre en permanence à quatre questions :

1. **Qu'est-ce que nous avons ?** C'est l'**inventaire** : les sites (bâtiments, salles), les équipements (routeurs, commutateurs, serveurs, machines virtuelles, bornes Wi-Fi, pare-feu, imprimantes), leurs interfaces, les services qui tournent dessus et qui dépend de qui (la **topologie**).
2. **Est-ce que ça marche, et comment ça se porte ?** C'est la **collecte** : des mesures (processeur, mémoire, disque, débit des ports, temps de réponse d'un site web, jours avant l'expiration d'un certificat) et des événements (messages syslog, traps SNMP, flux NetFlow), relevés toutes les minutes ou reçus en direct.
3. **Est-ce qu'il y a un problème, et qui doit le savoir ?** Ce sont les **alertes** : des règles comparent les mesures à des seuils (fixes ou appris), regroupent les symptômes d'une même panne en un **incident**, préviennent la bonne personne d'astreinte sur le bon canal, puis remontent d'un niveau si personne ne réagit.
4. **Pourquoi, et que faire ?** C'est l'**analyse** : un diagnostic qui classe les causes probables, une recherche de cause racine qui descend la chaîne des dépendances, des actions correctives que l'agent sait exécuter, des rapports et des indicateurs de service (MTTA, MTTR).

Tout cela se fait depuis une application web, réservée au personnel et filtrée selon le rôle de chacun (lecteur, opérateur NOC, administrateur) et selon les sites qu'il a le droit de voir.

## Les trois briques logicielles

| Brique | Technologie | Où elle tourne | Son rôle |
| --- | --- | --- | --- |
| **Le serveur** | Java 21, Spring Boot 4 | serveur du CRI (conteneur Docker) | reçoit et stocke les mesures, évalue les alertes, envoie les notifications, expose l'API REST |
| **L'interface web** | React 19, Vite | navigateur de l'utilisateur | écrans de supervision, d'administration et de traitement des alertes |
| **L'agent** | Python 3.8 et plus, sans dépendance | chaque serveur supervisé (Linux ou Windows) | relève les mesures locales et les envoie au serveur, exécute les actions autorisées |

S'y ajoutent ce que la plateforme interroge ou écoute **sans rien installer** : les équipements réseau (SNMP, NetFlow, syslog, traps), les services distants (sondes ICMP, TCP, HTTP, HTTPS, TLS, DNS) et l'hyperviseur Proxmox VE (son API REST).

## Quelques chiffres sur l'état actuel

Ces chiffres décrivent le code de la branche `feature/evolutions-cri` au 27 novembre 2026, celui que ce rapport présente.

| Indicateur | Valeur |
| --- | --- |
| Modules métier du serveur | 21, plus un module commun (`common`) |
| Entités persistantes (tables métier) | 60 |
| Migrations de base de données (Flyway) | 65 (V1 à V65) |
| Décisions d'architecture écrites (ADR) | 58 |
| Tests automatisés du serveur | 1 551 ; couverture mesurée à 90,7 % des lignes et 75,4 % des branches (avant l'ajout de l'EDR) |
| Tests automatisés de l'interface | 423 |
| Tests automatisés de l'agent | 197 (Windows et Linux) |
| Version de l'agent | 2.3.0 |

## Comment lire ce rapport

Le rapport suit les cinq questions qu'on nous a posées, dans l'ordre :

- **Partie 1 — L'architecture globale.** Le style d'architecture et les blocs (chapitre 2), puis
  **tous les diagrammes** produits pendant le projet : les diagrammes d'origine dessinés avant le code
  (chapitre 3), les diagrammes de conception Mermaid (chapitre 4) et la modélisation UML de l'état
  implémenté (chapitre 5).
- **Partie 2 — Les modules un à un, et les cours.** D'abord les **cours** : les outils (chapitre 6),
  les protocoles réseau (chapitre 7), la sécurité applicative (chapitre 8), les données et le temps
  réel (chapitre 9), les méthodes statistiques et d'apprentissage (chapitre 10). Puis les **modules** :
  une fiche détaillée pour chacun des 22 paquets du serveur, de l'agent et de l'interface
  (chapitre 11), et le chemin d'une donnée étape par étape, avec ses diagrammes de séquence :
  inventaire, découverte, collecte, alertes, sécurité (chapitres 12 à 16).
- **Partie 3 — Comment tout s'assemble.** Le démarrage, un scénario de panne suivi de bout en bout à
  travers tous les modules, la configuration, le déploiement (Compose, Nginx, Ansible) et
  l'intégration continue (chapitre 17), puis l'exploitation et la qualité (chapitre 18).
- **Partie 4 — Comment l'utilisateur s'en sert.** Les parcours par rôle — lecteur, opérateur NOC,
  administrateur — écran par écran (chapitre 19).
- **Partie 5 — Cinquante questions de jury**, avec des réponses argumentées (chapitre 20).

Une règle tient tout le rapport : **ce qui est écrit ici est ce que le code fait**. Quand une
fonction n'a pas été essayée en conditions réelles (sur le réseau de l'EPT, contre un vrai Proxmox),
c'est dit explicitement.
