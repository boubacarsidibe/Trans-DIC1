# Préparer la soutenance : les questions probables

Un jury exigeant ne demande pas « qu'avez-vous fait ? » mais « pourquoi ainsi, et qu'est-ce qui le prouve ? ». Voici les questions les plus probables, avec une réponse courte et l'endroit du code ou de la documentation qui la prouve.

## Architecture et choix techniques

**Pourquoi un monolithe et pas des microservices ?**
Une petite équipe, un site, un serveur : des microservices auraient ajouté réseau interne, bases multiples, bus de messages et orchestration, sans bénéfice à cette échelle. Le monolithe est *modulaire* : 21 modules aux frontières vérifiées par 42 règles ArchUnit. Un module pourrait être extrait plus tard sans réécriture. *Preuve : `ArchitectureTests`, `docs/architecture/archunit.md`.*

**Pourquoi PostgreSQL pour des séries temporelles, et pas une base spécialisée (InfluxDB, TimescaleDB) ?**
Une seule base à exploiter, sauvegarder et sécuriser ; le partitionnement natif par mois et les agrégats horaires suffisent au volume d'une école (quelques centaines d'équipements, une mesure par minute et par indicateur). Les mesures et les alertes vivent dans la même transaction, ce qu'une base séparée ne permettrait pas. *Preuve : ADR 0004, `MetricPartitionService`, `MetricRetentionService`.*

**Pourquoi l'agent pousse-t-il ses mesures au lieu d'être interrogé ?**
Aucun port entrant sur les serveurs supervisés, une seule règle de pare-feu sortante, des machines derrière un NAT supervisées sans configuration. *Preuve : ADR 0006, diagramme de déploiement DP-01.*

**Pourquoi l'agent en Python sans dépendance ?**
Python est présent sur presque tous les serveurs ; sans dépendance, rien à installer avec `pip`, rien à mettre à jour, aucun risque lié à un paquet tiers compromis. *Preuve : `agent/`, 178 tests sous Windows et Linux.*

**Comment garantissez-vous qu'une mesure ne crée pas deux alertes en même temps ?**
Par la base, pas seulement par le code : des **index uniques partiels** interdisent deux alertes actives pour le même équipement, la même règle et le même service. Deux transactions simultanées : l'une réussit, l'autre est refusée par PostgreSQL. *Preuve : migration V28, `AlertEvaluationService`.*

## Collecte et protocoles

**Quelle est la différence entre SNMP, un trap et le syslog ?**
SNMP : le serveur **interroge** l'équipement (port 161) pour lire une valeur. Trap : l'équipement **prévient** de lui-même d'un événement (port 1162). Syslog : l'équipement envoie **chaque ligne de son journal** (port 1514). Les deux derniers sont reçus, le premier est demandé.

**À quoi sert NetFlow si on a déjà le débit des ports en SNMP ?**
SNMP dit **combien** d'octets passent sur un port ; NetFlow dit **entre qui et qui**, sur quel protocole et quel port. C'est ce qui permet de savoir qui sature le lien, et de repérer un balayage (une machine qui touche cent adresses une fois chacune). *Preuve : chapitre 4, `ScanDetector`, `FlowEntropy`.*

**Comment calculez-vous un débit avec des compteurs SNMP ?**
Les compteurs sont cumulés depuis le démarrage : débit = (compteur maintenant − compteur précédent) × 8 / secondes écoulées. On gère le passage par zéro (compteurs 32 et 64 bits), le redémarrage de l'équipement, et on ignore un intervalle trop court ou trop long. *Preuve : `InterfaceRate` et ses tests.*

**Que se passe-t-il si quelqu'un envoie de faux syslog ou de faux flux au serveur ?**
Ils sont jetés : seule l'adresse de gestion d'un équipement inventorié est acceptée comme source, et chaque source a un plafond de débit. Le contrôle est fait avant toute file ou transaction, donc une attaque massive ne remplit ni la mémoire ni la base. *Preuve : ADR 0021, `EventIntake`, `FlowSources`.*

**Et si la liaison d'un bâtiment tombe ?**
Le proxy de site garde les mesures en tampon et les rejoue au retour. Les mesures anciennes sont stockées sans être évaluées, pour ne pas réveiller l'astreinte pour une panne terminée ; un rejeu n'est pas compté deux fois. *Preuve : ADR 0047, `ProxyIngestionService`.*

