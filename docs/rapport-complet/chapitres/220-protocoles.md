# Les protocoles, expliqués

Une plateforme de supervision parle beaucoup de langues. Ce chapitre explique chacune : ce qu'elle est, comment elle fonctionne, et ce que Trans-DIC1 en fait. Les sections suivent l'ordre d'importance pour la soutenance.

## SNMP : interroger un équipement réseau

**Ce que c'est.** SNMP (*Simple Network Management Protocol*) est le protocole standard pour lire l'état d'un équipement réseau : un routeur, un commutateur, une borne Wi-Fi, un onduleur, une imprimante. Presque tous les équipements professionnels contiennent un **agent SNMP** intégré, qu'il suffit d'activer. Il n'y a donc rien à installer dessus.

**Comment ça marche.**

- L'équipement expose ses informations sous forme d'une arborescence de variables. Chaque variable a une adresse unique, l'**OID** (*Object Identifier*), une suite de nombres séparés par des points. Par exemple `1.3.6.1.2.1.1.5.0` est le nom de l'équipement (`sysName`), `1.3.6.1.2.1.1.1.0` sa description (`sysDescr`).
- Les OID sont regroupés en **MIB** (*Management Information Base*) : des dictionnaires qui disent ce que veut dire chaque OID. Les MIB standard valent pour tous les constructeurs (`SNMPv2-MIB` pour le système, `IF-MIB` pour les interfaces réseau, `LLDP-MIB` pour les voisins) ; chaque constructeur a aussi ses MIB propres (Cisco, APC, MikroTik…).
- Le superviseur envoie une requête `GET` (lire un OID) ou parcourt une table (`GETNEXT`, `GETBULK`) vers le **port UDP 161** de l'équipement, qui répond.

**Les versions et la sécurité.**

| Version | Authentification | Chiffrement | Dans Trans-DIC1 |
| --- | --- | --- | --- |
| v1, v2c | une « communauté » (un mot de passe en clair dans le paquet) | aucun | v2c accepté pour les équipements anciens ; la communauté n'est jamais stockée, seulement sa référence `env:NOM` |
| v3 | utilisateur et mot de passe (USM), HMAC-SHA | AES-128 | recommandé ; chaque lecture a son propre moteur de sécurité, pour que deux équipements aux identifiants différents ne se mélangent jamais |

**Ce que Trans-DIC1 en fait.**

- **Collecte périodique** (`SnmpCollectionService`, bibliothèque SNMP4J) : pour chaque équipement configuré en mode SNMP, à chaque échéance (intervalle réglable), lecture des OID de ses indicateurs (processeur, mémoire, température, charge de l'onduleur…), transformés en mesures.
- **Interfaces** (`InterfaceCollectionService`, IF-MIB) : découverte des ports (nom, description, vitesse, état administratif et opérationnel) une fois par heure, puis relevé des compteurs à chaque passage. Les compteurs d'octets (`ifHCInOctets`, `ifHCOutOctets`) sont **cumulés depuis le démarrage** de l'équipement : le débit est l'écart entre deux relevés divisé par le temps écoulé. La classe `InterfaceRate` traite les trois pièges : le compteur qui repasse à zéro quand il dépasse sa capacité (2^32 ou 2^64), le compteur remis à zéro par un redémarrage, et un intervalle trop court ou trop long pour être fiable.
- **Voisins LLDP** (`LldpCollectionService`, LLDP-MIB) : une fois par heure, ce que chaque port voit au bout du câble ; la plateforme en tire des **propositions** de liens de topologie, qu'un administrateur accepte ou écarte.
- **Découverte** (`DiscoveryService`) : interrogation de toutes les adresses d'une plage autorisée pour trouver les équipements qui répondent (chapitre 13).
- **Modèles d'équipement** : dix modèles livrés (Cisco IOS, HPE Aruba, MikroTik, Ubiquiti UniFi, onduleur APC, imprimante, Linux et Windows en SNMP, hôte SNMP générique, service web HTTPS) préremplissent les OID, les règles d'alerte et les sondes d'un type d'équipement.

## Traps SNMP : l'équipement qui prévient de lui-même

**Ce que c'est.** Un *trap* est le sens inverse de SNMP : au lieu d'attendre qu'on l'interroge, l'équipement **envoie** un message quand un événement survient (un port tombe : `linkDown` ; il remonte : `linkUp` ; l'équipement redémarre : `coldStart`). Un *inform* est un trap qui attend un accusé de réception.

