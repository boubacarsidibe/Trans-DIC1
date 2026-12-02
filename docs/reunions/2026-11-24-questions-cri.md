# Questions à poser au CRI

Trans-DIC1 — plateforme de supervision réseau de l'École Polytechnique de Thiès.
Réunion avec le CRI. Date : ____ / ____ / 2026. Présents : ______________________________

Trente-deux questions, classées par thème. Celles marquées ★ sont nécessaires avant la fenêtre de validation : commencer par elles si le temps manque. La ligne « Réponse » sert à noter ce que dit le CRI.

## Hébergement

**Q1 ★ — Quelle machine pouvez-vous fournir : système, processeurs, mémoire, disque ?**
Pourquoi : le déploiement vise un serveur Linux avec Docker.
Réponse : ______________________________________________________________

**Q2 ★ — Docker est-il autorisé chez vous, ou faut-il Kubernetes ou une installation sans conteneur ?**
Pourquoi : Docker Compose et Helm sont prêts ; une installation native demanderait du travail.
Réponse : ______________________________________________________________

**Q3 — Avez-vous un registre d'images, ou construit-on les images sur le serveur ?**
Pourquoi : le script de déploiement sait faire les deux.
Réponse : ______________________________________________________________

**Q4 ★ — Où stocker les sauvegardes chiffrées, et qui garde la clé de chiffrement hors du serveur ?**
Pourquoi : une sauvegarde sur le même disque ne protège de rien.
Réponse : ______________________________________________________________

**Q5 — Les serveurs sont-ils synchronisés par NTP ?**
Pourquoi : une mesure datée du futur est refusée.
Réponse : ______________________________________________________________

## Réseau

**Q6 ★ — Combien de bâtiments ou sites, et lesquels ont une liaison fragile vers la salle serveur ?**
Pourquoi : sites de l'inventaire, et futurs proxys de collecte.
Réponse : ______________________________________________________________

**Q7 ★ — Le serveur pourra-t-il joindre les équipements en SNMP (UDP 161), et quels pare-feux sont entre eux ?**
Pourquoi : sans ce flux, aucune collecte SNMP.
Réponse : ______________________________________________________________

**Q8 ★ — Les serveurs supervisés peuvent-ils sortir en HTTPS vers la plateforme, directement ou par un proxy HTTP ?**
Pourquoi : l'agent n'ouvre aucun port, il envoie.
Réponse : ______________________________________________________________

**Q9 — Quels réseaux d'administration (VLAN de gestion) doivent être seuls autorisés à parler au serveur ?**
Pourquoi : les traps et le syslog se falsifient ; le pare-feu est la première protection.
Réponse : ______________________________________________________________

**Q10 — Y a-t-il une traduction d'adresse (NAT) entre les équipements et le serveur ?**
Pourquoi : une adresse source réécrite fait rejeter traps, syslog et NetFlow.
Réponse : ______________________________________________________________

## Inventaire

**Q11 — Avez-vous un inventaire existant, exportable en CSV (tableur, GLPI…) ?**
Pourquoi : import direct, pas de saisie.
Réponse : ______________________________________________________________

**Q12 ★ — Quels services sont critiques : ENT, messagerie, site web, Wi-Fi, DNS, autres ?**
Pourquoi : ce sont eux que les sondes et les objectifs de service doivent couvrir d'abord.
Réponse : ______________________________________________________________

**Q13 — Quels constructeurs et modèles d'équipements réseau avez-vous ?**
Pourquoi : les modèles constructeur ne sont vérifiés que sur les indicateurs standard.
Réponse : ______________________________________________________________

**Q14 — Quels systèmes tournent sur les serveurs (distributions Linux, versions de Windows Server) ?**
Pourquoi : l'agent demande Python 3.8 et systemd sous Linux.
Réponse : ______________________________________________________________

## Collecte

