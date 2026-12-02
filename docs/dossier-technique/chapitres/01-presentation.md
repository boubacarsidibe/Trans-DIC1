# Présentation de la plateforme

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

Ces chiffres décrivent le code de la branche `feature/evolutions-cri` au 27 novembre 2026, celui que ce dossier présente.

| Indicateur | Valeur |
| --- | --- |
| Modules métier du serveur | 21, plus un module commun (`common`) |
| Entités persistantes (tables métier) | 59 |
| Migrations de base de données (Flyway) | 64 (V1 à V64) |
| Décisions d'architecture écrites (ADR) | 57 |
| Tests automatisés du serveur | 1 542, couverture de 90,7 % des lignes et 75,4 % des branches |
| Tests automatisés de l'interface | 420 |
| Tests automatisés de l'agent | 178 (Windows et Linux) |

## Comment lire ce dossier

- Le **chapitre 2** donne l'architecture globale : les blocs, comment ils communiquent, où ils sont déployés.
- Le **chapitre 3** liste tous les outils utilisés, ce qu'ils sont, à quoi ils servent et où on les trouve dans l'application.
- Le **chapitre 4** explique les protocoles réseau (SNMP, NetFlow, syslog…) comme on les explique à quelqu'un qui ne les connaît pas.
- Les **chapitres 5 à 8** suivent le chemin d'une donnée : inventaire, découverte, collecte, puis alertes et réaction. Chaque étape a son diagramme de séquence UML.
- Le **chapitre 9** traite de la sécurité, le **chapitre 10** de l'exploitation et de la qualité.
- Le **chapitre 11** rassemble la modélisation UML : cas d'utilisation, classes du domaine, machines à états.
- Le **chapitre 12** prépare la soutenance : les questions qu'un jury exigeant posera, avec des réponses argumentées.

Une règle tient tout le dossier : **ce qui est écrit ici est ce que le code fait**. Quand une fonction n'a pas été essayée en conditions réelles (sur le réseau de l'EPT, contre un vrai Proxmox), c'est dit explicitement.