**Dans Trans-DIC1** (`SnmpTrapReceiver`, désactivé par défaut) : écoute sur le **port UDP 1162** (le port standard 162 exige des privilèges administrateur sur le serveur). En v1/v2c, la communauté reçue est comparée à celle attendue **en temps constant** (pour ne rien révéler par le temps de réponse) ; en v3, un utilisateur authentifié est exigé. L'OID du trap est traduit en sévérité par une table fixe des notifications standard, puis l'événement passe par les règles d'événements (comme le syslog, ci-dessous).

## Syslog : le journal des équipements

**Ce que c'est.** Syslog est le format standard des journaux système. Un routeur, un pare-feu ou un serveur peut envoyer chaque ligne de son journal à un collecteur central, en général en **UDP**. Deux formats coexistent : l'ancien (RFC 3164, « BSD ») et le moderne (RFC 5424, structuré).

**Comment se lit un message.** Chaque message commence par une **priorité** `<PRI>`, avec `PRI = facility × 8 + severity` :

- la **facility** (0 à 23) dit qui parle (noyau, messagerie, authentification, `local0` à `local7` pour les équipements réseau…) ;
- la **severity** (0 à 7) dit la gravité : 0 urgence, 1 alerte, 2 critique, 3 erreur, 4 avertissement, 5 notice, 6 information, 7 débogage.

Exemple : `<187>` vaut 23 × 8 + 3, soit `local7` et « erreur ».

**À quoi ça sert dans une supervision.** Les mesures disent « le processeur est à 95 % ». Le syslog dit **pourquoi** : « interface Gi0/1 changed state to down », « authentication failure for admin from 203.0.113.7 ». C'est la source des événements qu'aucune mesure ne voit.

**Dans Trans-DIC1** (`SyslogReceiver` et `SyslogParser`, désactivé par défaut) :

1. écoute sur le **port UDP 1514** (514 exige des privilèges) ;
2. analyse tolérante RFC 5424, sinon RFC 3164 : un champ illisible reste vide au lieu de faire échouer la réception, les caractères de contrôle sont retirés, la taille est bornée à 8 Kio ;
3. **authentification par l'adresse source** : seul un équipement inventorié (son adresse de gestion) est accepté, sinon le message est jeté sans être stocké. L'UDP se falsifie facilement : sans ce contrôle, n'importe qui pourrait remplir la base ;
4. limitation de débit par source, puis une file par travailleur choisie selon l'adresse : les messages d'une même source sont traités dans l'ordre (un `linkDown` n'est jamais traité après le `linkUp` qui le suit) ;
5. stockage dans `network_event`, puis évaluation des **règles d'événements** (`EventRule`) : source, sévérité minimale, préfixe d'OID, expression régulière sur le texte. Une règle satisfaite ouvre une alerte de type `EVENT` ; sa condition de retour la résout. Les expressions régulières sont **protégées contre le ReDoS** (retour arrière catastrophique) par un budget de calcul.

Syslog sert aussi **en sortie** : la plateforme peut envoyer ses propres alertes à un SIEM (Wazuh ou autre) au format RFC 5424 (canal `SYSLOG`).

## NetFlow : qui parle à qui sur le réseau

**Ce que c'est.** NetFlow (créé par Cisco, normalisé ensuite sous le nom IPFIX) est la façon dont un routeur ou un commutateur **résume le trafic qui le traverse**. Un *flux* est une conversation : adresse source, adresse destination, port source, port destination, protocole (TCP, UDP, ICMP), nombre d'octets et de paquets, interface d'entrée. L'équipement compte ces conversations dans sa mémoire, puis les **exporte** régulièrement (quand une conversation se termine ou au bout de quelques minutes) vers un collecteur, en **UDP**.