**Q15 ★ — Le SNMP est-il actif, en quelle version, et pouvez-vous créer un utilisateur v3 dédié en lecture seule ?**
Pourquoi : nous ne demandons jamais d'accès en écriture.
Réponse : ______________________________________________________________

**Q16 — Certains serveurs interdisent-ils l'installation d'un agent ?**
Pourquoi : ceux-là passeront par SNMP ou par des sondes.
Réponse : ______________________________________________________________

**Q17 — Comment gérez-vous les secrets (communautés SNMP, mots de passe) : coffre, fichier, autre ?**
Pourquoi : la plateforme ne garde les secrets que dans l'environnement du serveur, jamais en base.
Réponse : ______________________________________________________________

## Annuaire

**Q18 — Active Directory ou OpenLDAP ? LDAPS est-il disponible, et avec quelle autorité de certification ?**
Pourquoi : la connexion en clair est refusée par défaut.
Réponse : ______________________________________________________________

**Q19 — Quel format d'identifiant, quelle base de recherche, et des groupes existent-ils pour les trois rôles ?**
Pourquoi : aucun rôle n'est donné par défaut ; sans groupe, pas d'accès.
Réponse : ______________________________________________________________

**Q20 — Avez-vous un fournisseur OIDC (Keycloak, Entra ID) ou seulement SAML ?**
Pourquoi : OIDC est prêt ; SAML n'est pas développé.
Réponse : ______________________________________________________________

## Notifications

**Q21 ★ — Relais SMTP : adresse, port, authentification, expéditeur autorisé ?**
Pourquoi : indispensable au cas de validation « notification ».
Réponse : ______________________________________________________________

**Q22 — Quelle messagerie utilise l'équipe : Teams, Telegram, autre ?**
Pourquoi : WhatsApp et SMS ne sont pas pris en charge.
Réponse : ______________________________________________________________

## Astreinte

**Q23 — Existe-t-il une astreinte aujourd'hui : combien de personnes, quels horaires ?**
Pourquoi : pour configurer le planning et l'escalade.
Réponse : ______________________________________________________________

**Q24 — Quel délai acceptez-vous entre une panne et la notification ?**
Pourquoi : notre objectif actuel est de moins de 5 minutes.
Réponse : ______________________________________________________________

## Sécurité

**Q25 — Quelles exigences pour héberger une application : revue, analyse de vulnérabilités, durcissement ?**
Pourquoi : nous avons des vulnérabilités de dépendances signalées à corriger avant production.
Réponse : ______________________________________________________________

**Q26 — Peut-on lire les journaux SSH et web des serveurs pour détecter les attaques ?**
Pourquoi : ces journaux contiennent des adresses IP et des identifiants.
Réponse : ______________________________________________________________

**Q27 — Avez-vous un SIEM ou un collecteur syslog central ?**
Pourquoi : la plateforme sait y transférer ses alertes.
Réponse : ______________________________________________________________

## Données

**Q28 — Quelles durées de conservation pour les mesures, les événements et l'audit, et quelles règles de l'école sur les données personnelles ?**
Pourquoi : aujourd'hui, adresses des flux effacées après 7 jours, événements de sécurité après 30 jours.
Réponse : ______________________________________________________________

## Exploitation

**Q29 — Qui utilisera la plateforme au quotidien, et combien de personnes au NOC ?**
Pourquoi : comptes, rôles, périmètres par site.
Réponse : ______________________________________________________________

**Q30 — Quels outils de supervision avez-vous déjà (Zabbix, Nagios, PRTG, aucun) ?**
Pourquoi : coexistence, ou remplacement.
Réponse : ______________________________________________________________

**Q31 — Quelles fenêtres de maintenance faut-il respecter ?**
Pourquoi : pour la fenêtre de validation et les mises à jour.
Réponse : ______________________________________________________________

## Suite

**Q32 ★ — Qui maintiendra la plateforme après notre départ, et souhaitez-vous une formation ?**
Pourquoi : sans propriétaire, une plateforme de supervision s'arrête en silence.
Réponse : ______________________________________________________________