## Alertes et réaction

**Comment évitez-vous les fausses alertes ?**
Quatre mécanismes : la **durée de confirmation** (un pic bref n'ouvre rien), l'**hystérésis** (seuil de retour plus bas que le seuil d'ouverture), la détection d'**alertes instables** (au-delà de 4 ouvertures en une heure, l'alerte ne notifie plus), et le **regroupement en incidents** (une panne, une notification). Les seuils adaptatifs donnent en plus à chaque équipement son propre seuil.

**Votre détection d'anomalies, c'est de l'intelligence artificielle ?**
Ce sont des méthodes statistiques et d'apprentissage classiques — écarts-types par créneau, forêt d'isolement, distance de Mahalanobis, CUSUM, Holt-Winters, régression logistique — **écrites à la main**, sans bibliothèque, et **explicables** : chaque alerte dit sur quoi elle s'appuie. Aucun modèle externe, aucun appel réseau. Le choix est délibéré : un opérateur doit pouvoir vérifier pourquoi on l'a réveillé.

**Comment le diagnostic choisit-il la cause la plus probable ?**
Chaque cause candidate reçoit un score : poids de sa source × force de la preuve × décroissance avec l'écart de temps. Les poids de départ sont fixés par raisonnement, puis s'ajustent aux confirmations des opérateurs, de façon progressive (pas de bascule brutale). *Preuve : `CauseScoring`, `CauseWeightLearning`, ADR 0024 et 0045.*

**Comment être sûr que les notifications partent même si le serveur de messagerie est en panne ?**
Motif *outbox* : la notification est écrite en base dans la même transaction que l'alerte, puis un travailleur séparé l'envoie avec réessais. Si l'envoi échoue, l'alerte existe quand même et la notification est retentée ; si la transaction de l'alerte échoue, aucune notification fantôme ne part.

## Sécurité

**La plateforme peut exécuter des commandes sur les serveurs : n'est-ce pas dangereux ?**
Le serveur ne transmet jamais une commande, seulement un **nom**. La commande est écrite dans la configuration de l'agent, sur la machine, par son administrateur ; un nom inconnu est refusé. Lancement sans shell, sudo limité à la commande exacte, approbation imposée au-delà d'une fréquence, jamais sur un équipement réseau, tout est audité. Même une plateforme compromise ne peut rien faire exécuter d'autre. *Preuve : ADR 0050 et 0057, `actions.py`, `RemediationService`.*

**Où sont stockés les mots de passe SNMP et les jetons ?**
Nulle part en base : seulement des références `env:NOM` dont la valeur est dans l'environnement du serveur. Les jetons des agents, des proxys, d'inscription et d'API ne sont stockés que sous forme d'empreinte SHA-256, et affichés une seule fois.

**Comment un lecteur d'un bâtiment est-il empêché de voir un autre bâtiment ?**
Par le périmètre par site, appliqué côté serveur à chaque requête et à chaque liste ; un objet hors périmètre répond « introuvable ». *Preuve : ADR 0018, `SiteScope`, tests de périmètre de chaque module.*

## Qualité et limites

**Comment prouvez-vous que ça marche ?**
1 542 tests du serveur sur un vrai PostgreSQL (couverture 90,7 % des lignes), 420 tests de l'interface, 178 tests de l'agent, des essais réels d'installation de l'agent sous Windows et Linux, du rôle Ansible sous Linux, et une démonstration en direct avec un agent sur un poste réel.

**Qu'est-ce qui n'a pas été vérifié ?**
Il faut le dire franchement : rien n'a été essayé sur le réseau réel de l'EPT ni sur ses équipements, faute d'autorisation ; le connecteur Proxmox a été éprouvé contre un faux serveur, pas un cluster réel ; les actions privilégiées par sudo n'ont pas été exécutées sous un vrai systemd ; la partie Windows du rôle Ansible n'a pas été exécutée. Chaque ADR a une section **Limites** qui le consigne.

**Que feriez-vous ensuite ?**
Essais sur un échantillon réel du parc avec l'autorisation du CRI ; connecteurs vSphere ou Hyper-V selon l'hyperviseur de l'école ; collecte IPFIX et sFlow ; haute disponibilité du serveur (deux instances, déjà rendues possibles par le verrou des tâches et le relais `LISTEN/NOTIFY`).