NetFlow ne transporte **pas le contenu** du trafic (pas de capture de paquets), seulement les compteurs : c'est léger et respectueux de la confidentialité.

**Les versions.**

| Version | Format | Particularité |
| --- | --- | --- |
| v5 | figé : 24 octets d'en-tête, puis 48 octets par flux | simple, IPv4 seulement |
| v9 | à gabarits | l'équipement envoie d'abord un **gabarit** qui décrit les champs, puis des paquets de données qui y renvoient ; il faut donc retenir les gabarits, et les premiers paquets d'un équipement restent illisibles jusqu'à son premier gabarit |

**Comment un équipement envoie ses statistiques à Trans-DIC1.** On configure l'export sur le routeur (par exemple sous Cisco IOS : `ip flow-export destination <adresse du serveur> 2055` et `ip flow-export version 9`). Le routeur envoie alors ses enregistrements de flux vers le **port UDP 2055** du serveur Trans-DIC1.

**Ce que la plateforme en fait** (module `flow`, ADR 0032 et 0033, désactivé par défaut) :

1. `NetFlowReceiver` lit chaque datagramme. **Contrôle de la source** : l'adresse d'origine doit être l'adresse de gestion d'un équipement supervisé (`FlowSources`), sinon le paquet est jeté. **Plafond** de paquets par seconde et par exportateur, taille de datagramme bornée.
2. `NetFlowDecoder` décode le binaire (v5 ou v9, gabarits retenus par `FlowTemplates`). Tout est défensif : longueurs vérifiées avant chaque lecture, nombre d'enregistrements plafonné, paquet incohérent abandonné.
3. `FlowAccumulator` **additionne en mémoire** par conversation (qui parle à qui, par quel protocole, vers quel port). Un routeur d'école exporte des milliers de flux par minute : les écrire un par un ferait enfler la base pour rien.
4. Une fois par minute, `FlowCollectionService` écrit en base les **totaux par équipement** (toujours justes) et les **300 plus grosses conversations** de la minute ; le reste est abandonné. Rétention : 7 jours.
5. En parallèle, `FlowObservations` et `ScanDetector` comptent, sur **tous** les flux, qui parle à combien de machines et sur combien de ports, et calculent l'**entropie de Shannon** de la répartition. Un serveur de sauvegarde parle à cinquante machines très inégalement (entropie basse) ; un scanner touche ses cibles une fois chacune (répartition plate, entropie maximale). Un **balayage d'adresses**, un **balayage de ports** ou une **inondation** ouvrent une alerte de sécurité, avec un repère MITRE ATT&CK (T1046 pour la découverte de services, T1498 pour le déni de service).

L'écran **Trafic** affiche le volume par équipement, les plus gros émetteurs et récepteurs, et les services les plus utilisés (« HTTPS » plutôt que « 443/6 »).

## LLDP : qui est branché où

**Ce que c'est.** LLDP (*Link Layer Discovery Protocol*) est un protocole de niveau 2 : chaque équipement annonce périodiquement, sur chacun de ses ports, son nom, son port et son adresse de gestion. Son voisin le note dans sa table LLDP, lisible en SNMP (`LLDP-MIB`).

**Dans Trans-DIC1** : la table est lue une fois par heure et les voisins sont **rapprochés de l'inventaire** (par nom ou adresse). Chaque voisin reconnu devient une **proposition** de lien de topologie : un administrateur l'accepte (le lien est créé) ou l'écarte (la proposition se tait). La plateforme ne modifie jamais la topologie d'elle-même, parce qu'un équipement peut annoncer n'importe quoi.

## Les sondes sans agent : ICMP, TCP, HTTP(S), TLS, DNS

