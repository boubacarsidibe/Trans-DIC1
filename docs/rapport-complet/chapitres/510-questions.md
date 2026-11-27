# Cinquante questions de jury

Un jury exigeant ne demande pas « qu'avez-vous fait ? » mais « pourquoi ainsi, et qu'est-ce qui le
prouve ? ». Chaque réponse ci-dessous est courte, argumentée, et renvoie à l'endroit du code, de
l'ADR ou de ce rapport qui la prouve. Les questions sont rangées en huit thèmes.

## Démarche et choix d'ensemble

**1. Pourquoi construire une plateforme plutôt qu'installer Zabbix, Nagios ou LibreNMS ?**
L'ADR 0002 a comparé les deux voies. Un outil existant aurait couvert la collecte, mais pas le
besoin propre au CRI : périmètre par site, astreinte, diagnostic expliqué, interface en français,
intégration à l'annuaire de l'école, et surtout un projet de formation dont l'objectif est de
maîtriser chaque brique. Le coût assumé : plus de code à maintenir, compensé par 2 171 tests
automatisés et 58 décisions écrites.

**2. Comment avez-vous recueilli et validé le besoin ?**
Par des cas d'utilisation dessinés avant le code (chapitre 3), validés en entretien avec le CRI
(issue #5, `VALIDATION-S0.md`), puis découpés en histoires utilisateur US05 à US23. Chaque branche
des diagrammes d'activité est devenue au moins un cas de test.

**3. Quelle méthode de travail ?**
Itérative : un backlog d'issues, une branche par fonctionnalité, une revue par Pull Request, une
décision d'architecture écrite (ADR) pour chaque choix structurant, avec ses options rejetées et
ses limites. Le script `verify-all.ps1` doit passer avant chaque fusion.

**4. Quelle différence entre vos diagrammes d'origine et le système réalisé ?**
Trois écarts majeurs, tous documentés : l'agent **pousse** au lieu d'être interrogé (ADR 0006) ;
l'acquittement est devenu un événement d'historique et non un état ; le collecteur séparé est resté
un module du serveur. Le reste — rôles, cycle de vie, déduplication, maintenance, audit — est réalisé
tel qu'il avait été dessiné (chapitres 3 à 5).

**5. Pourquoi Java et Spring Boot plutôt que Node.js ou Python côté serveur ?**
Typage statique pour un code de cette taille, écosystème mûr pour la sécurité (Spring Security),
la persistance (JPA, Flyway) et l'observabilité (Micrometer), fils virtuels de Java 21 pour des
milliers de collectes concurrentes, et SNMP4J, la bibliothèque SNMP de référence (ADR 0001, 0006).

## Architecture

**6. Pourquoi un monolithe et pas des microservices ?**
Une petite équipe, un site, un serveur : des microservices auraient ajouté réseau interne, bases
multiples, bus de messages et orchestration, sans bénéfice à cette échelle. Le monolithe est
**modulaire** : 21 modules et un module commun, frontières vérifiées par 42 règles ArchUnit. Un
module pourrait être extrait sans réécriture (chapitre 2).

**7. Comment un module parle-t-il à un autre qu'il n'a pas le droit de connaître ?**
Par un **port** déclaré dans `common` et implémenté ailleurs (`SiteScope`, `MetricHistory`,
`IncidentGrouping`), ou par un **événement applicatif** (`AlertChangedEvent`,
`RemediationNeedsHuman`). L'émetteur ignore qui écoute (chapitre 17).

**8. Qu'est-ce qu'un module « feuille », et pourquoi y tenir ?**
Un module dont personne ne dépend : `flow`, `threat`, `diagnostic`, `risk`… On peut le retirer ou le
réécrire sans toucher au reste, et une erreur dans une analyse ne peut pas casser la collecte.
ArchUnit l'impose.

**9. Comment la plateforme passerait-elle à deux instances ?**
Les tâches planifiées prennent un verrou en base (`JobGuard`), les événements passent par une table
*outbox* relayée par `LISTEN/NOTIFY` (ADR 0016), les jetons de renouvellement sont en base. Cela a
été **essayé à deux instances réelles** sur une même base (`docs/devops/test-haute-disponibilite.md`) :
aucune tâche exécutée deux fois, une action faite sur A visible en 268 ms sur un écran branché sur B,
et après l'arrêt brutal de A, B a repris les tâches dès leur passage suivant, 497 exécutions et
aucune en échec. Restent hors de l'essai : le répartiteur de charge devant les instances, et la base
elle-même, qui demeure un point unique de défaillance.

**10. Pourquoi des fichiers Mermaid et des SVG générés plutôt que des diagrammes dessinés à la main ?**
Un diagramme texte vit dans Git, se relit en revue et se régénère ; il ne se désynchronise pas en
silence. Les diagrammes UML de l'état implémenté (chapitre 5) ont été relus contre le code.

## Données

**11. Pourquoi PostgreSQL pour des séries temporelles ?**
Une seule base à exploiter, sauvegarder et sécuriser ; partitionnement mensuel et résumés horaires
suffisent au volume d'une école ; les mesures et les alertes vivent dans la même transaction
(ADR 0004, chapitre 9).

**12. À quoi sert le partitionnement ?**
À ne lire que le mois utile (élagage) et à purger un mois entier par un `DROP TABLE` instantané au
lieu d'un `DELETE` de millions de lignes. Les partitions sont créées trois mois à l'avance.

**13. Comment garantissez-vous qu'une mesure ne crée pas deux alertes ?**
Par la base, pas seulement par le code : des index uniques partiels interdisent deux alertes actives
pour le même équipement, la même règle et le même service. Deux transactions simultanées : l'une
réussit, l'autre est refusée (migration V28, `AlertEvaluationService`).

**14. Comment faites-vous évoluer le schéma sans casser la production ?**
Flyway applique les 65 migrations numérotées, une seule fois chacune, et refuse de démarrer si une
migration déjà appliquée a été modifiée. Le même dossier sert en développement, en test et en
production.

**15. Combien de temps gardez-vous les données, et pourquoi ?**
Mesures brutes 30 jours, résumés horaires 13 mois (comparer d'une année sur l'autre), événements et
sécurité 30 jours, flux 7 jours (les adresses sont des données personnelles), audit sans purge.
Tout est réglable (chapitre 9).

## Collecte et protocoles

**16. Quelle différence entre SNMP, un trap et le syslog ?**
SNMP : le serveur **interroge** l'équipement (port 161). Trap : l'équipement **prévient** d'un
événement (port 1162). Syslog : l'équipement envoie **chaque ligne de son journal** (port 1514). Les
deux derniers sont reçus, le premier est demandé (chapitre 7).

**17. Pourquoi SNMPv3 plutôt que v2c ?**
v2c envoie la communauté en clair et n'authentifie rien. v3 authentifie (SHA) et chiffre (AES)
chaque message. La plateforme sait les deux, car beaucoup d'équipements d'école ne parlent que v2c ;
les secrets sont toujours des références `env:`.

**18. Comment calculez-vous un débit avec des compteurs SNMP ?**
Débit = (compteur maintenant − compteur précédent) × 8 / secondes écoulées, en gérant le passage par
zéro des compteurs 32 et 64 bits, le redémarrage de l'équipement et les intervalles aberrants
(`InterfaceRate`).

**19. À quoi sert NetFlow si on a déjà le débit en SNMP ?**
SNMP dit **combien** passe sur un port ; NetFlow dit **entre qui et qui**, sur quel protocole et quel
port. C'est ce qui permet de trouver qui sature le lien et de repérer un balayage (ADR 0032, 0033).

**20. Pourquoi l'agent pousse-t-il au lieu d'être interrogé ?**
Aucun port entrant sur les serveurs supervisés, une seule règle sortante, des machines derrière un
NAT supervisées sans configuration. Un agent qui se tait est détecté par le serveur (ADR 0006).

**21. Pourquoi l'agent est-il en Python sans aucune dépendance ?**
Python est présent presque partout ; sans dépendance, rien à installer par `pip`, rien à mettre à
jour, aucun risque de paquet tiers compromis. Sous Windows, les API système passent par `ctypes`
(ADR 0012, 0023 ; 197 tests).

**22. Comment installe-t-on l'agent sur cent machines sans risque ?**
Par le rôle Ansible : empreinte du paquet vérifiée avant et après copie, jeton d'inscription à
portée limitée et supprimé après usage, jeton personnel ensuite, vagues de 10 % puis le reste avec
arrêt à la première erreur, approbation possible de chaque machine (chapitre 17, ADR 0054).

**23. Que se passe-t-il si quelqu'un envoie de faux syslog ou de faux flux ?**
Ils sont jetés : seule l'adresse de gestion d'un équipement inventorié est acceptée, avec un plafond
de débit par source, avant toute file ou transaction (ADR 0021, `EventSourceDirectory`).

**24. Et si la liaison d'un bâtiment tombe ?**
Le proxy de site tamponne et rejoue. Une mesure plus vieille que la fenêtre de fraîcheur est stockée
sans être évaluée : on ne réveille pas l'astreinte pour une panne terminée (ADR 0047).

**25. Comment supervisez-vous les VM sans y installer d'agent ?**
Par l'API de l'hyperviseur Proxmox VE, avec un jeton en lecture seule, le certificat toujours vérifié
et une garde anti-SSRF stricte. Les actions sur une VM passent par une approbation (ADR 0055).
Éprouvé contre un faux serveur, pas un cluster réel.

## Alertes et analyse

**26. Comment évitez-vous les fausses alertes ?**
Durée de confirmation, hystérésis (seuil de retour), détection d'alertes instables, alerte racine
quand un amont tombe, regroupement en incidents, seuils adaptatifs par équipement et par heure.

**27. Qu'est-ce qu'une alerte racine ?**
Quand un équipement amont perd la collecte, les alertes de collecte de son aval lui sont rattachées :
une panne de commutateur ne produit pas une notification par serveur derrière lui (ADR 0014).

**28. Différence entre alerte et incident ?**
L'alerte est un symptôme (une règle, un équipement) ; l'incident rassemble les alertes d'un même fait
— même équipement, voisins proches dans la topologie, ou même site et même nature — avec **une seule
notification** et la raison de chaque rattachement (ADR 0039).

**29. Votre détection d'anomalies, c'est de l'intelligence artificielle ?**
Ce sont des méthodes statistiques et d'apprentissage classiques — z-score par créneau, bande EWMA,
CUSUM, Holt-Winters, forêt d'isolement, Mahalanobis, régression logistique — **écrites à la main**,
sans bibliothèque ni appel réseau, et **explicables** (chapitre 10).

**30. Pourquoi la médiane et le MAD plutôt que la moyenne et l'écart-type ?**
Parce que les incidents passés tirent la moyenne et gonflent l'écart-type : le détecteur apprendrait
à ignorer les pannes. La médiane et le MAD résistent jusqu'à 50 % de valeurs aberrantes.

**31. Votre corrélation de Spearman a-t-elle été mise en défaut ?**
Oui, et c'est un résultat : corréler les niveaux donnait cinq à sept faux liens sur quatorze séries
indépendantes (corrélation fallacieuse de Yule). Corréler les **variations** les a supprimés
(ADR 0040).

**32. Comment le diagnostic choisit-il la cause la plus probable ?**
Chaque cause candidate reçoit un score : poids de sa source × force de la preuve, avec une fenêtre de
temps autour de l'ouverture. Les poids s'ajustent aux confirmations des opérateurs par un taux de
réussite lissé (k = 20) (ADR 0024, 0045).

**33. Comment évaluez-vous le modèle de risque de panne honnêtement ?**
Découpage dans le temps : apprentissage sauf les 7 derniers jours, évaluation sur ces 7 jours, jamais
au hasard. AUC et score de Brier affichés tels quels, même mauvais (ADR 0052).

**34. Comment prévoyez-vous la saturation d'un disque ?**
Droite des moindres carrés et Holt-Winters de période 24 h, mis en concurrence sur les dernières
24 heures ; le meilleur est retenu. Le message donne la date et l'heure du pic (ADR 0020, 0036).

**35. Comment être sûr que les notifications partent même si la messagerie est en panne ?**
Motif *outbox* : la notification est écrite dans la même transaction que l'alerte, puis envoyée par
un traitement séparé avec trois tentatives visibles et relançables (ADR 0007, 0008).

**36. Comment fonctionne l'astreinte ?**
Plannings par site, gardes explicites et rotations (heure d'été gérée), résolution déterministe ;
le principal est prévenu tout de suite, le secondaire après un délai plus court si l'alerte est
critique, puis les administrateurs. Chaque étape est enregistrée : aucune double notification
(ADR 0025).

## Sécurité

**37. La plateforme peut exécuter des commandes sur les serveurs : n'est-ce pas dangereux ?**
Le serveur ne transmet qu'un **nom** ; la commande est écrite dans la configuration locale de
l'agent par l'administrateur de la machine. Lancement sans shell, sudo limité à la commande exacte,
vérification après l'action, approbation imposée au-delà d'une fréquence, jamais sur un équipement
réseau, tout est audité. Même une plateforme compromise ne peut rien faire exécuter d'autre
(ADR 0050, 0057).

**38. Pourquoi un jeton d'accès de 15 minutes et un cookie de renouvellement ?**
Un JWT ne se révoque pas : il doit vivre peu. Le jeton de renouvellement est dans un cookie
`HttpOnly`, `Secure`, `SameSite=Strict` ; chaque usage le remplace, et la réutilisation d'un ancien
révoque toute la famille de sessions (ADR 0005, chapitre 8).

**39. Où sont les mots de passe SNMP et les jetons ?**
Nulle part en base : des références `env:NOM`. Les jetons d'agent, de proxy, d'inscription et d'API
ne sont gardés que sous forme d'empreinte SHA-256, montrés une seule fois, comparés en temps constant.

**40. Comment un utilisateur d'un bâtiment est-il empêché de voir un autre bâtiment ?**
Par le périmètre par site, appliqué côté serveur à chaque requête ; un objet hors périmètre répond
« introuvable ». Le flux temps réel ne transporte aucune donnée : l'écran recharge par l'API, qui
filtre (ADR 0018).

**41. Comment résistez-vous à la force brute sur la connexion ?**
Limitation à 10 tentatives par minute et par adresse (seau à jetons, Bucket4j), puis verrouillage
progressif du compte (1, 2, 4… 30 minutes), double authentification TOTP facultative, et
`X-Forwarded-For` réécrit par le proxy pour que l'attaquant ne choisisse pas son adresse.

**42. Qu'est-ce que votre EDR détecte, et que ne détecte-t-il pas ?**
Il compare toutes les 5 minutes les programmes, démarrages automatiques, comptes privilégiés,
fichiers sensibles et connexions sortantes à une ligne de base et à des indicateurs (mineur, outil de
vol d'identifiants, `/tmp`, port 4444), chaque constat rattaché à une technique MITRE ATT&CK. Il ne
voit pas ce qui s'exécute et disparaît entre deux rapports, n'analyse pas la mémoire, et un attaquant
administrateur peut le tromper. Il complète un EDR du marché (ADR 0058).

**43. Comment avez-vous évité que l'EDR noie l'opérateur de faux positifs ?**
Le premier rapport fixe la référence sans rien signaler ; les services Windows **installés** (et non
« en cours ») sont comparés ; le suffixe de session des services par utilisateur est normalisé — sans
quoi chaque redémarrage produisait 25 faux constats, observés sur un vrai poste et corrigés.

**44. Pourquoi les sondes HTTP ne peuvent-elles pas attaquer votre propre réseau ?**
Garde anti-SSRF : l'adresse est résolue une fois et vérifiée (bouclage, lien-local dont les
métadonnées de nuage, multidiffusion refusés), et c'est l'adresse vérifiée qui est contactée, ce qui
déjoue le *DNS rebinding* (ADR 0019).

## Qualité, exploitation et limites

**45. Comment prouvez-vous que ça marche ?**
1 551 tests du serveur sur un vrai PostgreSQL embarqué (couverture mesurée à 90,7 % des lignes), 423
tests de l'interface, 197 tests de l'agent, des tests de bout en bout Playwright, l'installation réelle
de l'agent sous Windows 11 et Linux, et une démonstration en direct sur un poste réel.

**46. Pourquoi tester sur un vrai PostgreSQL et pas sur H2 ?**
Parce que les index partiels, le partitionnement, `LISTEN/NOTIFY`, les requêtes récursives et
`date_bin` n'existent pas dans H2 : un test vert sur H2 ne prouverait rien. PostgreSQL embarqué évite
Docker (ADR 0003).

**47. Comment savez-vous que la plateforme elle-même va bien ?**
Prometheus, Grafana, Alertmanager et Jaeger : mesures reçues et rejetées, files de notifications et
d'événements, tâches planifiées et leurs échecs, traces de bout en bout avec identifiant de
corrélation (ADR 0010, chapitre 18).

**48. Comment déployez-vous une nouvelle version, et revenez-vous en arrière ?**
`deploy.sh <étiquette>` démarre la pile, attend que chaque service soit sain, passe le test de fumée
et revient seul à l'étiquette précédente en cas d'échec. Les images sont immuables et analysées par
Trivy avant publication (ADR 0011).

**49. Qu'est-ce qui n'a pas été vérifié ?**
Rien n'a été essayé sur le réseau réel de l'EPT ni sur ses équipements, faute d'autorisation écrite ;
le connecteur Proxmox l'a été contre un faux serveur ; l'EDR Linux sur des arborescences construites ;
la partie Windows du rôle Ansible n'a pas été exécutée ; pas encore de `Content-Security-Policy`.
Chaque ADR a une section **Limites** qui le consigne.

**50. Que feriez-vous ensuite ?**
Essais sur un échantillon réel du parc avec l'autorisation du CRI ; connecteur vSphere ou Hyper-V
selon l'hyperviseur de l'école ; IPFIX et sFlow ; haute disponibilité derrière un répartiteur de charge et réplication de la base ;
politique de sécurité de contenu ; codes de secours de la double authentification ; et un assistant
d'analyse fondé sur un modèle de langage local (Ollama) qui proposerait, sans jamais agir seul.