Pour un équipement sans agent ni SNMP (un site web, une imprimante, l'ENT, la messagerie), le serveur **teste le service à distance**. Chaque sonde est un service supervisé (`MonitoredService`) avec son intervalle et son délai.

| Sonde | Ce qu'elle fait | Ce qu'elle mesure |
| --- | --- | --- |
| ICMP (`ping`) | lance la commande `ping` du système (jamais par un shell) | joignabilité, temps de réponse, perte de paquets et gigue sur plusieurs paquets |
| TCP | ouvre une connexion sur un port | le port répond-il, en combien de temps |
| HTTP / HTTPS | envoie une requête `GET`, sans suivre les redirections, corps lu sur 64 Kio au plus | code de réponse attendu, texte attendu, temps de réponse ; certificat vérifié contre le nom |
| TLS | établit une poignée de main TLS et lit le certificat | nombre de jours avant l'expiration |
| DNS | demande au serveur de noms de résoudre un nom (message DNS écrit à la main, RFC 1035) | le serveur résout-il, en combien de temps, rend-il l'adresse attendue |

Toutes les sondes passent par une **garde anti-SSRF** (`ProbeTargetGuard`) : une sonde ne peut pas viser la machine du serveur lui-même ni les services de métadonnées d'un nuage (`169.254.169.254`), sans quoi un administrateur malveillant pourrait s'en servir pour atteindre ce qu'il ne devrait pas. Le réseau local de l'école reste autorisé, c'est la cible normale.

## L'API de l'hyperviseur Proxmox VE

**Ce que c'est.** Proxmox VE est un hyperviseur libre (machines virtuelles KVM et conteneurs LXC). Il expose une **API REST** en HTTPS (port 8006, chemin `/api2/json`).

**Dans Trans-DIC1** (ADR 0055) : avec un **jeton d'API en lecture seule** (rôle `PVEAuditor`), une seule requête (`/cluster/resources`) lit tous les hôtes et invités du cluster avec leur état et leur charge. Les adresses des VM viennent de l'agent invité QEMU, l'identifiant matériel (UUID SMBIOS) de la configuration de la VM. Le certificat et le nom d'hôte sont **toujours** vérifiés (une autorité interne peut être fournie). Un **second jeton**, distinct, au seul droit `VM.PowerMgmt`, permet si on l'active le redémarrage forcé d'une VM figée, toujours sur approbation (chapitre 15). VMware vSphere et Hyper-V sont prévus derrière le même port, en squelettes.

## HTTPS, JWT et le temps réel

- **HTTPS (TLS)** chiffre tous les échanges entre le navigateur, l'agent et le serveur. Le proxy Nginx porte le certificat.
- **JWT** (*JSON Web Token*) : après connexion, le serveur remet un jeton d'accès signé (HMAC-SHA256), de courte durée, que l'interface joint à chaque requête (`Authorization: Bearer …`). Un **jeton de renouvellement** est gardé dans un cookie `HttpOnly` (inaccessible au JavaScript), tourne à chaque usage, et sa réutilisation révoque toute la famille de sessions (signe de vol).
- **SSE** (*Server-Sent Events*) : une connexion HTTP que le serveur garde ouverte pour pousser « les alertes ont changé » ; l'écran recharge alors ses données. Entre plusieurs instances du serveur, le signal transite par `LISTEN/NOTIFY` de PostgreSQL.

## Annuaire, double authentification, notifications

| Protocole | Ce que c'est | Dans Trans-DIC1 |
| --- | --- | --- |
| **LDAP / LDAPS** | protocole d'annuaire (Active Directory, OpenLDAP) | connexion avec le compte de l'école ; le rôle vient des groupes de l'annuaire ; LDAP sans TLS refusé par défaut |
| **OIDC** (OpenID Connect) | connexion unique par un fournisseur d'identité | jeton validé (signature, émetteur, audience), rôle déduit des groupes |
| **TOTP** (RFC 6238) | code à six chiffres qui change toutes les 30 s | double authentification, compatible Google Authenticator, FreeOTP, Aegis ; écrit à la main, sans bibliothèque |
| **SMTP** | envoi d'e-mails | notifications et rapports planifiés en pièce jointe PDF |
| **Webhooks HTTPS** | appel HTTP vers une adresse externe | Teams, Slack, Telegram, webhook générique signé (HMAC-SHA256 et horodatage contre le rejeu) |
| **API des bots Telegram** | messagerie | notifications, et prise en charge d'une alerte depuis le téléphone (interrogation longue : aucun port entrant sur le serveur) |
